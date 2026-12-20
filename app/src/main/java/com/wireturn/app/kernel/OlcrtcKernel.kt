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
        "vkteams", "vkcalls" -> R.drawable.ic_vk
        "mtslink" -> R.drawable.ic_mts_link
        "dion" -> R.drawable.ic_dion
        "ktalk" -> R.drawable.ic_ktalk
        "max" -> R.drawable.ic_max
        else -> null
    }

    /** Why a carrier may not let anyone in right now (the fork's docs/gate.md), or null. */
    fun providerNoteRes(provider: String): Int? = when (provider) {
        "wbstream" -> R.string.olcrtc_note_wbstream // 401 to every join since 2026-10-10
        "vkcalls" -> R.string.olcrtc_note_vkcalls // error 960 to every guest since 2026-12-02
        "salutejazz" -> R.string.olcrtc_note_salutejazz // no anonymous rooms since 2026-11-29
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
            appendLine("  provider: ${yamlQuoted(o.provider)}")
            // One left over from another carrier stays out: VK Teams refuses to start with a token.
            val takesToken = o.provider in OlcrtcConfig.TOKEN_OPTIONAL || o.provider in OlcrtcConfig.TOKEN_REQUIRED
            if (takesToken && o.token.isNotBlank()) appendLine("  token: ${yamlQuoted(o.token)}")
            appendLine("room:")
            appendLine("  id: ${yamlQuoted(o.id)}")
            appendLine("crypto:")
            appendLine("  key: ${yamlQuoted(o.key)}")
            appendLine("net:")
            appendLine("  transport: ${yamlQuoted(o.transport)}")
            // Per-profile dns first, then the global ConnectionSettingsScreen default, then the
            // hardcoded fallback - unlike WebDAV's -dns, olcRTC hard-fails startup ("dns server
            // required") if this ends up empty, so this chain must never bottom out blank.
            appendLine("  dns: ${yamlQuoted(o.dns.ifBlank { cfg.dns }.ifBlank { ClientConfig.DEFAULT_DNS })}")
            appendLine("socks:")
            appendLine("  host: ${yamlQuoted(cfg.socksAddr.substringBefore(':').ifBlank { "127.0.0.1" })}")
            appendLine("  port: ${cfg.socksAddr.substringAfter(':', "9001").ifBlank { "9001" }}")
            if (cfg.isSocksAuthEnabled) {
                appendLine("  user: ${yamlQuoted(cfg.socksUser)}")
                appendLine("  pass: ${yamlQuoted(cfg.socksPass)}")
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
                    appendLine("  codec: ${yamlQuoted(o.videoCodec)}")
                    appendLine("  width: ${o.videoW}")
                    appendLine("  height: ${o.videoH}")
                    appendLine("  fps: ${o.videoFps}")
                    if (o.videoCodec == "qrcode") {
                        appendLine("  qr_recovery: ${yamlQuoted(o.videoQrRecovery)}")
                        appendLine("  qr_size: ${o.videoQrSize}")
                    } else if (o.videoCodec == "tile") {
                        appendLine("  tile_module: ${o.videoTileModule}")
                        appendLine("  tile_rs: ${o.videoTileRs}")
                    }
                }
            }
        }
    }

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
        "join room failed: status 404" in lower || "guests cannot create rooms" in lower ->
            R.string.error_room_not_found

        "invalid room url" in lower || "invalid room link" in lower -> R.string.error_olcrtc_room_link

        // The rest name one carrier each, so only the running one's are looked for.
        else -> when (config.provider) {
            "dion" -> if ("dion: room gone" in lower) R.string.error_room_not_found else null

            "mtslink" -> when {
                "mtslink: the service has no such room" in lower ||
                    "mtslink: the event has no session" in lower -> R.string.error_room_not_found

                "mtslink: room must be" in lower -> R.string.error_olcrtc_room_link
                "mtslink: the service did not accept the guest" in lower -> R.string.error_olcrtc_guests_refused
                else -> null
            }

            "ktalk" -> when {
                "ktalk: space unknown" in lower -> R.string.error_room_not_found
                "ktalk: guests refused" in lower -> R.string.error_olcrtc_guests_refused
                else -> null
            }

            "max" -> when {
                "maxcalls: a join link" in lower -> R.string.error_olcrtc_room_link
                "maxcalls: a calls session key or token" in lower -> R.string.error_olcrtc_token_required
                // The token is the session (auth.anonymLogin), or an OK-API session error on the
                // join: 102 expired, 103 invalid, 401 login.
                "maxcalls: auth.anonymlogin: api error" in lower ||
                    MAX_SESSION_ERROR.containsMatchIn(lower) -> R.string.error_olcrtc_token_rejected

                else -> null
            }

            "vkcalls" -> when {
                "vkcalls: room url" in lower -> R.string.error_olcrtc_room_link
                "vkcalls:" in lower && "api error 14 " in lower -> R.string.error_vk_captcha
                "vkcalls:" in lower && "api error 960 " in lower -> R.string.error_vk_anon_blocked
                else -> null
            }

            "vkteams" -> when {
                "vkteams: room link is not" in lower -> R.string.error_olcrtc_room_link
                "vkteams: the link is unknown" in lower ||
                    "vkteams: call link outside" in lower -> R.string.error_room_not_found

                "vkteams: guests refused" in lower -> R.string.error_olcrtc_guests_refused
                else -> null
            }

            // With an account token a 401 means the token, not the room.
            "wbstream" -> if (config.token.isNotBlank() && WB_UNAUTHORIZED.containsMatchIn(lower)) {
                R.string.error_olcrtc_token_rejected
            } else null

            else -> null
        }
    }

    /**
     * Telemost's relay throttles the published tracks to nearly nothing (ghostlane-project
     * /olcrtc#58): the tunnel comes up, but its data lane goes dark for 20-40s at a time -
     * "Connected" with no traffic, which no restart fixes. A slow but working carrier (Jitsi VP8 on
     * a phone, 2026-12-16) stays dark under ~8s. So: two long darks, or the control stream lost
     * (missed pongs, then a liveness reconnect) after one or during one - on the phone the second
     * long dark is usually cut short that way. "After one" means within LONG_DARK_WINDOW_MS: a
     * single stall long ago says nothing about a blip on a network switch now.
     */
    internal fun telemostPassesNoData(lower: String, state: BinaryOutputState, nowMs: Long): Boolean {
        val recentLongDark = state.olcrtcLongDarkAt?.let { nowMs - it <= LONG_DARK_WINDOW_MS } == true
        fun controlLostInTheDark(): Boolean =
            recentLongDark || nowMs - (state.olcrtcDarkSince ?: nowMs) >= LONG_DARK_SECONDS * 1000

        when {
            // Logged 3s into the dark.
            "data: nothing acknowledged for" in lower ->
                if (state.olcrtcDarkSince == null) state.olcrtcDarkSince = nowMs - DARK_LOGGED_AFTER_MS

            "the peer answers again after" in lower -> {
                state.olcrtcDarkSince = null
                if (isLongDark(lower)) {
                    if (recentLongDark) return true
                    state.olcrtcLongDarkAt = nowMs
                }
            }

            "control unhealthy" in lower -> return controlLostInTheDark()

            // A rebuilt session brings a lane of its own: a dark still open doesn't carry over.
            "client reconnect reason=" in lower -> {
                if ("reason=liveness" in lower && controlLostInTheDark()) return true
                state.olcrtcDarkSince = null
            }

            " reopened (device=" in lower -> state.olcrtcDarkSince = null
        }
        return false
    }

    /** "vp8channel: data: the peer answers again after 26.565s dark" - at least LONG_DARK_SECONDS. */
    internal fun isLongDark(lower: String): Boolean = (darkSeconds(lower) ?: 0.0) >= LONG_DARK_SECONDS

    /** The dark's length: a Go duration ("512ms", "26.565s", "1m12.4s", "1h0m3s"), in seconds. */
    private fun darkSeconds(lower: String): Double? {
        val duration = DARK_FOR.find(lower)?.groupValues?.get(1) ?: return null
        val parts = GO_DURATION_PART.findAll(duration).toList()
        if (parts.isEmpty()) return null
        return parts.sumOf { part ->
            val value = part.groupValues[1].toDouble()
            when (part.groupValues[2]) {
                "h" -> value * 3600
                "m" -> value * 60
                "s" -> value
                "ms" -> value / 1_000
                else -> 0.0 // µs, ns
            }
        }
    }

    private const val LONG_DARK_SECONDS = 15.0
    private const val LONG_DARK_WINDOW_MS = 3 * 60_000L
    private const val DARK_LOGGED_AFTER_MS = 3_000L
    private val DARK_FOR = Regex("""answers again after (\S+) dark""")
    private val GO_DURATION_PART = Regex("""(\d+(?:\.\d+)?)(h|ms|µs|us|ns|m|s)""")
    private val MAX_SESSION_ERROR = Regex("""maxcalls: [\w.]+: api error (102|103|401) """)
    private val WB_UNAUTHORIZED = Regex("""(join room|get token) failed: status 401""")
}
