package com.wireturn.app.kernel

import android.content.Context
import androidx.core.net.toUri
import com.wireturn.app.AppLogsState
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.VkCallJoinResult
import com.wireturn.app.VkTurnCreds
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.GoDns
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.ui.activities.kernel.QwdttConfigActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.regex.Pattern

// qWDTT (external/proxy-turn-vk-android/go_client): "-mode socks", or "-mode rawtun" taking the
// VPN's TUN itself when the profile has the server's raw port (supportsNativeTun). Its vocabulary
// is Russian and unrelated to free-turn-proxy's despite the shared VK-TURN idea.
object QwdttKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.QWDTT
    override val sensitiveCommandFlags: Set<String> =
        setOf("-vk", "-password", "-socks-user", "-socks-pass", "-diag-key", "-device-id")

    override fun logLabel(cfg: KernelConfig): String =
        "qWDTT (${(cfg as KernelConfig.Qwdtt).config.peer})"

    // Both: -listen for the WireGuard side, -socks for the SOCKS5 one.
    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        listenAddrChanged(old, new) || socksListenerChanged(old, new)

    // The device id a password is bound to is local, never the subscription's: a refresh must not
    // move a profile off "unknown" (or whatever the user set), or the server would refuse it as a
    // new device - see QwdttConfig.deviceId. Account mode and VK Teams are local too, links don't
    // carry them, and so is joining by token, with the token itself.
    override fun mergeSubscriptionUpdate(old: KernelConfig, new: KernelConfig): KernelConfig =
        KernelConfig.Qwdtt(
            (new as KernelConfig.Qwdtt).config.withLocalOf((old as KernelConfig.Qwdtt).config)
        )

    override val displayNameRes: Int = R.string.kernel_qwdtt
    override val configActivityClass = QwdttConfigActivity::class.java
    override val wgNotUsedMessageRes: Int = R.string.wg_not_used_with_qwdtt

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Qwdtt).config
        return context.getString(displayNameRes) + " " + config.addressLabel()
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.Qwdtt).config
        val callCount = config.callCount()
        return listOfNotNull(
            context.getString(R.string.kernel_tag_creds_service).takeIf { config.hasCredsService() },
            context.getString(R.string.kernel_tag_vk_teams).takeIf { config.usesVkTeams() },
            context.getString(
                if (config.vkByToken) R.string.kernel_tag_vk_token else R.string.kernel_tag_vk_account
            ).takeIf { config.joinsAsVkAccount() },
            context.getString(R.string.kernel_tag_video_obfs).takeIf { config.obfsMode == "video" },
            context.getString(R.string.kernel_tag_unified_obfs).takeIf { config.obfsMode == "unified" },
            context.getString(R.string.kernel_tag_no_tls).takeIf { config.noTls },
            context.getString(R.string.kernel_tag_turn_tcp).takeIf { config.turnTcp },
            context.getString(R.string.kernel_tag_manual_captcha).takeIf { config.manualCaptcha },
            context.getString(R.string.kernel_tag_call_count, callCount)
                .takeIf { callCount > 1 && !config.usesVkTeams() }
        )
    }

    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int = R.drawable.ic_vk

    override val defaultProfileName: String = "qWDTT Server"

    // VK Teams' credentials cache (-teams-cache): tokens and TURN passwords, app-private, one for
    // every qWDTT profile. The binary reuses it until the creds near expiry - even once one of
    // their TURN servers stops relaying (it still allocates), hence the reset in the settings.
    private const val TEAMS_CACHE_FILE = "qwdtt_teams_creds.json"

    private fun teamsCacheFile(filesDir: java.io.File) = java.io.File(filesDir, TEAMS_CACHE_FILE)

    fun hasTeamsCache(context: Context): Boolean = teamsCacheFile(context.filesDir).exists()

    /** False while a qWDTT tunnel runs: its binary holds the creds and would store them again. */
    fun clearTeamsCache(context: Context): Boolean {
        if (CoreServiceState.session.value?.clientConfig?.kernelVariant == KernelVariant.QWDTT) return false
        teamsCacheFile(context.filesDir).delete()
        return true
    }

    override fun decodeUri(uri: String): KernelConfig? =
        QwdttConfig.parse(uri)?.let { KernelConfig.Qwdtt(it) }

    override fun displayNameFromUri(uri: String): String? = try {
        // Mirror QwdttConfig.parse's own normalization - the schemeless "qwdtt:config?..." form
        // has no "//", so Uri treats it as opaque and getQueryParameter() throws on it. The
        // "wdtt://..." forms already have "//" and don't start with "qwdtt:", so they pass
        // through unchanged (neither carries a "name" param, same as before this fix).
        val normalized = if (uri.startsWith("qwdtt://", ignoreCase = true)) uri
        else uri.replaceFirst("qwdtt:", "qwdtt://", ignoreCase = true)
        normalized.toUri().getQueryParameter("name")
    } catch (_: Exception) {
        null
    }

    // "-mode rawtun": raw IP packets straight through the tunnel, no WireGuard or SOCKS5 - on the
    // server's separate -listen-raw port, so only when the profile has one (QwdttConfig.rawPort).
    override fun supportsNativeTun(cfg: KernelConfig): Boolean =
        (cfg as? KernelConfig.Qwdtt)?.config?.rawPeer() != null

    // 1.4.5+: with the screen off, workers keepalive every 20s instead of 5s and are given up after
    // 60s of silence instead of 15s, so the radio can sleep; on screen on all of them are checked at once.
    override fun screenStateCommand(screenOn: Boolean): String =
        if (screenOn) "SCREEN_ON" else "SCREEN_OFF"

    // A profile on a credentials service (QwdttConfig.credsUrl): its calls are the service's, run
    // in account mode - fetched before each start, so a restart picks up calls the service changed.
    // Unreachable (a network letting only some sites through), the run goes on as if the profile
    // had no service: in its own mode (VkMode), with its own call IDs or the default ones
    // (withVkDefaults), else the ones the service last gave. A refused subscription still ends the
    // start: the server's password goes with it.
    override suspend fun prepare(ctx: KernelCommandContext, cfg: ClientConfig): ClientConfig {
        val o = (cfg.kernelConfig as KernelConfig.Qwdtt).config
        if (!o.hasCredsService()) return cfg
        val calls = try {
            TurnCredsService.credentials(o.credsUrl, o.credsToken, ctx.appUserAgent)
        } catch (_: TurnCredsService.DeniedException) {
            AppLogsState.addLog("qWDTT: the credentials service refused the subscription")
            throw KernelPrepareException(R.string.error_creds_service_denied, retryable = false)
        } catch (e: java.io.IOException) {
            AppLogsState.addLog("qWDTT: couldn't get credentials from the service: ${e.message}")
            null
        }
        val run = if (calls != null) o.copy(vkHashes = calls.keys.joinToString(",")) else {
            // In the mode the profile has on the service (vkMode: an old one's is the account).
            val base = o.copy(credsUrl = "", credsToken = "").withVkMode(o.vkMode())
            val own = if (base.usesVkTeams() || base.vkHashes.isNotBlank()) base else base.copy(
                vkHashes = TurnCredsService.knownCalls(o.credsUrl, o.credsToken).orEmpty().joinToString(",")
            )
            // VK Teams needs nothing; the calls need IDs, and joined as the VK account a sign-in (or
            // a token) - the profile never asked for one (vkSignInNeed), a run that ended on it
            // would blame the wrong thing.
            if (!own.isValid() || (own.joinsAsVkAccount() && !canJoinAsVkAccount(own, ctx.vkCookies.isNotBlank()))) {
                throw KernelPrepareException(R.string.error_creds_service_failed, retryable = true)
            }
            AppLogsState.addLog("qWDTT: going on without the service, in the profile's own mode (${own.vkMode().name.lowercase()})")
            own
        }
        return cfg.copy(kernelConfig = KernelConfig.Qwdtt(run))
    }

    // The service's credentials handed over up front (prepare fetched them): the core takes them
    // for its calls instead of asking for each one (VK_AUTH_REQUIRED) - which it does once they
    // are 9 minutes old, answered from the cache (parseLogLine).
    override fun initialStdin(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val o = (cfg.kernelConfig as KernelConfig.Qwdtt).config
        if (!o.hasCredsService()) return emptyList()
        return TurnCredsService.cached(o.credsUrl, o.credsToken).orEmpty()
            .map { (call, creds) -> turnCredsLine(call, creds) }
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val cmdArgs = mutableListOf<String>()
        val o = (cfg.kernelConfig as KernelConfig.Qwdtt).config
        cmdArgs.add("${ctx.nativeLibraryDir}/libqwdtt.so")
        val tunSocket = ctx.nativeTunSocket
        val rawPeer = if (tunSocket != null) o.rawPeer() else null
        val rawMode = tunSocket != null && rawPeer != null
        if (tunSocket != null && rawPeer != null) {
            // Gets RAWCONF (address/DNS/MTU) from the server, prints it, then waits on this
            // abstract socket ("@" = abstract namespace for Go's net.ListenUnix) for the TUN.
            cmdArgs.addAll(
                listOf(
                    "-mode",
                    "rawtun",
                    "-peer",
                    rawPeer,
                    "-tun-fd-sock",
                    "@$tunSocket"
                )
            )
        } else {
            cmdArgs.addAll(
                listOf(
                    "-mode", "socks",
                    "-socks", cfg.socksAddr.ifBlank { ClientConfig.DEFAULT_SOCKS_ADDR },
                    "-peer", o.peer
                )
            )
        }
        cmdArgs.addAll(
            listOf(
                // VK Teams starts its own calls: the core puts its placeholder here itself.
                "-vk", if (o.usesVkTeams()) QwdttConfig.TEAMS_LINK_PLACEHOLDER else o.vkHashes,
                "-password", o.password,
                "-n", o.workerCount().toString(),
                "-listen", cfg.listenAddr.ifBlank { ClientConfig.DEFAULT_LISTEN_ADDR },
                "-obfs", o.obfsMode
            )
        )
        if (o.usesVkTeams()) {
            // The guests' TURN credentials kept across restarts (the core reuses them for up to 2
            // hours), so a reconnect doesn't register new guests - in the app's private files.
            cmdArgs.addAll(
                listOf(
                    "-vk-auth",
                    "teams",
                    "-teams-cache",
                    teamsCacheFile(ctx.filesDir).absolutePath
                )
            )
        } else if (o.accountMode()) {
            cmdArgs.addAll(
                listOf(
                    "-vk-auth",
                    "account",
                    "-account-per-hash",
                    o.accountStreamsPerCall().toString()
                )
            )
        }
        if (o.turnTcp) cmdArgs.add("-turn-tcp")
        if (o.noTls) cmdArgs.add("-notls")
        if (o.manualCaptcha) cmdArgs.addAll(listOf("-captcha-mode", "wv"))
        if (o.goDns.isNotBlank() && o.goDns != GoDns.DEFAULT) cmdArgs.addAll(listOf("-go-dns", o.goDns))
        if (o.diagKey.isNotBlank()) cmdArgs.addAll(listOf("-diag-key", o.diagKey))
        cmdArgs.addAll(listOf("-device-id", o.resolvedDeviceId(ctx.androidId)))
        // The current network's DNS: the fallback when -go-dns doesn't answer, and the main one
        // for -go-dns operator (1.4.5+).
        if (ctx.networkDnsServers.isNotEmpty()) {
            cmdArgs.addAll(listOf("-dns-fallback", ctx.networkDnsServers.joinToString(",")))
        }
        if (!rawMode && cfg.isSocksAuthEnabled) {
            cmdArgs.add("-socks-auth")
            cmdArgs.addAll(listOf("-socks-user", cfg.socksUser))
            cmdArgs.addAll(listOf("-socks-pass", cfg.socksPass))
        }
        return cmdArgs
    }

    // go_client has no debug level: periodic stats (still parsed for "Активных:", see below), Raw
    // TUN timing diagnostics, and the per-stream/per-worker steps of every (re)connect - VK Calls
    // auth steps and the TURN URLs they got, the TURN URL dump, cached-creds reuse, worker
    // registration and TURN transport choice. As 1.5.1 words them.
    override fun isNoise(line: String): Boolean =
        QWDTT_NOISE_MARKERS.any { line.contains(it) } ||
                (line.contains("[VKCalls] Шаг ") && line.contains(" получен"))

    private val QWDTT_NOISE_MARKERS = listOf(
        "[СТАТИСТИКА]",
        "[RAW-DIAG ",
        "[VKCalls] turn_server.urls[",
        "[VK Auth] TURN-адресов:",
        "[VK Auth]   [",
        "[VK Auth] Креды из кэша",
        // VK Teams' equivalent, once per stream on every (re)connect.
        "[VK Teams] Креды получены из кэша",
        "[VK Auth] Пауза ",
        "[ДИСП] Воркер #",
        "] TURN UDP (",
        "] TURN TCP ("
    )

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // On a credentials service: a renewal found the subscription refused - the run ends, as
        // a start would (prepare), instead of going on as the VK account.
        if (state.credsServiceDenied) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                val reason = ctx.getString(R.string.error_creds_service_denied)
                CoreServiceState.setStatus(CoreStatus.Error(reason))
                ctx.setLastFailureReason(reason)
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // On a credentials service: a renewal it couldn't give - a restart, not an error: its start
        // fetches the calls again, or goes on in the profile's own mode (prepare). The watchdog's
        // restart, the run having been up.
        if (state.credsServiceRestart) {
            AppLogsState.addLog("qWDTT: restarting without the credentials service's renewal")
            return true
        }

        // Account mode: a call join found the WebView signed out of VK, or VK refused the token -
        // every other join would too, so the run ends here instead of the core asking again and again.
        if (state.vkSignInNeeded || state.vkTokenRejected) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                val reason = ctx.getString(
                    if (state.vkTokenRejected) R.string.error_vk_token_invalid
                    else R.string.error_vk_signin_needed
                )
                CoreServiceState.setStatus(CoreStatus.Error(reason))
                ctx.setLastFailureReason(reason)
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // VK lets no anonymous guests into calls: the profile's "VK account" mode is the way in.
        if (stopOnVkAnonymousBlocked(
                line,
                lower,
                state,
                ctx,
                R.string.error_vk_anon_blocked_account
            )
        ) return true

        // 0a. Account mode ("-vk-auth account"): "VK_AUTH_REQUIRED|<call link>" - the core waits (up
        // to 5 min) for "TURN_CREDS|<link>|<base64 JSON>" on stdin, the TURN server VK gives the
        // account in that call; "TURN_CREDS|error:..." gives up this ask. It asks again for a link
        // once the last answer's credentials stop working.
        if (line.startsWith("VK_AUTH_REQUIRED|")) {
            val link = line.substringAfter('|').trim()
            if (CoreServiceState.status.value !is CoreStatus.Connected && canUpdateConnectingStatus()) {
                markConnecting()
                state.startupEmitted = true
            }
            // From the profile's credentials service - off the output loop, a renewal waits on the
            // network. Unreachable, the profile's own mode, as a start would go on (prepare): joined
            // as the VK account in place, keeping the run; any other mode - or the service no longer
            // offering this call - is a restart (credsServiceRestart). Asked when the credentials
            // are near their end (TurnCredsService.EXPIRY_MARGIN_MS): the run has little left anyway.
            val o = (cfg.kernelConfig as KernelConfig.Qwdtt).config
            if (o.hasCredsService()) ctx.launch {
                val calls = try {
                    TurnCredsService.credentials(o.credsUrl, o.credsToken, ctx.appUserAgent)
                } catch (_: TurnCredsService.DeniedException) {
                    AppLogsState.addLog("qWDTT: the credentials service refused the subscription")
                    state.credsServiceDenied = true
                    ctx.writeToKernel(TURN_CREDS_CANCELLED)
                    return@launch
                } catch (e: java.io.IOException) {
                    AppLogsState.addLog("qWDTT: couldn't renew credentials from the service: ${e.message}")
                    null
                }
                val creds = calls?.get(link)
                when {
                    creds != null -> ctx.writeToKernel(turnCredsLine(link, creds))
                    calls == null && o.vkMode() == VkMode.ACCOUNT && canJoinAsVkAccount(o, ctx.vkSignedIn) ->
                        joinAsVkAccount(ctx, state, link, o)
                    else -> {
                        if (calls != null) AppLogsState.addLog("qWDTT: the credentials service no longer offers this call")
                        state.credsServiceRestart = true
                        ctx.writeToKernel(TURN_CREDS_CANCELLED)
                    }
                }
            } else joinAsVkAccount(ctx, state, link, o)
            return false
        }

        // Benign SOCKS5 IPv6 routing noise (the official qWDTT client filters the same thing) -
        // not an error, don't touch the status.
        if (lower.contains("socks") && (lower.contains("blocked by rules") || lower.contains("ipv6"))) {
            return false
        }

        // 0. "-mode rawtun" (supportsNativeTun): the server's RAWCONF, printed as a box -
        //   ╔══════════════ RAW Конфиг ══════════════╗
        //   ║ IP = 10.66.0.2                          ║   (the tunnel address, /32)
        //   ║ DNS = 1.1.1.1,8.8.8.8                   ║
        //   ║ MTU = 1280                              ║
        //   ╚══════════════════════════════════════╝
        // after which the binary waits on its -tun-fd-sock for the TUN built from these.
        if (line.contains("RAW Конфиг")) {
            state.rawConfigOpen = true
            state.rawConfigIp = null
            state.rawConfigDns = null
            state.rawConfigMtu = null
            return false
        }
        if (state.rawConfigOpen) {
            RAW_CONFIG_FIELD.find(line)?.let { m ->
                when (m.groupValues[1]) {
                    "IP" -> state.rawConfigIp = m.groupValues[2]
                    "DNS" -> state.rawConfigDns = m.groupValues[2]
                    "MTU" -> state.rawConfigMtu = m.groupValues[2].toIntOrNull()
                }
            }
            if (line.contains("╚")) {
                state.rawConfigOpen = false
                val ip = state.rawConfigIp
                val mtu = state.rawConfigMtu
                if (ip != null && mtu != null) {
                    val dns = state.rawConfigDns.orEmpty().split(',').map(String::trim)
                        .filter(String::isNotEmpty)
                    ctx.onNativeTunConfig(ip, dns, mtu)
                    if (canUpdateConnectingStatus()) markConnecting()
                    state.startupEmitted = true
                }
            }
            return false
        }
        // The TUN reached the binary and traffic flows - rawtun's own "connected", in place of
        // "[SOCKS] listening", which that mode never prints.
        if (lower.contains("[raw] tun подключён")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
            }
            state.startupEmitted = true
            return false
        }

        // 1. Hard errors ("[RAW] Ошибка"/"Некорректный RAWCONF": rawtun got no usable config or
        // socket - a restart asks for the same thing again)
        if (lower.startsWith("panic") || lower.contains("fatal_auth") ||
            lower.contains("нужны -peer и -vk") || lower.contains("нужен -password") ||
            lower.contains("[raw] ошибка") || lower.contains("некорректный rawconf")
        ) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // 2. Captcha - the binary prints "CAPTCHA_SOLVE|mode|redirectURI|sessionToken" and waits
        // for a token back over stdin ("CAPTCHA_RESULT|<token>"). mode=auto is a first, ~10s
        // attempt the binary makes on its own automated chain - not enough time for a human to
        // react, and it has its own internal fallbacks, so we only step in for mode=manual (the
        // final fallback once that whole chain is exhausted) or mode=selected (the binary's own
        // automatic solving is disabled entirely - QwdttConfig.manualCaptcha / "-captcha-mode wv").
        // Either way the binary times out and retries on its own if we never respond, so silently
        // ignoring "auto" here is safe.
        if (line.startsWith("CAPTCHA_SOLVE|")) {
            val parts = line.removePrefix("CAPTCHA_SOLVE|").split("|", limit = 3)
            if (parts.size == 3 && (parts[0].equals("manual", ignoreCase = true) || parts[0].equals(
                    "selected",
                    ignoreCase = true
                ))
            ) {
                val redirectUri = parts[1]
                if (redirectUri.isNotBlank() && CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    state.captchaSessionCounter += 1
                    ctx.setPendingCaptchaSessionId(state.captchaSessionCounter)
                    // Worker groups are spread over every -vk hash (go_client/group.go), so the
                    // others may well be carrying the tunnel meanwhile - see requestCaptcha.
                    requestCaptcha(
                        ctx, CaptchaSession(
                            redirectUri, state.captchaSessionCounter,
                            needsResultToken = true, partial = state.activeWorkers > 0
                        )
                    )
                }
            }
            return false
        }
        // The binary stopped waiting on its own (webview timeout, go_client/creds.go) - closing the
        // dialog no longer cancels it, so the pending session would otherwise outlive it.
        if (lower.contains("[капча] ошибка решения")) clearStaleCaptcha(ctx)

        // The periodic stats line's totals, every 3s - in rawtun the bytes through the TUN itself,
        // which is what hev would otherwise have counted for the VPN.
        QWDTT_TRAFFIC_REGEX.find(line)?.let { m ->
            val down = m.groupValues[1].toDoubleOrNull()
            val up = m.groupValues[2].toDoubleOrNull()
            if (down != null && up != null) ctx.onNativeTunTraffic(mbToBytes(down), mbToBytes(up))
        }

        // 3. Connected - "[SOCKS] listening" is the definitive signal; the periodic stats line's
        // "Активных: N" (N>0) is a fallback in case that line scrolled past unseen.
        val activeMatch = QWDTT_ACTIVE_REGEX.matcher(line)
        val statsLine = activeMatch.find()
        if (statsLine) {
            state.activeWorkers = activeMatch.group(1)?.toIntOrNull() ?: 0
            syncCaptchaWithTunnel(ctx, alive = state.activeWorkers > 0)
        }
        if (lower.contains("[socks] listening") || (statsLine && state.activeWorkers > 0)) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
                state.startupEmitted = true
            }
        }

        // 4. Connecting / progress - without this the binary never leaves CoreStatus.Starting on
        // its own and can exceed CoreManager's startup timeout. "relay:"/"[DTLS] Соединение с
        // <peer> установлено" print once per worker (up to -n of them, staggered over ~1s) - guard on
        // "not already Connected" so a later worker's turn doesn't flap the status back down
        // once "[SOCKS] listening"/active-count already declared the tunnel up.
        if (CoreServiceState.status.value !is CoreStatus.Connected && (
                    lower.contains("креды ok") || lower.contains("[wrap]") ||
                            (lower.contains("[turn]") && !lower.contains("ошибка") && !lower.contains(
                                "не удалось"
                            ) && !lower.contains("неполный ответ")) ||
                            lower.contains("relay:") || lower.contains("[прямой]") ||
                            (lower.contains("[dtls] соединение с ") && lower.contains("установлено"))
                    )
        ) {
            if (canUpdateConnectingStatus()) {
                markConnecting()
                state.startupEmitted = true
            }
        }

        return false
    }

    /** The answer to "VK_AUTH_REQUIRED|[link]": go_client/vk_account.go's handleTurnCredsStdinLine. */
    fun turnCredsLine(link: String, creds: VkTurnCreds): String {
        val json = JSONObject()
            .put("u", creds.username)
            .put("p", creds.password)
            .put("urls", JSONArray(creds.urls))
        return "TURN_CREDS|$link|" + Base64.getEncoder()
            .encodeToString(json.toString().toByteArray(Charsets.UTF_8))
    }

    private const val TURN_CREDS_CANCELLED = "TURN_CREDS|error:cancelled"

    // Whether a credentials service's fallback has a way in as the VK account: the token, by token
    // (withVkDefaults filled in the settings' one), the sign-in otherwise.
    private fun canJoinAsVkAccount(o: QwdttConfig, signedIn: Boolean): Boolean =
        o.joinToken()?.isNotEmpty() ?: signedIn

    // The call joined as the app's VK account, or the token's (VkCallJoin), its TURN server handed
    // to the core.
    private fun joinAsVkAccount(
        ctx: KernelLogContext,
        state: BinaryOutputState,
        link: String,
        o: QwdttConfig
    ) {
        ctx.joinVkCall(link, o.joinToken()) { result ->
            when (result) {
                is VkCallJoinResult.Joined -> ctx.writeToKernel(turnCredsLine(link, result.creds))

                VkCallJoinResult.TokenRejected -> {
                    AppLogsState.addLog("VK: the token was rejected")
                    state.vkTokenRejected = true
                    ctx.writeToKernel(TURN_CREDS_CANCELLED)
                }

                VkCallJoinResult.SignInNeeded -> {
                    AppLogsState.addLog("VK: the call page asked to sign in - signed out of VK")
                    state.vkSignInNeeded = true
                    ctx.writeToKernel(TURN_CREDS_CANCELLED)
                }

                is VkCallJoinResult.Failed -> {
                    AppLogsState.addLog("VK: couldn't join the call as the account: ${result.reason}")
                    ctx.writeToKernel(TURN_CREDS_CANCELLED)
                }
            }
        }
    }

    // go_client's periodic "[СТАТИСТИКА] Активных: N | ..." line - a fallback Connected signal
    // for when "[SOCKS] listening" was missed (e.g. log ring buffer already rotated past it).
    private val QWDTT_ACTIVE_REGEX = Pattern.compile("""Активных:\s*(\d+)""")

    // "... | ↓12.34 МБ / ↑1.23 МБ" - go_client's stats.go, %.2f of MiB.
    private val QWDTT_TRAFFIC_REGEX = Regex("""↓([\d.]+) МБ / ↑([\d.]+) МБ""")

    private fun mbToBytes(mb: Double): Long = (mb * 1024 * 1024).toLong()

    // One field line of the "RAW Конфиг" box: "║ IP = 10.66.0.2      ║".
    private val RAW_CONFIG_FIELD = Regex("""\b(IP|DNS|MTU) = (\S+)""")
}
