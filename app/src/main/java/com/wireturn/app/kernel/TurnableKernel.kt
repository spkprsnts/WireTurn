package com.wireturn.app.kernel

import android.content.Context
import androidx.core.net.toUri
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.ui.activities.kernel.TurnableConfigActivity
import java.io.File
import java.util.regex.Pattern

object TurnableKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.TURNABLE

    override fun logLabel(cfg: KernelConfig): String =
        "Turnable (${(cfg as KernelConfig.Turnable).config.selectedRouteId})"

    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        listenAddrChanged(old, new)

    override val displayNameRes: Int = R.string.kernel_turnable
    override val configActivityClass = TurnableConfigActivity::class.java

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Turnable).config
        val route = config.routes.find { it.routeId == config.selectedRouteId }
        val transport = route?.socket?.uppercase()?.ifBlank { null }
        return context.getString(displayNameRes) + transport?.let { " $it" }.orEmpty()
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.Turnable).config
        return listOfNotNull(
            config.platformDisplayName,
            // mpath always encrypts everything - the encryption mode only applies to the other transports.
            context.getString(R.string.kernel_tag_full_encryption).takeIf {
                config.encryption == "full" &&
                        (config.routes.find { it.routeId == config.selectedRouteId }
                            ?: config.routes.firstOrNull())?.transport != "mpath"
            },
            config.cloak?.takeIf { it.isNotBlank() && it != "none" }
                ?.replaceFirstChar(Char::uppercase),
            context.getString(R.string.kernel_tag_manual_captcha).takeIf { config.manualCaptcha }
        )
    }

    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int =
        when ((cfg as KernelConfig.Turnable).config.platformId) {
            "vk.com" -> R.drawable.ic_vk
            else -> if (outlined) R.drawable.mobile_outlined_24px else R.drawable.mobile_24px
        }

    // Route's own socket type is authoritative (tcp -> VLESS/Trojan, udp -> WireGuard/Hysteria2) -
    // see external/turnable/docs/REFERENCE.md.
    override fun requiredTransport(cfg: KernelConfig): String? {
        val config = (cfg as KernelConfig.Turnable).config
        return config.routes.find { it.routeId == config.selectedRouteId }
            ?.socket?.lowercase()?.takeIf { it == "tcp" || it == "udp" }
    }

    override val defaultProfileName: String = "Turnable Server"

    override fun decodeUri(uri: String): KernelConfig? =
        TurnableConfig.parse(uri)?.let { KernelConfig.Turnable(it) }

    override fun displayNameFromUri(uri: String): String? = try {
        uri.toUri().fragment?.split(",")?.firstOrNull()?.trim()
    } catch (_: Exception) {
        null
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val k = cfg.kernelConfig as KernelConfig.Turnable
        val cmdArgs = mutableListOf<String>()
        cmdArgs.add("${ctx.nativeLibraryDir}/libturnable.so")
        // Via -config file rather than as a positional arg (both are supported by turnable's
        // client subcommand) so the join link/key doesn't end up in the process command line,
        // which gets written verbatim to the app's own log.
        val configFile = File(ctx.filesDir, "turnable.json")
        configFile.writeText(k.config.toUri(true))
        cmdArgs.addAll(
            listOf(
                "client",
                "-l", cfg.listenAddr.ifBlank { ClientConfig.DEFAULT_LISTEN_ADDR },
                // No prompts, and no browser of its own for the manual captcha (on Android it
                // would "am start" the VK link) - the app shows that one (TurnableCaptchaDialog).
                "--no-interactive",
                // slog DEBUG level - kept or dropped by the log level setting; parseLogLine only
                // sees the few of these it uses (see parsesDebugLine).
                "--verbose",
                // Positional since 0.8 (-c is gone): a .json file read as is, the link in it.
                configFile.absolutePath
            )
        )
        return cmdArgs
    }

    // The manual captcha's local server on a random port instead of a fixed 1984 (taken by
    // another instance, or anything else) - the call link then carries it (#port=).
    // VK_FORCE_MANUAL: the manual captcha right away, no auto-solve attempts first.
    override fun environment(ctx: KernelCommandContext, cfg: ClientConfig): Map<String, String> {
        val manual = (cfg.kernelConfig as? KernelConfig.Turnable)?.config?.manualCaptcha == true
        return buildMap {
            put("VK_MANUAL_MANAGED", "1")
            if (manual) put("VK_FORCE_MANUAL", "1")
        }
    }

    // Per-peer dial retries run to hundreds of lines per session on a bad network, and a TURN
    // failure that matters is summed up separately ("peer connection failed with TURN error,
    // triggering full reconnect"). Also pion's TURN client chatter.
    override fun isNoise(line: String): Boolean =
        line.contains("peer dial failed") ||
                line.contains("scope=turnc")

    // Turnable (0.6.3+) rides out an outage for up to its SessionGrace (3 min) before starting
    // over with fresh VK credentials, and since 0.6.4 backs off up to ReconnectBackoffMax (5 min)
    // between attempts after VK platform errors - a new VK auth risks its flood limit and a
    // captcha, so let that longest wait play out, plus some margin, before CoreService's watchdog
    // restarts the whole process.
    override val connectingTimeoutMs: Long = 360_000L

    // Lines parseLogLine already checks for but Turnable logs at DEBUG: the tinymux session dying
    // (always followed by Turnable's own "tinymux session died" full reconnect, so a fresh
    // "peer online" brings Connected back) and the SRTP handshake starting.
    override fun parsesDebugLine(line: String): Boolean =
        TINYMUX_SESSION_LOST.any { line.contains(it) } || line.contains("srtp client handshake started")

    private val TINYMUX_SESSION_LOST = listOf(
        "tinymux client received disconnect",
        "tinymux client cut off unexpectedly",
        "tinymux client pong timeout"
    )

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // VK lets no anonymous guests into calls, and this kernel has no other way in.
        if (stopOnVkAnonymousBlocked(
                line,
                lower,
                state,
                ctx,
                R.string.error_vk_anon_blocked
            )
        ) return true

        // 1. Hard Errors (Watchdog won't help, needs manual fix)
        if (lower.contains("call not found") || lower.contains("join link is not valid")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_room_not_found)))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        if (lower.contains("vk signaling connect rejected: not authorized") ||
            lower.contains("failed to validate connection url") ||
            // 0.8+: the link in the config file doesn't parse - a restart reads the same one.
            lower.contains("failed to parse config") ||
            lower.contains("second shutdown signal received") ||
            ((lower.contains("panic") || lower.contains("fatal")) && !lower.contains("[info]") && !lower.contains(
                "[warn]"
            ))
        ) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // Once its auto-solver gives up, Turnable falls back to a manual captcha: a local server
        // for its userscript, and the VK call page to run it in - the app shows that page with the
        // script (TurnableCaptchaDialog). Turnable waits up to 10 minutes for the tokens it sends.
        if (lower.contains("manual captcha solve required")) {
            val manual = manualCaptchaOf(line)
            if (manual != null) {
                state.captchaSessionCounter += 1
                requestCaptcha(
                    ctx,
                    CaptchaSession(
                        url = manual.callUrl,
                        sessionId = state.captchaSessionCounter,
                        userScriptUrl = manual.userScriptUrl
                    )
                )
                state.captchaActive = true
                state.startupEmitted = true
                // Keep reading: Turnable stays up waiting for the tokens - true would stop it.
                return false
            }
            // Without its port and link there is nothing to show - waiting only runs into the
            // timeout, so stop with a readable reason.
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_turnable_vk_captcha_failed)))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // The manual captcha's outcome: the tokens came and VK auth went on, or the flow failed
        // (timed out, cancelled) - the window has nothing left to wait for either way.
        if (state.captchaActive &&
            (lower.contains("vk authorize completed") || lower.contains("vk authorize anonymous flow failed"))
        ) {
            CoreServiceState.setCaptchaSession(null)
            state.captchaActive = false
        }

        // The Turnable server turned the client down (e.g. an unknown user UUID) - since 0.6.4 the
        // relay client stops on its own instead of reconnecting forever (connection.ErrFatal), and
        // a restart would only be turned down again.
        if (lower.contains("server rejected authorization")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_turnable_auth_rejected)))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        // VK's anti-flood rejects joins while we keep hammering it, and restarting within seconds
        // only extends the block - wait it out, and surface this reason if the watchdog gives up.
        if (lower.contains("participant.check.flood")) {
            ctx.setLastFailureReason(ctx.getString(R.string.error_turnable_vk_flood))
            ctx.setMinRestartDelay(VK_FLOOD_RESTART_DELAY_MS)
            state.startupEmitted = true
            return true
        }

        // 2. Soft Errors (Transient network issues, watchdog will restart)
        val isSignalingLoopTerminated = lower.contains("vk signaling loop terminated")
        val isNormalClose = lower.contains("close 1000 (normal)")

        if (lower.contains("vk authorize anonymous flow failed") ||
            lower.contains("vk join conversation failed") ||
            (isSignalingLoopTerminated && !isNormalClose)
        ) {
            // Break reading and let watchdog restart the process
            state.startupEmitted = true
            return true
        }

        // Turnable's PoW-captcha retry loop has no attempt cap and hammers the same broken
        // request forever - surface a clear error after a few failures instead of relying on
        // the generic 120s connecting-timeout watchdog. Gated on network being up so a dropped
        // connection isn't miscounted as a captcha failure.
        if (lower.contains("vk captcha solve failed") && ctx.isNetworkAvailable()) {
            if (state.vkCaptchaSolveFailCounter.recordAndCheckThreshold()) {
                // "pow arguments not found" means the captcha page itself is broken (e.g. VK
                // changed markup) - restarting won't fix that. Anything else is likely transient.
                if (lower.contains("captcha pow arguments not found")) {
                    if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                        CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_turnable_vk_captcha_failed)))
                        ctx.updateNotification(ctx.getString(R.string.error_connecting))
                    }
                    state.startupFailed = true
                } else {
                    state.startupEmitted = true
                }
                return true
            }
        }

        if (lower.contains("failed to start vpn client")) {
            val errorPart = line.substringAfterLast(":").trim()
            val lowerError = errorPart.lowercase()
            if (lowerError.contains("read tcp") || lowerError.contains("timeout") || lowerError.contains(
                    "abort"
                )
            ) {
                state.startupEmitted = true
                return true
            }
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(
                    CoreStatus.Error(
                        ctx.getString(
                            R.string.error_turnable_failed,
                            errorPart
                        )
                    )
                )
            }
            state.startupFailed = true
            return true
        }

        // 2. Connected. Only the first "peer online" counts: "turnable client started" is printed
        // as soon as the local listener is up (before VK auth/captcha/peers), and "relay client
        // session started" before any peer has handshaked.
        val onlineCount = getOnlineCount(lower)
        if (onlineCount != null && onlineCount >= 1 && lower.contains("peer online")) {
            state.peerConnectFailedCount = 0
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
                state.startupEmitted = true
            }
        }

        // 2b. Since 0.6.3 a silent path no longer tears the session down right away: after 5s of
        // unanswered tinymux pings Turnable keeps it and waits for the path to recover (or rebuilds
        // it at once if the network is up but the server stays quiet), and says so when pongs come
        // back - so a stall can show as Connecting without getting stuck there.
        if (lower.contains("tinymux pongs stopped")) {
            if (CoreServiceState.status.value is CoreStatus.Connected) {
                markConnecting()
            }
        } else if (lower.contains("tinymux pongs resumed")) {
            if (CoreServiceState.status.value is CoreStatus.Connecting) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
            }
        }

        // 3. Connecting / Progress / Retries
        // Lines that mean the whole session is (re)starting or is gone: always drop to Connecting.
        val sessionLost = lower.contains("starting turnable client") ||
                lower.contains("starting reconnect") ||
                lower.contains("reconnect attempt failed") ||
                lower.contains("waiting for connectivity") ||
                lower.contains("peer connection failed with turn error") ||
                lower.contains("vk captcha challenge received") ||
                lower.contains("vk captcha solved") ||
                lower.contains("vk signaling websocket dial failed") ||
                TINYMUX_SESSION_LOST.any { lower.contains(it) } ||
                (onlineCount != null && onlineCount == 0 && lower.contains("peer offline"))
        // Per-peer noise (one of N peers failing to dial, direct->turn fallback): progress while
        // still connecting, but must not knock an already-established tunnel back to Connecting.
        val peerNoise = lower.contains("peer dial failed") ||
                lower.contains("quota") ||
                lower.contains("dtls direct connect failed") ||
                lower.contains("srtp direct connect failed") ||
                lower.contains("srtp client handshake started")

        if (sessionLost || (peerNoise && CoreServiceState.status.value !is CoreStatus.Connected)) {
            if (canUpdateConnectingStatus()) {
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
                markConnecting()
                state.startupEmitted = true
            }
        }

        return false
    }

    private fun getOnlineCount(lower: String): Int? {
        val matcher = ONLINE_COUNT_REGEX.matcher(lower)
        return if (matcher.find()) matcher.group(1)?.toIntOrNull() else null
    }

    private const val VK_FLOOD_RESTART_DELAY_MS = 20_000L

    /** Turnable's manual captcha, from its "manual captcha solve required" line. */
    data class ManualCaptcha(val callUrl: String, val userScriptUrl: String)

    // "manual captcha solve required port=40123 userscript=... url=https://vk.com/call/join/...#port=40123"
    internal fun manualCaptchaOf(line: String): ManualCaptcha? {
        val port = MANUAL_CAPTCHA_PORT_REGEX.find(line)?.groupValues?.get(1) ?: return null
        val callUrl = MANUAL_CAPTCHA_URL_REGEX.find(line)?.groupValues?.get(1) ?: return null
        return ManualCaptcha(callUrl, "http://127.0.0.1:$port/captcha_manual.user.js")
    }

    private val MANUAL_CAPTCHA_PORT_REGEX = Regex("\\bport=(\\d+)")
    private val MANUAL_CAPTCHA_URL_REGEX = Regex("\\burl=(https://\\S+)")

    private val ONLINE_COUNT_REGEX = Pattern.compile("""online=(\d+)""")
}
