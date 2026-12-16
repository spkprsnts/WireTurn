package com.wireturn.app.kernel

import android.content.Context
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.LogLevel
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.OlcrtcConfig
import com.wireturn.app.ui.activities.kernel.OlcRtcConfigActivity
import java.io.File

object OlcrtcKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.OLCRTC

    override fun logLabel(cfg: KernelConfig): String =
        "Olcrtc (${(cfg as KernelConfig.Olcrtc).config.provider})"

    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        socksListenerChanged(old, new)

    override val connectingOnStart: Boolean = true
    override val displayNameRes: Int = R.string.kernel_olcrtc
    override val configActivityClass = OlcRtcConfigActivity::class.java
    override val wgNotUsedMessageRes: Int = R.string.wg_not_used_with_olcrtc

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Olcrtc).config
        return context.getString(displayNameRes) + " " + config.providerDisplayName
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.Olcrtc).config
        return listOfNotNull(
            OlcrtcConfig.getTransportDisplayName(config.transport, short = true),
            when {
                config.transport != "videochannel" -> null
                config.videoCodec == "qrcode" -> context.getString(R.string.kernel_tag_qr)
                config.videoCodec == "tile" -> context.getString(R.string.kernel_tag_tile)
                else -> null
            },
            context.getString(R.string.kernel_tag_no_auto_restart)
                .takeIf { !config.restartOnConnectionErrors }
        )
    }

    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int =
        providerIconRes((cfg as KernelConfig.Olcrtc).config.provider)
            ?: if (outlined) R.drawable.mobile_outlined_24px else R.drawable.mobile_24px

    /** The carrier's own icon, or null for one without. */
    fun providerIconRes(provider: String): Int? = when (provider) {
        "wbstream" -> R.drawable.ic_wbstream
        "telemost" -> R.drawable.ic_telemost
        "jitsi" -> R.drawable.ic_jitsi
        "salutejazz" -> R.drawable.ic_salutejazz
        "vkcalls" -> R.drawable.ic_vk
        "mtslink" -> R.drawable.ic_mts_link
        "dion" -> R.drawable.ic_dion
        "ktalk" -> R.drawable.ic_ktalk
        "max" -> R.drawable.ic_max
        else -> null
    }

    // The link carries no token, so an update keeps the one entered here - for the same carrier.
    override fun mergeSubscriptionUpdate(old: KernelConfig, new: KernelConfig): KernelConfig {
        val o = (old as KernelConfig.Olcrtc).config
        val n = (new as KernelConfig.Olcrtc).config
        if (n.token.isNotBlank() || n.provider != o.provider) return new
        return KernelConfig.Olcrtc(n.copy(token = o.token))
    }

    override val defaultProfileName: String = "Olcrtc Server"

    override fun decodeUri(uri: String): KernelConfig? =
        OlcrtcConfig.parse(uri)?.let { KernelConfig.Olcrtc(it) }

    // olcrtc://<Provider>?<Transport>@<RoomID>#<EncryptionKey>$<MIMO> - MIMO doubles as the name.
    override fun displayNameFromUri(uri: String): String? =
        OlcrtcConfig.parse(uri)?.mimo?.takeIf { it.isNotBlank() }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val cmdArgs = mutableListOf<String>()
        cmdArgs.add("${ctx.nativeLibraryDir}/libolcrtc.so")
        val configFile = File(ctx.filesDir, "olcrtc.yaml")
        configFile.writeText(buildOlcrtcYaml(cfg))
        cmdArgs.add(configFile.absolutePath)
        return cmdArgs
    }

    private fun buildOlcrtcYaml(cfg: ClientConfig): String {
        val o = (cfg.kernelConfig as KernelConfig.Olcrtc).config
        return buildString {
            // logger.Debugf/Verbosef + pion DEBUG/TRACE - kept or dropped by the log level setting.
            appendLine("debug: true")
            appendLine("mode: cnc")
            appendLine("auth:")
            appendLine("  provider: ${o.provider}")
            if (o.token.isNotBlank()) appendLine("  token: ${yamlQuoted(o.token)}")
            appendLine("room:")
            appendLine("  id: \"${o.id}\"")
            appendLine("crypto:")
            appendLine("  key: \"${o.key}\"")
            appendLine("net:")
            appendLine("  transport: ${o.transport}")
            // Per-profile dns first, then the global ConnectionSettingsScreen default, then the
            // hardcoded fallback - unlike WebDAV's -dns, olcRTC hard-fails startup ("dns server
            // required") if this ends up empty, so this chain must never bottom out blank.
            appendLine(
                "  dns: \"${
                    o.dns.ifBlank { cfg.dns }.ifBlank { ClientConfig.DEFAULT_DNS }
                }\""
            )
            appendLine("socks:")
            appendLine("  host: \"${cfg.socksAddr.substringBefore(':').ifBlank { "127.0.0.1" }}\"")
            appendLine("  port: ${cfg.socksAddr.substringAfter(':', "9001").ifBlank { "9001" }}")
            if (cfg.isSocksAuthEnabled) {
                appendLine("  user: \"${cfg.socksUser}\"")
                appendLine("  pass: \"${cfg.socksPass}\"")
            }
            when (o.transport) {
                "vp8channel" -> {
                    appendLine("vp8:")
                    appendLine("  fps: ${o.vp8Fps}")
                    appendLine("  batch_size: ${o.vp8Batch}")
                }

                "seichannel" -> {
                    appendLine("sei:")
                    appendLine("  fps: ${o.seiFps}")
                    appendLine("  batch_size: ${o.seiBatch}")
                    appendLine("  fragment_size: ${o.seiFrag}")
                    appendLine("  ack_timeout_ms: ${o.seiAckMs}")
                }

                "videochannel" -> {
                    appendLine("video:")
                    appendLine("  codec: ${o.videoCodec}")
                    appendLine("  width: ${o.videoW}")
                    appendLine("  height: ${o.videoH}")
                    appendLine("  fps: ${o.videoFps}")
                    if (o.videoCodec == "qrcode") {
                        appendLine("  qr_recovery: ${o.videoQrRecovery}")
                        appendLine("  qr_size: ${o.videoQrSize}")
                    } else if (o.videoCodec == "tile") {
                        appendLine("  tile_module: ${o.videoTileModule}")
                        appendLine("  tile_rs: ${o.videoTileRs}")
                    }
                }
            }
        }
    }

    private fun yamlQuoted(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    // olcrtc's own Debugf lines carry no level prefix, so they can't be told apart from Info ones
    // (pion's "[scope] DEBUG:" lines can, see LogLevels). The one worth catching is the periodic
    // failover status: its last_error= quotes past failures ("failed to connect link: ...") long
    // after recovering, which parseLogLine would take for a fresh failure.
    override fun logLevel(line: String): LogLevel? =
        if (line.contains("failover status cycle=")) LogLevel.DEBUG else null

    // One Info line per SOCKS5 connection (internal/client/tunnel.go) - failures are logged
    // separately as "sid=N connect failed". And the control-stream ping every 10s (still parsed,
    // see parseLogLine).
    override fun isNoise(line: String): Boolean =
        SOCKS_TUNNEL_LINE.containsMatchIn(line) || line.contains("control alive ")

    private val SOCKS_TUNNEL_LINE = Regex("""\bsid=\d+ tunnel to """)

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        val olcrtcConfig = (cfg.kernelConfig as? KernelConfig.Olcrtc)?.config ?: OlcrtcConfig()

        if (lower.contains("join room failed: status 404") || lower.contains("guests cannot create rooms")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_room_not_found)))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        if (lower.contains("socks5 server listening on")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
                state.startupEmitted = true
            }
            state.olcrtcSocksReady = true
        }

        // Once the first session is up, olcrtc rebuilds it in place when the control stream dies
        // (internal/client/link.go): the tunnel is down from "client reconnect reason=..." until
        // "session ... reopened". "control unhealthy" (pongs missing) is the earlier warning, and a
        // pong coming back ("control alive", every 10s) recovers from it without a reconnect.
        // Only Connected <-> Connecting here - never over an error, captcha or suppressed state.
        if (state.olcrtcSocksReady) {
            if (lower.contains("client reconnect reason=") || lower.contains("control unhealthy")) {
                if (CoreServiceState.status.value is CoreStatus.Connected) markConnecting()
            } else if (lower.contains(" reopened (device=") || lower.contains("control alive ")) {
                if (CoreServiceState.status.value is CoreStatus.Connecting) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                }
            }
        }

        if (lower.contains("setupcipher failed")) {
            CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_invalid_auth_key)))
            state.startupFailed = true
            return true
        }

        if (olcrtcConfig.provider == "telemost" &&
            telemostPassesNoData(lower, state, android.os.SystemClock.elapsedRealtime())
        ) {
            failRun(ctx.getString(R.string.error_platform_no_data), state, ctx)
            return true
        }

        if (stopOnVkAnonymousBlocked(line, lower, state, ctx, R.string.error_vk_anon_blocked)) return true
        providerFailure(lower, olcrtcConfig)?.let {
            failRun(ctx.getString(it), state, ctx)
            return true
        }

        if (lower.contains("failed to connect link") || lower.contains("failed to create link")) {
            if (ctx.getNetworkQuality() == NetworkQuality.FAST) {
                // Быстрая сеть, но ошибка линка — платформа недоступна
                CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_platform_unavailable)))
                state.startupFailed = true
            } else {
                // Либо медленная, либо лежит совсем — на откуп watchdog
                state.startupEmitted = true
            }
            return true
        }

        if (olcrtcConfig.restartOnConnectionErrors && (lower.contains("remote not ready") || lower.contains(
                "openstream failed"
            ))
        ) {
            if (state.remoteNotReadyCounter.recordAndCheckThreshold()) {
                com.wireturn.app.AppLogsState.addLog(ctx.getString(R.string.log_core_too_many_remote_not_ready))
                state.startupEmitted = true // Trigger watchdog
                return true
            }
        }

        if (lower.contains("client reconnect attempt=2")) {// reason=carrier
            com.wireturn.app.AppLogsState.addLog(ctx.getString(R.string.log_core_reconnect_restart))
            state.startupEmitted = true
            return true
        }

        if (lower.contains("panic") || lower.contains("fatal") || lower.contains("error starting socks5")) {
            CoreServiceState.setStatus(CoreStatus.Error(line))
            state.startupFailed = true
            return true
        }

        return false
    }

    /**
     * A carrier's refusal that a restart won't fix (the fork's auth/<provider> errors, wrapped in
     * "failed to create/connect link: auth provider rejected the request: ...") - or null.
     */
    internal fun providerFailure(lower: String, config: OlcrtcConfig): Int? = when {
        "dion: room gone" in lower || "mtslink: the service has no such room" in lower ||
            "mtslink: the event has no session" in lower || "ktalk: space unknown" in lower ->
            R.string.error_room_not_found

        "invalid room url" in lower || "invalid room link" in lower ||
            "mtslink: room must be" in lower || "vkcalls: room url" in lower ||
            "maxcalls: a join link" in lower -> R.string.error_olcrtc_room_link

        "ktalk: guests refused" in lower || "mtslink: the service did not accept the guest" in lower ->
            R.string.error_olcrtc_guests_refused

        "maxcalls: a calls session key or token" in lower -> R.string.error_olcrtc_token_required

        // The token is the session (auth.anonymLogin), or an OK-API session error on the join:
        // 102 expired, 103 invalid, 401 login.
        "maxcalls: auth.anonymlogin: api error" in lower ||
            MAX_SESSION_ERROR.containsMatchIn(lower) -> R.string.error_olcrtc_token_rejected

        // WB Stream with an account token: a 401 on it means the token, not the room.
        config.token.isNotBlank() && WB_UNAUTHORIZED.containsMatchIn(lower) ->
            R.string.error_olcrtc_token_rejected

        "vkcalls:" in lower && "api error 14 " in lower -> R.string.error_vk_captcha

        else -> null
    }

    /**
     * Telemost's relay throttles the published tracks to nearly nothing (ghostlane-project
     * /olcrtc#58): the tunnel comes up, but its data lane goes dark for 20-40s at a time -
     * "Connected" with no traffic, which no restart fixes. A slow but working carrier (Jitsi VP8 on
     * a phone, 2026-12-16) stays dark under ~8s. So: two long darks, or the control stream lost
     * (missed pongs, then a liveness reconnect) after one or during one - on the phone the second
     * long dark is usually cut short that way.
     */
    internal fun telemostPassesNoData(lower: String, state: BinaryOutputState, nowMs: Long): Boolean {
        when {
            lower.contains("data: nothing acknowledged for") -> {
                // Logged 3s into the dark.
                if (state.olcrtcDarkSince == 0L) state.olcrtcDarkSince = nowMs - DARK_LOGGED_AFTER_MS
            }

            lower.contains("the peer answers again after") -> {
                state.olcrtcDarkSince = 0L
                if (isLongDark(lower) && ++state.olcrtcLongDarks >= LONG_DARKS_TO_FAIL) return true
            }

            lower.contains("control unhealthy") || lower.contains("client reconnect reason=liveness") -> {
                val openDarkMs = if (state.olcrtcDarkSince == 0L) 0L else nowMs - state.olcrtcDarkSince
                return state.olcrtcLongDarks > 0 || openDarkMs >= LONG_DARK_SECONDS * 1000
            }
        }
        return false
    }

    /** "vp8channel: data: the peer answers again after 26.565s dark" - at least LONG_DARK_SECONDS. */
    internal fun isLongDark(lower: String): Boolean {
        if (!lower.contains("the peer answers again after")) return false
        val seconds = DARK_SECONDS.find(lower)?.groupValues?.get(1)?.toDoubleOrNull() ?: return false
        return seconds >= LONG_DARK_SECONDS
    }

    private const val LONG_DARK_SECONDS = 15.0
    private const val LONG_DARKS_TO_FAIL = 2
    private const val DARK_LOGGED_AFTER_MS = 3_000L
    private val DARK_SECONDS = Regex("""answers again after ([\d.]+)s dark""")
    private val MAX_SESSION_ERROR = Regex("""maxcalls: [\w.]+: api error (102|103|401) """)
    private val WB_UNAUTHORIZED = Regex("""(join room|get token) failed: status 401""")
}
