package com.wireturn.app.kernel

import android.content.Context
import com.google.gson.JsonParser
import com.wireturn.app.AppLogsState
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.ui.activities.kernel.TurnableConfigActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Turnable 0.10+ (external/turnable): a config of servers and the platforms that reach them (VK
 * with the user's own account, VK Teams as an anonymous guest), one route run per profile. See
 * docs/REFERENCE.md and docs/client/CONFIG.md there.
 */
object TurnableKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.TURNABLE

    override fun logLabel(cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Turnable).config
        return "Turnable (${config.selectedRoute?.displayName.orEmpty()})"
    }

    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        listenAddrChanged(old, new)

    override val displayNameRes: Int = R.string.kernel_turnable
    override val configActivityClass = TurnableConfigActivity::class.java

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.Turnable).config
        val socket = config.selectedRoute?.socket?.uppercase()?.ifBlank { null }
        return context.getString(displayNameRes) + socket?.let { " $it" }.orEmpty()
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.Turnable).config
        val cloaks = config.candidates.map { it.server.cloakName }.distinct()
            .filter { it != "none" }.map { it.uppercase() }
        return config.platformNames + cloaks
    }

    // VK and VK Teams alike: it's VK either way.
    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int = R.drawable.ic_vk

    // The route's socket decides what runs over it: tcp -> VLESS/Trojan, udp -> WireGuard/Hysteria2.
    override fun requiredTransport(cfg: KernelConfig): String? =
        (cfg as KernelConfig.Turnable).config.selectedRoute?.socket?.lowercase()
            ?.takeIf { it == "tcp" || it == "udp" }

    override val defaultProfileName: String = "Turnable Server"

    override fun decodeUri(uri: String): KernelConfig? =
        TurnableConfig.parse(uri)?.let { KernelConfig.Turnable(it) }

    override fun displayNameFromUri(uri: String): String? =
        TurnableConfig.parse(uri)?.name?.ifBlank { null }

    // A subscription's new link keeps the route and platform picked on this device, where they still exist.
    override fun mergeSubscriptionUpdate(old: KernelConfig, new: KernelConfig): KernelConfig =
        KernelConfig.Turnable(
            (new as KernelConfig.Turnable).config.withLocalSettingsOf((old as KernelConfig.Turnable).config)
        )

    /**
     * VK is reached through the user's own account: the WebViews' VK session (VkLoginActivity),
     * handed to Turnable as its "p" cookie. Without one, or with one VK turns down, the run goes on
     * through the config's other platforms (VK Teams) - only a profile with nothing but VK stops.
     */
    override suspend fun prepare(ctx: KernelCommandContext, cfg: ClientConfig): ClientConfig {
        val config = (cfg.kernelConfig as KernelConfig.Turnable).config
        if (!config.mayUseVkAccount) return cfg
        val cookie = loginCookie(ctx.vkCookies)
        val account = if (cookie == null) VkAccount.Missing else withContext(Dispatchers.IO) {
            ensureVkAccount(ctx, cfg, cookie)
        }
        if (account == VkAccount.Ready) return cfg
        if (config.needsVkAccount) {
            throw when (account) {
                VkAccount.Missing -> KernelPrepareException(R.string.error_vk_signin_needed, retryable = false)
                VkAccount.Rejected -> KernelPrepareException(R.string.error_turnable_vk_rejected, retryable = false)
                else -> KernelPrepareException(R.string.error_turnable_vk_login_failed, retryable = true)
            }
        }
        AppLogsState.addLog("Turnable: no VK account, going on without VK")
        return cfg.copy(kernelConfig = KernelConfig.Turnable(config.withoutVk()))
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val config = (cfg.kernelConfig as KernelConfig.Turnable).config
        // A file rather than an argument, so the config (the server's key, the user's UUID) stays
        // out of the command line the app logs. JSON: only the route the app listens for.
        val configFile = File(ctx.filesDir, "turnable.json")
        configFile.writeText(config.toJson(onlyRoute = config.selectedRoute?.id))
        return buildList {
            add("${ctx.nativeLibraryDir}/libturnable.so")
            add("client")
            add("-l")
            add(cfg.listenAddr.ifBlank { ClientConfig.DEFAULT_LISTEN_ADDR })
            // No prompts: nobody answers the process's stdin.
            add("--no-interactive")
            // DEBUG output - kept or dropped by the log level setting.
            add("--verbose")
            // Where its VK account (vk.json), VK Teams guest and DNS cache live.
            add("-f")
            add("data_path=${dataDir(ctx).absolutePath}")
            config.chosen?.let {
                add("--server")
                add(it.server.id)
                add("--platform")
                add(it.platform.id)
            }
            add(configFile.absolutePath)
        }
    }

    // Per-peer retries and transport chatter: hundreds of lines on a bad network.
    override fun isNoise(line: String): Boolean =
        line.contains("failed to add peer") || line.contains("path send failed")

    // Turnable backs off up to 5 minutes between failed attempts (ReconnectBackoffMax), and the
    // server keeps a session through a minute without peers - let that play out before the
    // watchdog restarts the process.
    override val connectingTimeoutMs: Long = 360_000L

    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        // 1. What no restart fixes: the config itself, or the server turning the user down.
        if (lower.contains("failed to parse config") ||
            lower.contains("failed to validate connection url") ||
            lower.contains("failed to start vpn client") ||
            lower.contains("second shutdown signal received")
        ) {
            fail(ctx, state, line.substringAfter("] ").trim().ifBlank { line })
            return true
        }
        if (lower.contains("server rejected authorization")) {
            fail(ctx, state, ctx.getString(R.string.error_turnable_auth_rejected))
            return true
        }
        // The VK account is gone bad (signed out elsewhere, cookie expired): with VK the only way
        // in, every retry fails the same - prepare() logs it in again from the WebViews' session.
        if ((lower.contains("vk: no accounts logged in") || lower.contains("accounts are marked bad")) &&
            (cfg.kernelConfig as KernelConfig.Turnable).config.needsVkAccount
        ) {
            fail(ctx, state, ctx.getString(R.string.error_turnable_vk_rejected))
            return true
        }

        // 2. Connected: the session's first peer, or a session that lost all its peers resumed.
        if (lower.contains("first peer connected") || lower.contains("session resumed")) {
            setConnected(ctx)
            state.startupEmitted = true
            return false
        }
        // "active peers changed from=N to=M wanted=K" - at 0 the session is about to be rebuilt.
        PEERS_CHANGED.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.let { peers ->
            if (peers > 0) {
                if (CoreServiceState.status.value is CoreStatus.Connecting) setConnected(ctx)
            } else if (CoreServiceState.status.value is CoreStatus.Connected) {
                markConnecting()
            }
            return false
        }

        // 3. The client gave up on its own (every platform out of retries): the watchdog starts over.
        if (lower.contains("turnable client stopped")) {
            state.startupEmitted = true
            return true
        }

        // 4. Connecting: the session is being (re)built.
        val connecting = lower.contains("turnable client started") ||
                lower.contains("starting reconnect") ||
                lower.contains("reconnect attempt failed") ||
                lower.contains("waiting for connectivity") ||
                lower.contains("server no longer holds the session") ||
                lower.contains("platform ran out of retries")
        if (connecting && canUpdateConnectingStatus() &&
            (CoreServiceState.status.value !is CoreStatus.Connected || !lower.contains("turnable client started"))
        ) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            markConnecting()
            state.startupEmitted = true
        }
        return false
    }

    private fun setConnected(ctx: KernelLogContext) {
        if (CoreServiceState.status.value is CoreStatus.Suppressed) return
        CoreServiceState.setStatus(CoreStatus.Connected)
        ctx.updateNotification(ctx.getString(R.string.core_active))
    }

    private fun fail(ctx: KernelLogContext, state: BinaryOutputState, reason: String) {
        if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
            CoreServiceState.setStatus(CoreStatus.Error(reason))
            ctx.setLastFailureReason(reason)
            ctx.updateNotification(ctx.getString(R.string.error_connecting))
        }
        state.startupFailed = true
    }

    private enum class VkAccount { Ready, Missing, Rejected, Failed }

    private fun dataDir(ctx: KernelCommandContext): File =
        File(ctx.filesDir, "turnable").apply { mkdirs() }

    /** The "p" cookie of [cookies] (the Cookie header login.vk.ru gets), or null if it has none. */
    internal fun loginCookie(cookies: String): String? = cookies.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("p=") }
        ?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Turnable's vk.json holding the account of [cookie] alone: as it is when it already does
     * (Turnable keeps its session renewed there), else emptied and the cookie logged in anew
     * through `platform vk login`, which looks up the account the way the binary needs it.
     */
    private fun ensureVkAccount(ctx: KernelCommandContext, cfg: ClientConfig, cookie: String): VkAccount {
        val dir = dataDir(ctx)
        val store = File(dir, "vk.json")
        val accounts = runCatching {
            JsonParser.parseString(store.readText()).asJsonObject.getAsJsonArray("accounts")
        }.getOrNull()
        val stored = accounts?.singleOrNull()?.asJsonObject
        if (stored != null && stored.get("cookie")?.asString == cookie &&
            stored.get("bad")?.asString.isNullOrEmpty()
        ) return VkAccount.Ready

        store.writeText("""{"accounts":[]}""")
        val builder = ProcessBuilder(
            "${ctx.nativeLibraryDir}/libturnable.so", "platform", "vk", "login",
            "-f", "data_path=${dir.absolutePath},non_interactive"
        ).directory(ctx.filesDir).redirectErrorStream(true)
        builder.environment()["LD_LIBRARY_PATH"] = ctx.nativeLibraryDir
        if (cfg.goDnsGo) builder.environment()["GODEBUG"] = "netdns=go"
        return try {
            val proc = builder.start()
            proc.outputStream.bufferedWriter().use { it.write(cookie + "\n") }
            val output = StringBuilder()
            val reader = Thread {
                try {
                    proc.inputStream.bufferedReader().forEachLine { output.appendLine(it) }
                } catch (_: java.io.IOException) {
                }
            }.apply { start() }
            val done = proc.waitFor(LOGIN_TIMEOUT_S, TimeUnit.SECONDS)
            if (!done) proc.destroyForcibly()
            reader.join(1_000)
            val text = output.toString().replace(ANSI, "")
            when {
                done && proc.exitValue() == 0 -> {
                    AppLogsState.addLog("Turnable: VK account added")
                    VkAccount.Ready
                }

                text.contains("cookie rejected", ignoreCase = true) -> {
                    AppLogsState.addLog("Turnable: VK didn't accept the sign-in")
                    VkAccount.Rejected
                }

                else -> {
                    // Its last line: the error, without the account's name or cookie.
                    val reason = text.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
                    AppLogsState.addLog("Turnable: couldn't add the VK account: ${reason.ifBlank { "timeout" }}")
                    VkAccount.Failed
                }
            }
        } catch (e: Exception) {
            AppLogsState.addLog("Turnable: couldn't add the VK account: ${e.message}")
            VkAccount.Failed
        }
    }

    private const val LOGIN_TIMEOUT_S = 45L
    private val ANSI = Regex("""\u001B\[[0-9;]*m""")
    private val PEERS_CHANGED = Regex("""active peers changed\b.*\bto=(\d+)""")
}
