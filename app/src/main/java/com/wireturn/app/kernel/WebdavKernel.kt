package com.wireturn.app.kernel

import android.content.Context
import androidx.core.net.toUri
import com.wireturn.app.AppLogsState
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.WebdavConfig
import com.wireturn.app.ui.activities.kernel.WebdavConfigActivity
import java.io.File

object WebdavKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.WEBDAV

    override fun logLabel(cfg: KernelConfig): String =
        "WebDAV (${(cfg as KernelConfig.Webdav).config.webdav.take(20)})"

    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        socksListenerChanged(old, new)

    override val displayNameRes: Int = R.string.kernel_webdav
    override val configActivityClass = WebdavConfigActivity::class.java

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Webdav).config
        val login = config.login.takeIf { it.isNotBlank() }?.substringBefore('@')
        return context.getString(displayNameRes) + " " + WebdavConfig.formatHost(config.webdav) +
                (login?.let { " ($it)" } ?: "") +
                if (config.backends.isNotEmpty()) " +${config.backends.size}" else ""
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.Webdav).config
        return listOfNotNull(
            context.getString(R.string.kernel_tag_encrypted).takeIf { config.encrypt }
        )
    }

    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int = R.drawable.ic_dav

    override val defaultProfileName: String = "WebDAV Server"

    override fun decodeUri(uri: String): KernelConfig? =
        WebdavConfig.parse(uri)?.let { KernelConfig.Webdav(it) }

    override fun displayNameFromUri(uri: String): String? = try {
        uri.toUri().fragment
    } catch (_: Exception) {
        null
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val cmdArgs = mutableListOf<String>()
        cmdArgs.add("${ctx.nativeLibraryDir}/libwebdav.so")
        val configFile = File(ctx.filesDir, "webdav.yaml")
        configFile.writeText(buildWebdavYaml(cfg))
        cmdArgs.addAll(listOf("-config", configFile.absolutePath))
        return cmdArgs
    }

    private fun buildWebdavYaml(cfg: ClientConfig): String {
        val o = (cfg.kernelConfig as KernelConfig.Webdav).config
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        return buildString {
            appendLine("mode: client")
            appendLine("socks-listen: \"${esc(cfg.socksAddr.ifBlank { ClientConfig.DEFAULT_SOCKS_ADDR })}\"")
            if (cfg.isSocksAuthEnabled) {
                appendLine("socks-user: \"${esc(cfg.socksUser)}\"")
                appendLine("socks-pass: \"${esc(cfg.socksPass)}\"")
            }
            if (o.encrypt) appendLine("enc: true")
            appendLine("tls-fingerprint: \"${if (o.tlsChrome) "chrome" else "go"}\"")
            if (o.userAgent.isNotBlank()) appendLine("user-agent: \"${esc(o.userAgent)}\"")
            appendLine("timeout: \"${esc(o.timeout)}\"")
            // Purely per-profile - unlike olcRTC's dns, this never falls back to the global
            // ConnectionSettingsScreen default (WebDAV's own binary tolerates a blank -dns fine).
            if (o.dns.isNotBlank()) appendLine("dns: \"${esc(o.dns)}\"")

            appendLine("backends:")
            appendLine("  - url: \"${esc(o.webdav)}\"")
            appendLine("    login: \"${esc(o.login)}\"")
            appendLine("    password: \"${esc(o.password)}\"")
            for ((_, url, login, password) in o.backends) {
                // BackendConfig (external/webdav-tunnel config.go) only has url/login/password -
                // the label is purely a local display name, not sent to the tunnel binary.
                appendLine("  - url: \"${esc(url)}\"")
                appendLine("    login: \"${esc(login)}\"")
                appendLine("    password: \"${esc(password)}\"")
            }

            appendLine("tuning:")
            appendLine("  poll-min: \"${esc(o.pollMin)}\"")
            appendLine("  poll-max: \"${esc(o.pollMax)}\"")
            appendLine("  poll-idle: \"${esc(o.pollIdle)}\"")
            appendLine("  coalesce: \"${esc(o.coalesce)}\"")
            appendLine("  chunk-size: ${o.chunkSize.toIntOrNull() ?: 131071}")
            appendLine("  puts: ${o.puts.toIntOrNull() ?: WebdavConfig.DEFAULT_PUTS}")
            appendLine("  read-min: ${o.readMin.toIntOrNull() ?: 3}")
            appendLine("  read-max: ${o.readMax.toIntOrNull() ?: WebdavConfig.DEFAULT_READ_MAX}")
        }
    }

    // The backends a session can go to: the primary and the valid extra ones.
    private fun webdavBackendCount(cfg: ClientConfig): Int =
        1 + (cfg.kernelConfig as KernelConfig.Webdav).config.backends.count { it.isValid() }

    // Per-connection lifecycle (tunnel/mux.go) - UDP associations included since 0.3.0, one
    // opened/closed pair each - and the 10-second per-pipe latency report (tunnel/pipe.go). A
    // failed dial is logged separately and stays visible.
    override fun isNoise(line: String): Boolean =
        WEBDAV_CONN_LINE.containsMatchIn(line) || line.contains(" latency: avg=")

    private val WEBDAV_CONN_LINE =
        Regex("""\[s\d+] (?:SOCKS5 connect |closed$|connecting to |UDP relay (?:opened|closed))""")

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // pingBackends() logs one "connection failed" per dead backend before the final "all N
        // unreachable" fatal - swallow those (false, not true: true would break the read loop
        // here and we'd never see that final line).
        if (lower.contains("webdav backend") && lower.contains("connection failed")) {
            return false
        }

        // pingBackends() logs "OK (<ms>)" per reachable backend - earliest real progress signal.
        if (lower.contains("webdav backend") && lower.contains("ok (")) {
            if (canUpdateConnectingStatus()) {
                markConnecting()
            }
        }

        // Marks the process as genuinely started so a later crash goes through the normal
        // watchdog retry instead of the "no output" hard-stop path.
        if (lower.contains("socks5 proxy listening on")) {
            state.startupEmitted = true
        }

        // All configured backends unreachable - treat as transient (rate limit, brief outage)
        // and let the normal watchdog retry rather than hard-failing.
        if (lower.contains("webdav backend(s) unreachable")) {
            AppLogsState.addLog(ctx.getString(R.string.log_core_webdav_backends_unreachable))
            ctx.setLastFailureReason(ctx.getString(R.string.error_webdav_backend_unreachable))
            state.startupEmitted = true
            return true
        }

        // 0.4.0+: the binary closes a session the server hasn't picked up, cools its backend down
        // and goes on with the next - only once each backend had its turn is the server taken as
        // down. Any session the server picks up starts the count over.
        if (lower.contains("server has not picked up the session")) {
            state.webdavUnpickedSessions++
            if (state.webdavUnpickedSessions < webdavBackendCount(cfg)) return false
        }

        // A key mismatch (0.4.0+ aborts the pipe on it): -enc, or the WebDAV login and password it
        // derives the key from, differ from the server's - no retry gets past that.
        if (lower.contains("cannot decrypt") || lower.contains("unknown chunk header")) {
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                val reason = ctx.getString(R.string.error_webdav_enc_mismatch)
                CoreServiceState.setStatus(CoreStatus.Error(reason))
                ctx.setLastFailureReason(reason)
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
            }
            state.startupFailed = true
            return true
        }

        if (lower.contains("server connection lost") || lower.contains("server has not picked up the session")) {
            if (ctx.getNetworkQuality() == NetworkQuality.FAST) {
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Error(ctx.getString(R.string.error_webdav_server_unavailable)))
                    ctx.updateNotification(ctx.getString(R.string.error_connecting))
                }
                state.startupFailed = true
            } else {
                state.startupEmitted = true
            }
            return true
        }

        if (lower.contains("server connected")) {
            state.webdavUnpickedSessions = 0
            if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
                state.startupEmitted = true
            }
        }

        if (lower.contains("panic") || lower.contains("fatal") || lower.contains("error starting socks5")) {
            CoreServiceState.setStatus(CoreStatus.Error(line))
            state.startupFailed = true
            return true
        }

        if (lower.contains("connection refused")) {
            if (state.webdavConnRefusedCounter.recordAndCheckThreshold()) {
                AppLogsState.addLog(ctx.getString(R.string.log_core_webdav_too_many_refused))
                state.startupEmitted = true // Trigger watchdog
                return true
            }
        }

        return false
    }
}
