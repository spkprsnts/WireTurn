package com.wireturn.app.kernel

import android.content.Context
import com.google.gson.JsonObject
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.ui.activities.kernel.FreeTurnConfigActivity
import java.io.File
import java.security.MessageDigest
import java.util.regex.Pattern

object FreeTurnKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.FREETURN
    override val sensitiveCommandFlags: Set<String> = setOf("-obf-key", "-links", "-sub")

    override fun logLabel(cfg: KernelConfig): String =
        "FreeTurn (${(cfg as KernelConfig.FreeTurn).config.peer})"

    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        listenAddrChanged(old, new)

    // freeturn:// doesn't carry the VK call links (per its docs they're account/session-specific,
    // left to the user to fill in locally), so a subscription's entry almost always comes back
    // without them - a refresh would wipe the ones added here.
    override fun mergeSubscriptionUpdate(old: KernelConfig, new: KernelConfig): KernelConfig {
        val o = (old as KernelConfig.FreeTurn).config
        val n = (new as KernelConfig.FreeTurn).config
        return if (n.links.isBlank() && o.links.isNotBlank()) KernelConfig.FreeTurn(n.copy(links = o.links)) else new
    }

    override val displayNameRes: Int = R.string.kernel_freeturn
    override val configActivityClass = FreeTurnConfigActivity::class.java

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.FreeTurn).config
        return context.getString(displayNameRes) + " " + config.mode.uppercase()
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.FreeTurn).config
        val callCount = config.links.split(",").count { it.isNotBlank() }
        return listOfNotNull(
            context.getString(R.string.kernel_tag_direct).takeIf { config.isDirect },
            context.getString(R.string.kernel_tag_workspace).takeIf { config.usesWorkspace },
            config.obfProfile.takeIf { it.isNotBlank() && it != "none" }
                ?.replaceFirstChar(Char::uppercase),
            context.getString(R.string.kernel_tag_bond)
                .takeIf { config.mode == "tcp" && config.bond },
            context.getString(R.string.kernel_tag_call_count, callCount).takeIf { callCount > 1 }
        )
    }

    // Direct skips VK entirely - same mark as the app's own direct-route state.
    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int =
        if ((cfg as KernelConfig.FreeTurn).config.isDirect) R.drawable.ethernet_24px else R.drawable.ic_vk

    // FreeTurn dropped its tcp tunnel mode entirely (v3.0.0+) - it's udp-only now, unconditionally,
    // unless the config's own `mode` says otherwise.
    override fun requiredTransport(cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.FreeTurn).config
        return config.mode.lowercase().takeIf { it == "tcp" || it == "udp" } ?: "udp"
    }

    override val defaultProfileName: String = "FreeTurn Server"

    override fun decodeUri(uri: String): KernelConfig? =
        FreeTurnConfig.parse(uri)?.let { KernelConfig.FreeTurn(it) }

    override fun displayNameFromUri(uri: String): String? = try {
        val base64 = uri.substringAfter("freeturn://")
        val jsonStr = String(android.util.Base64.decode(base64, android.util.Base64.URL_SAFE))
        com.google.gson.JsonParser.parseString(jsonStr).asJsonObject.get("name")?.asString
    } catch (_: Exception) {
        null
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val cmdArgs = mutableListOf<String>()
        val o = (cfg.kernelConfig as KernelConfig.FreeTurn).config
        cmdArgs.add("${ctx.nativeLibraryDir}/libfreeturn.so")
        cmdArgs.addAll(
            listOf(
                "-listen", cfg.listenAddr.ifBlank { ClientConfig.DEFAULT_LISTEN_ADDR },
                "-provider", o.provider,
                "-peer", o.peer,
                "-n", o.n.toString(),
                "-obf-profile", o.obfProfile,
                "-dns-mode", o.dnsMode,
                // internal/logx "[DEBUG]" lines - kept or dropped by the log level setting;
                // parseLogLine only sees the DTLS session ones (see parsesDebugLine).
                "-debug"
            )
        )
        // The VK relay's own settings - the direct provider ignores all of these upstream, so
        // they're left out rather than shown in the logged command as if they applied.
        if (!o.isDirect) {
            cmdArgs.addAll(
                listOf(
                    "-transport", o.transport,
                    "-streams-per-cred", o.streamsPerCred.toString(),
                    "-platform", o.platform
                )
            )
            if (o.links.isNotBlank()) {
                cmdArgs.add("-links")
                cmdArgs.add(o.links)
            }
            // 5.0+: VK Calls only with an account's web session - the one the app's WebViews
            // hold. WorkSpace links need none: the core joins those as a guest.
            if (!o.usesWorkspace) {
                val session = prepareVkSession(ctx.filesDir, ctx.vkCookies, ctx.webUserAgent)
                cmdArgs.addAll(listOf("-vk-cookies-file", session.absolutePath))
            }
        }
        if (o.obfTiming != "0" && o.obfTiming.isNotBlank()) {
            cmdArgs.add("-obf-timing")
            cmdArgs.add(o.obfTiming)
        }
        if (o.sub.isNotBlank()) {
            cmdArgs.add("-sub")
            cmdArgs.add(o.sub)
        }
        if (o.obfProfile != "none" && o.obfKey.isNotBlank()) {
            cmdArgs.add("-obf-key")
            cmdArgs.add(o.obfKey)
        }
        if (o.dnsServers.isNotBlank()) {
            cmdArgs.add("-dns-servers")
            cmdArgs.add(o.dnsServers)
        }
        if (o.clientId.isNotBlank()) {
            cmdArgs.add("-client-id")
            cmdArgs.add(o.clientId)
        }
        if (o.mode == "tcp") {
            cmdArgs.add("-mode")
            cmdArgs.add("tcp")
            if (o.bond) cmdArgs.add("-bond")
            val default = FreeTurnConfig()
            if (o.kcpNodelay != default.kcpNodelay) cmdArgs.addAll(
                listOf(
                    "-kcp-nodelay",
                    o.kcpNodelay.toString()
                )
            )
            if (o.kcpInterval != default.kcpInterval) cmdArgs.addAll(
                listOf(
                    "-kcp-interval",
                    o.kcpInterval.toString()
                )
            )
            if (o.kcpResend != default.kcpResend) cmdArgs.addAll(
                listOf(
                    "-kcp-resend",
                    o.kcpResend.toString()
                )
            )
            if (o.kcpNc != default.kcpNc) cmdArgs.addAll(listOf("-kcp-nc", o.kcpNc.toString()))
            if (o.kcpSndwnd != default.kcpSndwnd) cmdArgs.addAll(
                listOf(
                    "-kcp-sndwnd",
                    o.kcpSndwnd.toString()
                )
            )
            if (o.kcpRcvwnd != default.kcpRcvwnd) cmdArgs.addAll(
                listOf(
                    "-kcp-rcvwnd",
                    o.kcpRcvwnd.toString()
                )
            )
            if (o.kcpMtu != default.kcpMtu) cmdArgs.addAll(listOf("-kcp-mtu", o.kcpMtu.toString()))
            if (o.kcpAcknodelay != default.kcpAcknodelay) cmdArgs.addAll(
                listOf(
                    "-kcp-acknodelay",
                    o.kcpAcknodelay.toString()
                )
            )
        }
        return cmdArgs
    }

    // pion's TURN client warnings, bridged per stream by internal/transport/turndial/logbridge.go
    // ("[STREAM N] [turnc] Failed to refresh permissions ..."). permwatch.go already watches them
    // and logs its own "TURN channel-bind умер - рецикл allocation" once the channel is really dead.
    override fun isNoise(line: String): Boolean = line.contains("] [turnc] ")

    // UDP mode's per-stream DTLS session to the server (internal/proxy/udprelay/loop.go) - the
    // only proof the tunnel reaches our server, see point 2 of parseLogLine.
    override fun parsesDebugLine(line: String): Boolean =
        DTLS_ESTABLISHED_REGEX.containsMatchIn(line) || DTLS_CLOSED_REGEX.containsMatchIn(line)

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // 0. No VK session, or one VK no longer takes: the core gives up (VK_SESSION_REQUIRED/
        // VK_SESSION_EXPIRED, or its session file had no cookies at all) - a sign-in fixes it, a
        // restart doesn't.
        if (VK_SESSION_ERRORS.any { lower.contains(it) }) {
            fail(ctx.getString(R.string.error_vk_signin_needed), state, ctx)
            return true
        }
        // VK WorkSpace asked for a CAPTCHA: only the core's mobile library can show one (in its
        // own WebView), the CLI run here gives up on the link for good - a restart asks again.
        if (lower.contains(WORKSPACE_CAPTCHA_ERROR)) {
            fail(ctx.getString(R.string.error_workspace_captcha), state, ctx)
            return true
        }
        // The link's call is over, or it never was a guest link.
        if (WORKSPACE_LINK_ERRORS.any { lower.contains(it) }) {
            fail(ctx.getString(R.string.error_workspace_link), state, ctx)
            return true
        }

        // 1. Hard Errors
        if (lower.startsWith("panic:") || lower.startsWith("fatal error:") ||
            lower.contains("all vk credentials failed")
        ) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // 4.x waits for the server to acknowledge its Client ID, which pre-4.0 servers never do -
        // but only after "Established DTLS connection", so without this the status would flap
        // Connected/Connecting on every 10-30s retry while nothing ever gets through. Logged as
        // "[STREAM N] DTLS: failed to write client ID: ..." (UDP) or "[session N] setup error:
        // send client ID: ..." (TCP), both carrying clientsdb.ErrNoIDAck's own text. Needs a repeat
        // (see BinaryOutputState.freeTurnNoIdAckCounter) - a single one can be plain packet loss.
        if (lower.contains("server did not acknowledge client id") &&
            state.freeTurnNoIdAckCounter.recordAndCheckThreshold()
        ) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_freeturn_server_outdated)))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // 2. Connected
        // TCP mode: stay Connected while any session in the pool is up, not just on the exact
        // "connected" line.
        val tcpActiveMatch = TCP_ACTIVE_REGEX.matcher(line)
        if (tcpActiveMatch.find()) {
            state.freeTurnTcpActive = tcpActiveMatch.group(1)?.toIntOrNull() ?: 0
            if (state.freeTurnTcpActive > 0) markConnected(state, ctx) else onTunnelLost()
        }

        // UDP mode: "TURN allocation up" only means VK's relay handed out an allocation - a wrong
        // peer address or obf key still gets one. The stream's DTLS handshake then runs through
        // that allocation to our server, so an established DTLS session is the real signal, and
        // the tunnel is down once the last one closes ("Closed" is only logged for sessions that
        // got established, so the count stays balanced).
        if (DTLS_ESTABLISHED_REGEX.containsMatchIn(line)) {
            state.freeTurnDtlsOpen++
            markConnected(state, ctx)
        } else if (DTLS_CLOSED_REGEX.containsMatchIn(line)) {
            state.freeTurnDtlsOpen = (state.freeTurnDtlsOpen - 1).coerceAtLeast(0)
            if (state.freeTurnDtlsOpen == 0) onTunnelLost()
        } else if (lower.contains("] turn allocation up") && state.freeTurnDtlsOpen == 0) {
            // Progress while nothing is up yet; with other streams already carrying traffic, a
            // re-allocation of one of them says nothing about the tunnel as a whole.
            if (canUpdateConnectingStatus()) {
                markConnecting()
                state.startupEmitted = true
            }
        }

        // 3. Connecting / Progress - without this the binary never leaves CoreStatus.Starting
        // on its own and can exceed CoreManager's startup timeout. With other streams already up,
        // one stream's re-auth or backoff says nothing about the tunnel as a whole.
        if (!tunnelAlive(state) && (lower.contains("provider=") ||
                    lower.contains("[vk auth] connecting identity") ||
                    lower.contains("[vk auth] trying credentials") ||
                    lower.contains("backing off for") ||
                    (lower.contains("[session ") && lower.contains("disconnected") && lower.contains(
                        "reconnecting"
                    )))
        ) {
            if (canUpdateConnectingStatus()) {
                markConnecting()
                state.startupEmitted = true
            }
        }

        // 4. Soft Errors / Progress
        if (lower.contains("quota")) {
            // Log it but keep running or let watchdog handles it if it exits
            state.startupEmitted = true
        }

        return false
    }

    // A run that can't get anywhere until the user does something - a restart wouldn't help.
    private fun fail(reason: String, state: BinaryOutputState, ctx: KernelLogContext) {
        if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
            CoreServiceState.setStatus(CoreStatus.Error(reason))
            ctx.setLastFailureReason(reason)
            ctx.updateNotification(ctx.getString(R.string.error_connecting))
        }
        state.startupFailed = true
    }

    private fun tunnelAlive(state: BinaryOutputState) =
        state.freeTurnDtlsOpen > 0 || state.freeTurnTcpActive > 0

    private fun markConnected(state: BinaryOutputState, ctx: KernelLogContext) {
        if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
            CoreServiceState.setStatus(CoreStatus.Connected)
            ctx.updateNotification(ctx.getString(R.string.core_active))
            state.startupEmitted = true
        }
    }

    // The last stream went down.
    private fun onTunnelLost() {
        if (CoreServiceState.status.value is CoreStatus.Connected) markConnecting()
    }

    /**
     * The core's -vk-cookies-file (its vk_session.json format: {"cookies": "<Cookie header>",
     * "ua": ...}) holding [cookies], the app WebViews' VK session. The core writes VK's rotated
     * cookies back into it, so it's only rewritten when the WebViews' session changed since it was
     * last written (a sign-in, another account, a sign-out) - otherwise the core's newer copy stays.
     * Signed out, it gets no cookies, and the core stops with an error asking for them.
     */
    fun prepareVkSession(filesDir: File, cookies: String, userAgent: String): File {
        val file = File(filesDir, VK_SESSION_FILE)
        val marker = File(filesDir, "$VK_SESSION_FILE.src")
        val source = sha256(cookies)
        if (file.exists() && marker.exists() && runCatching { marker.readText() }.getOrNull() == source) return file
        val json = JsonObject().apply {
            addProperty("cookies", cookies)
            if (userAgent.isNotBlank()) addProperty("ua", userAgent)
        }
        file.writeText(json.toString())
        marker.writeText(source)
        return file
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private const val VK_SESSION_FILE = "freeturn_vk_session.json"

    // internal/provider/vk/internal/vkauth's ErrSessionRequired/ErrSessionExpired and
    // ErrInvalidCookies, as the core's last error line has them.
    private val VK_SESSION_ERRORS =
        listOf("vk_session_required", "vk_session_expired", "empty or invalid cookies")

    // internal/provider/workspace's errors, as "VK WorkSpace: <error>" (guest.go, workspace.go).
    private const val WORKSPACE_CAPTCHA_ERROR = "automatic captcha handler is unavailable"
    private val WORKSPACE_LINK_ERRORS =
        listOf("guest invitation rejected", "vk workspace: invalid guest")
    private val DTLS_ESTABLISHED_REGEX = Regex("""\[STREAM \d+] Established DTLS connection""")
    private val DTLS_CLOSED_REGEX = Regex("""\[STREAM \d+] Closed DTLS connection""")
    private val TCP_ACTIVE_REGEX =
        Pattern.compile("""\[session \d+] (?:connected|disconnected) \(active: (\d+)\)""")
}
