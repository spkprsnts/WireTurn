package com.wireturn.app.kernel

import android.content.Context
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.ui.activities.kernel.FreeTurnConfigActivity
import java.util.regex.Pattern

object FreeTurnKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.FREETURN
    override val sensitiveCommandFlags: Set<String> = setOf("-obf-key", "-links", "-sub")

    override fun logLabel(cfg: KernelConfig): String =
        "FreeTurn (${(cfg as KernelConfig.FreeTurn).config.peer})"

    // -advanced-captcha logs its local captcha page in full, VK's session_token in the query.
    override fun redactLogLine(line: String): String =
        if ("localhost:" in line || "127.0.0.1:" in line) LOCAL_CAPTCHA_QUERY_REGEX.replace(line, "$1?<redacted>")
        else line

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
            config.obfProfile.takeIf { it.isNotBlank() && it != "none" }
                ?.replaceFirstChar(Char::uppercase),
            context.getString(R.string.kernel_tag_bond)
                .takeIf { config.mode == "tcp" && config.bond },
            // Direct skips VK and its captcha altogether - buildCommand leaves the flag out there too.
            context.getString(R.string.kernel_tag_manual_captcha)
                .takeIf { config.manualCaptcha && !config.isDirect },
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
            if (o.manualCaptcha) cmdArgs.add("-manual-captcha")
            else if (o.advancedCaptcha) cmdArgs.add("-advanced-captcha")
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
    // only proof the tunnel reaches our server, see point 2 of parseLogLine. And -advanced-captcha's
    // page URL, which the core logs in full only at debug level (its session_token is in the query).
    override fun parsesDebugLine(line: String): Boolean =
        DTLS_ESTABLISHED_REGEX.containsMatchIn(line) || DTLS_CLOSED_REGEX.containsMatchIn(line) ||
            POW_CAPTURE_URL_REGEX.containsMatchIn(line)

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // VK lets no anonymous guests into calls, and this kernel has no other way in.
        if (stopOnVkAnonymousBlocked(line, lower, state, ctx, R.string.error_vk_anon_blocked)) return true

        // 1. Hard Errors
        if (lower.startsWith("panic:") || lower.startsWith("fatal error:") ||
            lower.contains("all vk credentials failed") || lower.contains("fatal_captcha")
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
            if (state.freeTurnTcpActive > 0) markConnected(state, ctx) else onTunnelLost(ctx)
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
            if (state.freeTurnDtlsOpen == 0) onTunnelLost(ctx)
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

        // 4. Captcha
        handleCaptchaEvents(line, lower, state, ctx)

        // 5. Soft Errors / Progress
        if (lower.contains("quota")) {
            // Log it but keep running or let watchdog handles it if it exits
            state.startupEmitted = true
        }

        return false
    }

    private fun handleCaptchaEvents(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext
    ) {
        // -advanced-captcha: the core waits for a real browser to compute the captcha's PoW on its
        // local page - loaded in a hidden WebView, nothing shown to the user - and logs when that
        // wait is over either way (it then solves on its own, or with the plain solver).
        POW_CAPTURE_URL_REGEX.find(line)?.let { match ->
            ctx.showBackgroundCaptchaPage(match.groupValues[1])
            return
        }
        if (lower.contains("browser pow received") || lower.contains("browser pow wait ended")) {
            ctx.hideBackgroundCaptchaPage()
            return
        }

        if (line.contains("Triggering manual captcha fallback")) {
            if (CoreServiceState.status.value !is CoreStatus.CaptchaRequired) {
                state.startupEmitted = true
            }
        }

        val captchaMatcher = CAPTCHA_URL_REGEX.matcher(line)
        val freeTurnMatcher = FREE_TURN_CAPTCHA_REGEX.matcher(line)
        val finalMatcher =
            if (freeTurnMatcher.find()) freeTurnMatcher else if (captchaMatcher.find()) captchaMatcher else null

        if (finalMatcher != null) {
            val captchaUrl = finalMatcher.group(1)!!
            if (CoreServiceState.captchaSession.value?.url == captchaUrl) return

            state.captchaSessionCounter += 1
            // Each link has its own VK provider, and the binary only gives up (FATAL_CAPTCHA) once
            // no stream is left - see requestCaptcha.
            requestCaptcha(
                ctx,
                CaptchaSession(
                    captchaUrl,
                    state.captchaSessionCounter,
                    partial = tunnelAlive(state)
                )
            )
            state.captchaActive = true
        }

        // The manual solver's own outcome lines (internal/provider/vk/internal/vkauth/token_call.go).
        // Only one manual captcha runs at a time (vk.proxyManualMu), so these always belong to the
        // shown one - unlike other streams' auth/allocation lines, which keep coming meanwhile.
        if (state.captchaActive && CAPTCHA_DONE_MARKERS.any { lower.contains(it) }) {
            CoreServiceState.setCaptchaSession(null)
            state.captchaActive = false
            if (tunnelAlive(state)) {
                markConnected(state, ctx)
            } else if (CoreServiceState.status.value is CoreStatus.Connecting) {
                markConnecting()
            }
        }
    }

    private fun tunnelAlive(state: BinaryOutputState) =
        state.freeTurnDtlsOpen > 0 || state.freeTurnTcpActive > 0

    private fun markConnected(state: BinaryOutputState, ctx: KernelLogContext) {
        if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
            syncCaptchaWithTunnel(ctx, alive = true)
            CoreServiceState.setStatus(CoreStatus.Connected)
            ctx.updateNotification(ctx.getString(R.string.core_active))
            state.startupEmitted = true
        }
    }

    // The last stream went down: a pending partial captcha is now what keeps the tunnel down.
    private fun onTunnelLost(ctx: KernelLogContext) {
        if (CoreServiceState.captchaSession.value?.partial == true) {
            syncCaptchaWithTunnel(ctx, alive = false)
        } else if (CoreServiceState.status.value is CoreStatus.Connected) {
            markConnecting()
        }
    }

    private val CAPTCHA_DONE_MARKERS = listOf(
        "[captcha] got token from browser",
        "[captcha] manual captcha failed",
        "[captcha] manual solver error",
        "[captcha] solve interrupted",
        "[captcha] captcha unavailable"
    )
    private val DTLS_ESTABLISHED_REGEX = Regex("""\[STREAM \d+] Established DTLS connection""")
    private val DTLS_CLOSED_REGEX = Regex("""\[STREAM \d+] Closed DTLS connection""")
    private val TCP_ACTIVE_REGEX =
        Pattern.compile("""\[session \d+] (?:connected|disconnected) \(active: (\d+)\)""")
    private val CAPTCHA_URL_REGEX =
        Pattern.compile("""Open this URL in your browser:\s*(https?://\S+)""")

    // -advanced-captcha's wait for the browser PoW: the core's local page to load for it, in full
    // only on its own debug line (the regular "waiting for browser PoW computation" one shows it
    // without query values).
    private val POW_CAPTURE_URL_REGEX = Regex("""browser PoW page (http://\S+)""")

    // The core's local captcha page with its query - VK's session_token for the captcha in it.
    private val LOCAL_CAPTCHA_QUERY_REGEX = Regex("""(http://(?:localhost|127\.0\.0\.1):\d+/\S*?)\?\S+""")

    // 4.x logs the manual-captcha banner through its logger ("[WARN] <prefix>: if the browser did
    // not open, go to http://localhost:<port>") instead of the old stdout "manually open this URL:".
    private val FREE_TURN_CAPTCHA_REGEX = Pattern.compile(
        """(?:manually open this URL:|Open this URL in your browser:|if the browser did not open, go to)\s*(https?://\S+)"""
    )
}
