package com.wireturn.app

import android.app.Service
import android.content.Intent
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.wireturn.app.data.AppPreferences
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.VlessConfig
import com.wireturn.app.data.WatchdogSettings
import com.wireturn.app.data.WgConfig
import com.wireturn.app.data.XrayConfig
import com.wireturn.app.data.XraySettings
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.ServerHostMask
import com.wireturn.app.kernel.KernelRegistry
import com.wireturn.app.viewmodel.XrayState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

class XrayService : Service() {

    private val process = AtomicReference<Process?>()

    // ByeDPI for the current Xray run (see startByeDpi) - started before Xray, stopped with it.
    private val byeDpiProcess = AtomicReference<Process?>()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var xrayJob: kotlinx.coroutines.Job? = null
    private val userStopped = java.util.concurrent.atomic.AtomicBoolean(false)

    // Set by reload() just before it kills the process: startXray's exit then starts it over at
    // once instead of going Idle and through the watchdog.
    private val reloadRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private var restartCount = 0

    // elapsedRealtime the current run's process started at, 0 before it does - a run that lasted
    // starts the watchdog's count over, as in CoreService.
    @Volatile
    private var runStartedAt = 0L

    @Volatile
    private var watchdogSettings = WatchdogSettings()

    // The watchdog's restart waiting on [handler], null when none is.
    @Volatile
    private var pendingRestart: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var caBundlePath: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannel(this)
        NotificationHelper.observeStates(this, serviceScope)
        caBundlePath = CaBundleUtil.ensure(this)
        serviceScope.launch {
            AppPreferences(this@XrayService).watchdogSettingsFlow.collect { watchdogSettings = it }
        }
    }

    // Masks credentials/keys for the app's own log, which the user may end up sharing for
    // support - the actual cmdArgs passed to the process are untouched.
    private fun redactedCommandLog(cmdArgs: List<String>): String {
        val sensitiveFlags =
            setOf("-proxy-user", "-proxy-pass", "-local-socks5", "-link", "-wg-private-key")
        return CommandLogRedactor.redact(cmdArgs, sensitiveFlags)
    }

    // VPN mode (HevVpnService) is supervised centrally from CoreService.startVpnSupervisor() -
    // CoreService's lifecycle spans the whole "any core running" duration, whereas XrayService is
    // only alive while Xray itself is enabled, so it can't be the sole authority once VPN mode also
    // needs to work directly against an OLCRTC/WEBDAV core's own socks5 with no Xray involved.

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RELOAD) {
            reload(startId)
            return START_STICKY
        }

        val currentState = XrayServiceState.state.value
        if ((currentState == XrayState.Starting || currentState == XrayState.Running) && xrayJob?.isActive == true) {
            return START_STICKY
        }

        userStopped.set(false)
        restartCount = 0
        // A fresh start supersedes a watchdog restart still waiting - it would start a second run.
        pendingRestart?.let { handler.removeCallbacks(it) }
        pendingRestart = null

        xrayJob?.cancel()
        process.getAndSet(null)?.destroyForcibly()

        XrayServiceState.updateStatus(XrayState.Starting)

        try {
            val notification = NotificationHelper.buildNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NotificationHelper.NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            AppLogsState.addLog(
                getString(
                    R.string.log_xray_foreground_failed,
                    e.message ?: "Unknown"
                )
            )
        }

        xrayJob = serviceScope.launch {
            val prefs = AppPreferences(this@XrayService)
            val rawWg = prefs.wgConfigFlow.first()
            val rawXray = prefs.xrayConfigFlow.first()
            val rawVless = prefs.vlessConfigFlow.first()
            val rawClient =
                CoreServiceState.session.value?.clientConfig ?: prefs.clientConfigFlow.first()
            val vpnIpv6 = prefs.vpnSettingsFlow.first().ipv6

            val wgConfig = rawWg.fillDefaults()
            val vlessConfig = rawVless.fillDefaults()
            val clientConfig = rawClient.fillDefaults()

            prefs.saveWgConfig(wgConfig)
            prefs.saveXrayConfig(rawXray)
            prefs.saveVlessConfig(vlessConfig)
            prefs.saveClientConfig(clientConfig)
            // The defaults are filled into the user's own settings - what runs is read after it:
            // those with the selected profile's subscription's on top (see AppPreferences), which
            // must not be written back as the user's.
            prefs.saveXraySettings(prefs.userXraySettingsFlow.first().fillDefaults())
            val xraySettings = prefs.xraySettingsFlow.first().fillDefaults()
            val routing = prefs.routingSettingsFlow.first()
            // The geo files: the subscription's routing's own source while it's cached, else the
            // user's set (GeoAssetsManager.runDir).
            val customGeo = prefs.customGeoSourcesFlow.first()
            com.wireturn.app.domain.GeoAssetsManager.migrateLegacy(
                this@XrayService,
                com.wireturn.app.domain.GeoResourceSet.find(prefs.userXraySettingsFlow.first().geoVariant, customGeo)
            )
            val geoDir = com.wireturn.app.domain.GeoAssetsManager.runDir(
                this@XrayService,
                prefs.activeSubscriptionSettingsFlow.first()?.settings?.effectiveRouting,
                customGeo
            )

            val snapshot = XrayConfigsSnapshot(
                wg = wgConfig,
                xray = rawXray,
                vless = vlessConfig,
                client = clientConfig,
                settings = xraySettings,
                routing = routing,
                vpnIpv6 = vpnIpv6,
                geoDir = geoDir
            )
            startXray(snapshot)
        }

        return START_STICKY
    }

    private data class XrayConfigsSnapshot(
        val wg: WgConfig,
        val xray: XrayConfig,
        val vless: VlessConfig,
        val client: ClientConfig,
        val settings: XraySettings,
        val routing: com.wireturn.app.domain.RoutingSettings,
        val vpnIpv6: Boolean,
        // Where the geo files it runs with are, null with none.
        val geoDir: java.io.File?
    )

    private suspend fun startXray(snapshot: XrayConfigsSnapshot) {
        val executable = "${applicationInfo.nativeLibraryDir}/libxray.so"
        runStartedAt = 0L

        try {
            val wgConfig = snapshot.wg
            val runningClientConfig = snapshot.client
            // An Xray-only profile (XrayKernel): its own link, straight to the server - no kernel
            // address to reach it through, and none of the overlay's routing (dual route, chain).
            val xrayOnly =
                (runningClientConfig.kernelConfig as? com.wireturn.app.data.KernelConfig.Xray)?.config
            val xrayOnlyLink = xrayOnly?.link
            // A full Xray config (from a JSON subscription): vless-client runs it as is - its own
            // routing, DNS and mux - so the link, mux, routes and fragment settings stay out.
            val xrayJson = xrayOnly?.takeIf { it.isJson }?.json
            val xrayConfig = if (xrayOnly != null) {
                XrayConfig(enabled = true, protocol = com.wireturn.app.data.XrayConfiguration.VLESS)
            } else snapshot.xray
            val vlessConfig = if (xrayOnly != null) {
                VlessConfig(vlessLink = xrayOnly.link, mux = xrayOnly.mux).fillDefaults()
            } else snapshot.vless
            val xraySettings = snapshot.settings

            val isXrayVless = xrayConfig.protocol == com.wireturn.app.data.XrayConfiguration.VLESS

            val isSocks5Native = runningClientConfig.kernelVariant.isSocks5Native

            val isConfigValid = if (xrayJson != null) {
                com.wireturn.app.data.kernel.XrayJsonConfig.isValid(xrayJson)
            } else if (isSocks5Native) {
                // For OLCRTC/WebDAV, VLESS/WG config is optional, unless DualRoute or Socks5Chain is enabled
                if (isXrayVless && (vlessConfig.isDualRoute || vlessConfig.isSocks5Chain)) {
                    vlessConfig.isValid()
                } else {
                    true
                }
            } else {
                if (isXrayVless) {
                    vlessConfig.isValid()
                } else {
                    wgConfig.isValid()
                }
            }

            if (!isConfigValid) {
                AppLogsState.addLog(getString(R.string.log_xray_invalid_config))
                stopSelf()
                return
            }

            // Фиксируем только тот конфиг, который реально запускаем
            XrayServiceState.setSession(
                XrayServiceState.RunningSession(
                    wg = if (isXrayVless) null else wgConfig,
                    xray = xrayConfig,
                    vless = if (isXrayVless) vlessConfig else null,
                    settings = xraySettings
                )
            )

            val socketName =
                "sys.ipc.${java.util.UUID.randomUUID().toString().replace("-", "").take(12)}"

            val cmdArgs = mutableListOf(
                executable,
                "-listen", xraySettings.socksBindAddress,
                "-stats-socket", socketName,
                // xray loglevel debug + access log - kept or dropped by the log level setting.
                "-debug"
            )

            if (xraySettings.httpBindAddress.isNotBlank()) {
                cmdArgs.add("-http")
                cmdArgs.add(xraySettings.httpBindAddress)
            }

            if (xraySettings.isProxyAuthEnabled && xraySettings.proxyUser.isNotBlank()) {
                cmdArgs.add("-proxy-user")
                cmdArgs.add(xraySettings.proxyUser)
                cmdArgs.add("-proxy-pass")
                cmdArgs.add(xraySettings.proxyPass)
            }

            // Profile-independent settings, applied regardless of kernel/protocol.
            if (xraySettings.dns.isNotBlank()) {
                cmdArgs.add("-dns")
                cmdArgs.add(xraySettings.dns)
            }
            // geosite:/geoip: entries need the geo files - without them Xray won't start. Not
            // downloaded yet (a subscription's routing that just arrived, a failed download):
            // skipped, so the connection still comes up, only without those rules.
            val geoFiles = snapshot.geoDir != null
            val routing = if (geoFiles) snapshot.routing else {
                val (kept, skipped) = com.wireturn.app.domain.GeoRules.withoutGeo(snapshot.routing)
                if (skipped > 0) AppLogsState.addLog(getString(R.string.log_xray_geo_rules_skipped, skipped))
                kept
            }
            if (xraySettings.fakeDns) {
                cmdArgs.add("-fakedns")
            }
            // How it reaches the server: the ClientHello fragmentation, the server's domain through
            // DoH, the UDP noise (XraySettings.serverConnectionArgs). vless-client only applies them
            // to connections going straight to the server - not the kernel's local address or a
            // chained hop - and a config of its own brings its own.
            // Only with a server to reach: as just an upstream to the kernel's SOCKS5 (no -link,
            // no -wg-*) vless-client would only warn they're ignored.
            val hasLink = xrayJson == null && isXrayVless && (!isSocks5Native ||
                    ((vlessConfig.isDualRoute || vlessConfig.isSocks5Chain) && vlessConfig.vlessLink.isNotBlank()))
            val hasWg = xrayJson == null && !isXrayVless && !isSocks5Native
            if (hasLink || hasWg) {
                cmdArgs.addAll(xraySettings.serverConnectionArgs(withLink = hasLink))
            }
            // ByeDPI: vless-client sends the ByeDPI rules' traffic through it while its own check
            // finds that path working, and on to the next rules otherwise (see ByeDpi). Not
            // started with no such rule - it would have nothing to do.
            val dpiAddress = if (xraySettings.dpiBypass && routing.usesDpi) {
                startByeDpi(xraySettings)?.also { cmdArgs.addAll(listOf("-dpi-socks", it)) }
            } else null
            if (xrayJson == null) {
                // The routing rules, as vless-client's -routing file.
                val file = java.io.File(noBackupFilesDir, ROUTING_FILE)
                val json = routing.toVlessClientJson(includeDpi = dpiAddress != null)
                withContext(Dispatchers.IO) { file.writeText(json) }
                cmdArgs.addAll(listOf("-routing", file.absolutePath))
            } else if (dpiAddress != null) {
                // A config of its own keeps its routing; vless-client only adds ByeDPI's sites to
                // it, as one list (-route-dpi) - the ByeDPI rules' other conditions don't carry
                // over. A rule with the built-in list makes it the built-in list.
                val dpiRules = routing.rules.filter { it.enabled && it.action == RouteAction.DPI }
                if (dpiRules.none { it.usesBuiltInDpiList }) {
                    val entries = dpiRules.flatMap { it.entries }.distinct()
                    if (entries.isNotEmpty()) cmdArgs.addAll(listOf("-route-dpi", entries.joinToString(",")))
                }
            }
            // Xray answers the VPN's DNS itself (dns-out, see HevVpnService.buildConfigYaml). With
            // IPv6 off the tun has no v6 address, so a v6 connection bypasses it entirely - AAAA
            // answers would send apps with their own resolver straight out, past the tunnel.
            if (!snapshot.vpnIpv6) {
                cmdArgs.addAll(listOf("-dns-query-strategy", "UseIPv4"))
            }
            snapshot.geoDir?.let { dir ->
                cmdArgs.add("-assets-path")
                cmdArgs.add(dir.absolutePath)
            }
            // The categories found missing are the user's set's - not a subscription's own.
            val runsUsersGeo = snapshot.geoDir != null &&
                    snapshot.geoDir == com.wireturn.app.domain.GeoAssetsManager.activeDir(this@XrayService)

            if (xrayJson != null) {
                if (!geoFiles && com.wireturn.app.data.kernel.XrayJsonConfig.needsGeo(xrayJson)) {
                    AppLogsState.addLog(getString(R.string.log_xray_json_geo_missing))
                }
                val file = java.io.File(noBackupFilesDir, XRAY_JSON_FILE)
                withContext(Dispatchers.IO) { file.writeText(xrayJson) }
                cmdArgs.addAll(listOf("-xray-json", file.absolutePath))
            } else if (isSocks5Native) {
                cmdArgs.add("-local-socks5")
                // socksAddr may be bound to 0.0.0.0; Xray needs a literal destination.
                val connectableSocksAddr =
                    runningClientConfig.socksAddr.replace("0.0.0.0:", "127.0.0.1:")
                // Some kernels' embedded SOCKS5 server has no auth flags upstream (see
                // Kernel.socks5SupportsAuth) - never offer credentials it doesn't expect,
                // regardless of isSocksAuthEnabled.
                val socksAddr =
                    if (KernelRegistry.get(runningClientConfig.kernelVariant).socks5SupportsAuth &&
                        runningClientConfig.isSocksAuthEnabled && runningClientConfig.socksUser.isNotBlank()
                    ) {
                        "${runningClientConfig.socksUser}:${runningClientConfig.socksPass}@$connectableSocksAddr"
                    } else {
                        connectableSocksAddr
                    }
                cmdArgs.add(socksAddr)
            } else if (xrayOnlyLink == null) {
                // For other kernels, always use local proxy address
                cmdArgs.add("-local-address")
                cmdArgs.add(runningClientConfig.connectableAddress)
            }

            // A full config has everything else in it.
            if (xrayJson == null && isXrayVless) {
                if (hasLink) {
                    cmdArgs.addAll(listOf("-link", vlessConfig.vlessLink))
                }

                if (vlessConfig.mux != "0" && vlessConfig.mux.isNotBlank()) {
                    cmdArgs.add("-mux")
                    cmdArgs.add(vlessConfig.mux)
                }

                // The direct route goes to the link's own server address (see VlessConfig.migrateDirectAddress).
                val directAddress =
                    com.wireturn.app.ui.ValidatorUtils.parseVlessAddress(vlessConfig.vlessLink)
                if (vlessConfig.isDualRoute && directAddress != null) {
                    cmdArgs.add("-direct-address")
                    cmdArgs.add(directAddress)
                    cmdArgs.add("-hc-interval")
                    cmdArgs.add(vlessConfig.hcInterval)
                    if (vlessConfig.hcDestination.isNotBlank()) {
                        cmdArgs.add("-hc-destination")
                        cmdArgs.add(vlessConfig.hcDestination)
                    }
                }

                // Only meaningful when -local-socks5 is actually the socks5-native kernel's
                // proxy (isSocks5Native) - vless-client requires -local-socks5 to be set for
                // -socks5-chain, and other kernels dial via -local-address instead.
                if (isSocks5Native && vlessConfig.isSocks5Chain) {
                    cmdArgs.add("-socks5-chain")
                }
            } else if (xrayJson == null && !isSocks5Native) {
                cmdArgs.addAll(
                    listOf(
                        "-wg-private-key", wgConfig.privateKey,
                        "-wg-public-key", wgConfig.publicKey,
                        "-wg-endpoint", runningClientConfig.connectableAddress,
                        "-wg-address", wgConfig.address,
                        "-wg-mtu", wgConfig.mtu,
                        "-wg-keepalive", wgConfig.persistentKeepalive
                    )
                )
            }

            // The server's address stays out of the log, whatever line names it (ServerHostMask).
            val serverHosts = ServerHostMask.hostsOf(cmdArgs, xrayJson)
            AppLogsState.addLog(
                getString(R.string.log_xray_starting, ServerHostMask.mask(redactedCommandLog(cmdArgs), serverHosts))
            )
            XrayServiceState.setMissingGeo(null)
            val proc = withContext(Dispatchers.IO) {
                val builder = ProcessBuilder(cmdArgs).redirectErrorStream(true)
                if (snapshot.client.useCustomCerts) {
                    caBundlePath?.let { builder.environment()["SSL_CERT_FILE"] = it }
                }
                builder.start()
            }
            process.set(proc)
            runStartedAt = SystemClock.elapsedRealtime()
            XrayServiceState.updateStatsSocketName(socketName)
            XrayServiceState.updateStatus(XrayState.Starting)

            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var started = false
                var linesProcessed = 0
                while (true) {
                    val rawLine = reader.readLine() ?: break
                    val cleanLine = AppLogsState.stripAnsi(rawLine)
                    AppLogsState.addLog("* [Xray] ${ServerHostMask.mask(cleanLine, serverHosts)}", xrayLogLevel(cleanLine))
                    linesProcessed++
                    // Categories the geo files lack: vless-client dropped the rules naming them.
                    GEO_MISSING.find(cleanLine)?.takeIf { runsUsersGeo }?.let { m ->
                        XrayServiceState.setMissingGeo(
                            XrayServiceState.MissingGeo(
                                xraySettings.geoVariant,
                                m.groupValues[1].split(',').filter { it.isNotBlank() }
                            )
                        )
                    }

                    if (!started && (cleanLine.contains("Xray started") ||
                                cleanLine.contains("proxy on") ||
                                cleanLine.contains("Listening"))
                    ) {
                        started = true

                        if (!(isXrayVless && vlessConfig.isDualRoute)) {
                            XrayServiceState.updateStatus(XrayState.Running)
                        } else {
                            XrayServiceState.updateStatus(XrayState.Connecting)
                        }
                    }

                    if (isXrayVless && vlessConfig.isDualRoute) {
                        handleDualRouteLog(cleanLine, socketName)
                    }
                }
            }
            val exitCode = withContext(Dispatchers.IO) {
                proc.waitFor()
            }
            // Killed by reload() - not an exit worth reporting.
            if (!reloadRequested.get()) AppLogsState.addLog(
                getString(
                    R.string.log_xray_exited,
                    exitCode
                )
            )
        } catch (_: InterruptedIOException) {
            // pass
        } catch (_: CancellationException) {
            // normal cancellation on restart
        } catch (e: Exception) {
            AppLogsState.addLog(getString(R.string.log_xray_error, e.message ?: "Unknown"))
        } finally {
            process.set(null)
            stopByeDpi()
            XrayServiceState.updateStatsSocketName(null)

            // Only set Idle if we are NOT being cancelled by a new start command
            val isJobActive = try {
                currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == true
            } catch (_: Exception) {
                false
            }
            val reload = reloadRequested.getAndSet(false) && isJobActive && !userStopped.get()
            // A reload never goes Idle: the VPN keeps its target and the supervisor sees no stop.
            if (isJobActive && !reload) {
                XrayServiceState.updateStatus(XrayState.Idle)
            }

            NotificationHelper.updateNotification(this@XrayService)
            if (userStopped.get()) {
                AppLogsState.addLog(getString(R.string.log_xray_stopped_by_user))
                NotificationHelper.updateNotification(this@XrayService)
                stopSelf()
            } else if (reload) {
                restartCount = 0
                XrayServiceState.updateStatus(XrayState.Starting)
                xrayJob = serviceScope.launch { startXray(snapshot) }
            } else if (isJobActive) {
                scheduleWatchdogRestart(snapshot)
            }
        }
    }

    /**
     * Starts ciadpi on loopback (the fixed port, or a free one) for this Xray run and returns its address, or null
     * when it couldn't start - Xray then runs without the DPI route, everything in the tunnel.
     * A strategy ciadpi rejects makes it exit at once, so it gets a moment to do so first.
     */
    private suspend fun startByeDpi(settings: XraySettings): String? {
        // The previous run's ciadpi must be gone before a fixed port is bound again.
        byeDpiProcess.getAndSet(null)?.let { previous ->
            previous.destroyForcibly()
            withContext(Dispatchers.IO) {
                previous.waitFor(
                    1,
                    java.util.concurrent.TimeUnit.SECONDS
                )
            }
        }
        return try {
            // A fixed port already taken makes ciadpi exit at once - reported below like any other failure.
            val port = ByeDpi.listenPort(settings.dpiBypassPort)
            val args = listOf(
                "${applicationInfo.nativeLibraryDir}/libbyedpi.so",
                "-i",
                "127.0.0.1",
                "-p",
                port.toString()
            ) +
                    ByeDpi.userArgs(settings.dpiBypassArgs)
            AppLogsState.addLog(
                getString(
                    R.string.log_byedpi_starting,
                    args.drop(1).joinToString(" ")
                )
            )
            val proc = withContext(Dispatchers.IO) {
                ProcessBuilder(args).redirectErrorStream(true).start()
            }
            byeDpiProcess.set(proc)
            serviceScope.launch {
                try {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        AppLogsState.addLog("* [ByeDPI] ${AppLogsState.stripAnsi(line)}")
                    }
                } catch (_: Exception) {
                }
                val code = proc.waitFor()
                // Not when stopped on purpose (stopByeDpi clears the reference first).
                if (byeDpiProcess.compareAndSet(proc, null)) {
                    AppLogsState.addLog(getString(R.string.log_byedpi_exited, code))
                }
            }
            delay(300.milliseconds)
            if (!proc.isAlive) {
                AppLogsState.addLog(
                    getString(
                        R.string.log_byedpi_failed,
                        "exit ${proc.exitValue()}"
                    )
                )
                null
            } else {
                "127.0.0.1:$port"
            }
        } catch (e: CancellationException) {
            stopByeDpi()
            throw e
        } catch (e: Exception) {
            AppLogsState.addLog(getString(R.string.log_byedpi_failed, e.message ?: "Unknown"))
            stopByeDpi()
            null
        }
    }

    private fun stopByeDpi() {
        byeDpiProcess.getAndSet(null)?.destroyForcibly()
    }

    // xray-core's [Info] is per-connection chatter (dispatcher detours, inbound requests) - the
    // lines worth seeing at a glance (start, dual-route switches) are vless-client's own, which
    // carry no level prefix. The access log (one line per proxied connection, "from <src>
    // accepted <dst> [in >> out]") has no prefix either - noise too unless a connection was refused.
    // Dual-route's burstObservatory pings both routes every hc-interval (3 samples each) and logs
    // every failed sample as a [Warning] - routine while direct is blocked; vless-client's own
    // "active route: ..." line already reports the outcome, and only when it changes.
    private fun xrayLogLevel(line: String): LogLevel {
        if (line.contains("app/observatory/burst:")) return LogLevel.DEBUG
        LogLevels.fromMarker(line)?.let { return if (it == LogLevel.INFO) LogLevel.DEBUG else it }
        val access = XRAY_ACCESS_LOG.find(line) ?: return LogLevels.fromKeywords(line)
        return if (access.groupValues[1] == "rejected") LogLevel.WARN else LogLevel.DEBUG
    }

    private fun handleDualRouteLog(line: String, socketName: String) {
        when {
            line.contains("active route: direct") -> {
                XrayServiceState.updateStatus(XrayState.DirectRoute)
                if (CoreServiceState.isRunning.value && CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    AppLogsState.addLog(getString(R.string.log_dual_route_direct_established))
                    CoreServiceState.setStatus(CoreStatus.Suppressed)
                }
            }

            line.contains("active route: local") -> {
                XrayServiceState.updateStatus(XrayState.Running)

                val directUnreachable = line.contains("direct unreachable")
                val bothUnreachable = line.contains("both unreachable")

                if (directUnreachable || bothUnreachable) {
                    if (CoreServiceState.status.value is CoreStatus.Suppressed) {
                        AppLogsState.addLog(getString(R.string.log_dual_route_direct_lost))
                        CoreServiceState.setStatus(CoreStatus.Connecting)
                    }

                    if (!CoreServiceState.isRunning.value) {
                        AppLogsState.addLog(getString(R.string.log_dual_route_unreachable_start_tunnel))
                        serviceScope.launch {
                            val prefs = AppPreferences(applicationContext)
                            val cfg = prefs.clientConfigFlow.first()
                            CoreService.start(this@XrayService, cfg, byUser = false)

                            // Force Xray to check connection after tunnel starts
                            CoreServiceState.isWorking.first { it }
                            delay(500.milliseconds)
                            try {
                                withContext(Dispatchers.IO) {
                                    val socket = LocalSocket()
                                    socket.connect(
                                        LocalSocketAddress(
                                            socketName,
                                            LocalSocketAddress.Namespace.ABSTRACT
                                        )
                                    )
                                    socket.outputStream.write("check 3\n".toByteArray())
                                    socket.inputStream.bufferedReader().readLine()
                                    socket.close()
                                }
                            } catch (e: Exception) {
                                AppLogsState.addLog(
                                    getString(
                                        R.string.log_dual_route_check_failed,
                                        e.message ?: "Unknown"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Starts the running Xray over with the same config - on a network change (CoreService).
     * Its connections to the server stay on the old network otherwise: dead without an error,
     * kept alive by apps that keep sending, so nothing recovers until the VPN is toggled. Killing
     * the process closes them, hev drops the apps' connections with them, and they reconnect
     * over the new network. Xray-core has no "close all connections" of its own (unlike
     * sing-box's ResetNetwork), so v2rayNG reloads its core on a handover the same way.
     */
    private fun reload(startId: Int) {
        val proc = process.get()
        if (proc == null) {
            // Between watchdog restarts: the next one goes now, on the new network - the eternal
            // watchdog's wait can be long - with its backoff started over.
            pendingRestart?.let { restart ->
                handler.removeCallbacks(restart)
                restartCount = 0
                AppLogsState.addLog(getString(R.string.log_xray_watchdog_wake))
                restart.run()
                return
            }
            // Not running (starting): its next start is on the new network anyway. Started by
            // this very intent - don't linger as a bare service.
            if (XrayServiceState.state.value == XrayState.Idle && xrayJob?.isActive != true) stopSelf(
                startId
            )
            return
        }
        AppLogsState.addLog(getString(R.string.log_xray_network_reload))
        reloadRequested.set(true)
        proc.destroyForcibly()
    }

    private fun scheduleWatchdogRestart(snapshot: XrayConfigsSnapshot) {
        val watchdog = watchdogSettings
        if (runStartedAt != 0L && SystemClock.elapsedRealtime() - runStartedAt > STABLE_RUN_MS) {
            restartCount = 0
        }
        restartCount++
        if (restartCount > MAX_RESTARTS && !watchdog.eternal) {
            AppLogsState.addLog(getString(R.string.log_xray_watchdog_limit, MAX_RESTARTS))
            stopSelf()
            return
        }

        XrayServiceState.updateStatus(XrayState.Starting)
        // Eternal, past the regular limit: the same doubling backoff as CoreService's.
        val delay = if (restartCount > MAX_RESTARTS) {
            WatchdogSettings.eternalDelayMs(restartCount - MAX_RESTARTS, watchdog.maxIntervalMs)
        } else {
            minOf(1000L * restartCount, 10000L)
        }
        AppLogsState.addLog(
            if (watchdog.eternal) getString(
                R.string.log_xray_watchdog_restart_eternal,
                delay,
                restartCount
            )
            else getString(
                R.string.log_xray_watchdog_restart,
                delay.toInt(),
                restartCount,
                MAX_RESTARTS
            )
        )

        val restart = Runnable {
            pendingRestart = null
            if (!userStopped.get()) {
                serviceScope.launch { startXray(snapshot) }
            }
        }
        pendingRestart = restart
        handler.postDelayed(restart, delay)
    }

    override fun onDestroy() {
        super.onDestroy()
        userStopped.set(true)
        handler.removeCallbacksAndMessages(null)
        xrayJob?.cancel()
        process.getAndSet(null)?.destroyForcibly()
        stopByeDpi()
        // The config holds the server's keys - not kept past the run.
        java.io.File(noBackupFilesDir, XRAY_JSON_FILE).delete()

        // CoreService.startVpnSupervisor() reacts to this and either falls back to the
        // OLCRTC/WEBDAV core's own socks5 (if eligible) or stops VPN mode - not decided here.
        // Must run, and the notification refresh below with it, BEFORE the scope is cancelled:
        // this service's own observeStates collector (started in onCreate) lives on that scope,
        // so cancelling first meant nothing here ever reacted to the Idle transition, leaving a
        // stale "running" notification up whenever this was the last piece to shut down.
        XrayServiceState.updateStatus(XrayState.Idle)
        NotificationHelper.updateNotification(this)
        serviceScope.cancel()
    }

    companion object {
        // Restarts the running Xray in place - see reload().
        const val ACTION_RELOAD = "RELOAD"
        private const val MAX_RESTARTS = 3
        private const val XRAY_JSON_FILE = "xray-config.json"
        private const val ROUTING_FILE = "xray-routing.json"

        // vless-client's one machine-readable line: "geo: missing geoip:bar,geosite:foo".
        private val GEO_MISSING = Regex("""geo: missing (\S+)""")
        private const val STABLE_RUN_MS = 300_000L
        private val XRAY_ACCESS_LOG = Regex(""" from \S+ (accepted|rejected) """)
    }
}
