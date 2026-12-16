package com.wireturn.app.kernel

import android.app.Activity
import android.content.Context
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.LogLevel
import com.wireturn.app.LogLevels
import com.wireturn.app.R
import com.wireturn.app.VkCallJoinResult
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import java.io.File

enum class NetworkQuality { FAST, SLOW, OFFLINE }

/** What a kernel's [Kernel.buildCommand] needs from the running [com.wireturn.app.CoreService]. */
interface KernelCommandContext {
    val filesDir: File
    val nativeLibraryDir: String

    // Abstract Unix socket name this run is to take the VPN's TUN from (see
    // Kernel.supportsNativeTun), or null for the usual SOCKS5/listen mode.
    val nativeTunSocket: String? get() = null

    // A fresh abstract Unix socket name for this run, for a kernel and its sidecar to meet on
    // (see Kernel.buildSidecarCommand) - the same in both commands of one run.
    val runSocket: String get() = ""

    // DNS servers of the physical network traffic goes out through (mobile operator or Wi-Fi
    // router), IPv4 first; empty if unknown. The app is excluded from its own VPN, so a kernel
    // reaches even an operator-internal resolver directly.
    val networkDnsServers: List<String> get() = emptyList()

    // This device's ANDROID_ID (per app signing key), or blank.
    val androidId: String get() = ""

    // The VK web session the app's WebViews hold (VkLoginActivity): the Cookie header they'd send
    // to login.vk.ru, blank when signed out - and their User-Agent, the one it was signed in with.
    val vkCookies: String get() = ""
    val webUserAgent: String get() = ""

    // The app's own User-Agent ("WireTurn/<version>"), for what a kernel fetches itself.
    val appUserAgent: String get() = "WireTurn"

    // A file the app bundles in its assets (OpenFlux's JS transports), or null if it has none.
    fun openAsset(path: String): java.io.InputStream? = null

    // One of the app's binaries set up as the kernel's own run is: native libraries, DNS and CA
    // settings, the kernel's environment().
    fun processBuilder(args: List<String>, cfg: ClientConfig): ProcessBuilder =
        ProcessBuilder(args).directory(filesDir).redirectErrorStream(true)
            .apply { environment()["LD_LIBRARY_PATH"] = nativeLibraryDir }
}

/**
 * [Kernel.prepare] couldn't get what the run needs - [messageRes] is the status shown. Not
 * [retryable]: no restart would change it (a subscription the service no longer accepts).
 */
class KernelPrepareException(val messageRes: Int, val retryable: Boolean) : Exception()

/**
 * Whether a run hands the VPN's TUN to the kernel itself: VPN mode on, no Xray on top (Xray needs
 * the kernel's SOCKS5/listen address), and a kernel and profile that can take a TUN - see
 * [Kernel.supportsNativeTun]. Otherwise hev relays the VPN into the kernel's (or Xray's) SOCKS5,
 * as always.
 */
fun usesNativeTun(cfg: ClientConfig, vpnEnabled: Boolean, xrayEnabled: Boolean): Boolean =
    vpnEnabled && !xrayEnabled && KernelRegistry.get(cfg.kernelVariant)
        .supportsNativeTun(cfg.kernelConfig)

/** What a kernel's [Kernel.parseLogLine] needs from the running [com.wireturn.app.CoreService]. */
interface KernelLogContext {
    fun getString(resId: Int, vararg args: Any): String
    fun updateNotification(text: String)
    fun isNetworkAvailable(): Boolean
    suspend fun getNetworkQuality(): NetworkQuality
    suspend fun isNetworkMissingAndHandled(): Boolean
    fun launchCaptchaActivityIfForeground(url: String)

    // Only qWDTT's captcha flow needs this (see QwdttKernel) - a no-op default keeps every other
    // kernel from having to implement it.
    fun setPendingCaptchaSessionId(id: Long) {}

    // Shown instead of the generic core_failed message if the watchdog exhausts MAX_RESTARTS -
    // only WebdavKernel sets this today, a no-op default keeps every other kernel from having to.
    fun setLastFailureReason(reason: String) {}

    // Lower bound for the watchdog's next restart delay (this run only) - for failures that a
    // quick restart makes worse, e.g. an upstream rate limit. A no-op default for other kernels.
    fun setMinRestartDelay(delayMs: Long) {}

    // Kernel TUN mode (Kernel.supportsNativeTun): the address/DNS/MTU the kernel was assigned,
    // for the VPN to be built with before it's handed the TUN. A no-op default for other kernels.
    fun onNativeTunConfig(address: String, dns: List<String>, mtu: Int) {}

    // Kernel TUN mode: cumulative bytes through that TUN (rx = down, tx = up) since the process
    // started, in place of hev's counters. Ignored outside that mode.
    fun onNativeTunTraffic(rxBytes: Long, txBytes: Long) {}

    // One line to this run's sidecar's stdin (Kernel.buildSidecarCommand), if it has one running.
    fun writeToSidecar(line: String) {}

    // One line to this run's kernel's stdin. Off the main thread only (see CoreService.writeKernelStdin).
    fun writeToKernel(line: String) {}

    // [block] off the output loop, for what waits on the network; the default runs it in place.
    fun launch(block: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { block() }
    }

    // The app's own User-Agent ("WireTurn/<version>"), as in KernelCommandContext.
    val appUserAgent: String get() = "WireTurn"

    // Whether the app's WebViews hold a VK session (KernelCommandContext.vkCookies not blank).
    val vkSignedIn: Boolean get() = false

    // Joins a VK call as the account the app is signed in to - or [token]'s, when given - and gives
    // [onResult] VK's TURN server for it, off the main thread: qWDTT's account mode
    // (com.wireturn.app.VkCallJoin). Never answered if the run ends first. The default for runs
    // that can't join any.
    fun joinVkCall(link: String, token: String?, onResult: (VkCallJoinResult) -> Unit) {
        onResult(VkCallJoinResult.Failed("not supported"))
    }
}

/** Per-run mutable state threaded through repeated [Kernel.parseLogLine] calls for one binary run. */
class BinaryOutputState {
    var startupEmitted = false
    var startupFailed = false
    var captchaActive = false
    var captchaSessionCounter = 0L
    var peerConnectFailedCount = 0
    var connectingSince = 0L

    // When Yandex.Docs' WebSocket last came up - see OpenFluxKernel point 4.
    var yandexConnectedAt = 0L

    // This run's OpenFlux core asked for a Yandex check - see OpenFluxKernel point 0f.
    var yandexCheckRequested = false

    // When the burst of failed Volga batch sends counted last began - see OpenFluxKernel point 4b.
    var volgaBatchBurstAt: Long? = null

    // When the Yandex Boards WebSocket handshake last completed - see OpenFluxKernel point 7.
    var boardsConnectedAt = 0L

    // Avito rooms whose WebSocket is up, by the short room id the transport logs - see OpenFluxKernel point 9.
    val avitoReadyRooms = mutableSetOf<String>()

    // FreeTurn UDP mode: DTLS sessions to the server currently up - see FreeTurnKernel point 2.
    var freeTurnDtlsOpen = 0

    // FreeTurn TCP mode: the pool's last reported "(active: N)".
    var freeTurnTcpActive = 0

    // qWDTT/CSQTT: workers up, from the periodic stats line (CSQTT: its STATS/READY/ACTIVE_ZERO events).
    var activeWorkers = 0

    // olcrtc: the local SOCKS5 listener is up, i.e. the first session came up - see OlcrtcKernel.
    var olcrtcSocksReady = false
    // olcrtc's data lane gone dark: when the last long dark ended, and since when it is dark now
    // (elapsed ms, null when it answers) - see OlcrtcKernel.telemostPassesNoData.
    var olcrtcLongDarkAt: Long? = null
    var olcrtcDarkSince: Long? = null

    // qWDTT "-mode rawtun": its "RAW Конфиг" box, gathered line by line - see QwdttKernel.
    var rawConfigOpen = false
    var rawConfigIp: String? = null
    var rawConfigDns: String? = null
    var rawConfigMtu: Int? = null

    // qWDTT account mode: VK's call pages asked to sign in, found off the log thread by a call
    // join (KernelLogContext.joinVkCall) - the run is ended on the next line, see QwdttKernel.
    @Volatile
    var vkSignInNeeded = false

    // WebDAV: sessions the server didn't pick up since one it did - see WebdavKernel.
    var webdavUnpickedSessions = 0

    // qWDTT "by token": VK refused the token on a call join - as vkSignInNeeded.
    @Volatile
    var vkTokenRejected = false

    // qWDTT on a credentials service: it refused the subscription on a renewal, found off the
    // log thread (KernelLogContext.launch) - the run is ended on the next line, see QwdttKernel.
    @Volatile
    var credsServiceDenied = false

    // qWDTT on a credentials service: a renewal it couldn't give - the run is restarted on the next
    // line, its start (QwdttKernel.prepare) then going on as the profile without the service.
    @Volatile
    var credsServiceRestart = false

    // "Give up after N repeats" counters for failure patterns that keep recurring without ever
    // surfacing a terminal error on their own (e.g. a transport that reconnects forever with its
    // own backoff and never logs giving up). Each window must stay comfortably above that
    // transport's own worst-case gap between failures (backoff cap + any hung-attempt timeout on
    // top), or the counter keeps resetting to 1 before ever reaching threshold and never fires.
    val remoteNotReadyCounter = LogOccurrenceCounter(windowMs = 10_000, threshold = 7)
    val webdavConnRefusedCounter = LogOccurrenceCounter(windowMs = 5_000, threshold = 10)
    val vkCaptchaSolveFailCounter = LogOccurrenceCounter(windowMs = Long.MAX_VALUE, threshold = 5)

    // FreeTurn 4.x: Client ID never acknowledged. Certain with a pre-4.0 server, but the same error
    // after 7s of total packet loss right after a DTLS handshake - so one isn't proof. An old server
    // repeats it at once across VK's streams, or on the next 10-30s DTLS retry with direct's one.
    val freeTurnNoIdAckCounter = LogOccurrenceCounter(windowMs = 120_000, threshold = 2)

    // Yandex.Docs (transport/yandex/yandex.go): backoff to 30s +50% jitter, plus a 15s fetch
    // timeout on top -> worst case ~60s between failures.
    val openFluxYandexFailureCounter = LogOccurrenceCounter(windowMs = 90_000, threshold = 8)
    val openFluxMaxFailureCounter = LogOccurrenceCounter(windowMs = 5_000, threshold = 8)

    // Volga/vyandex (transport/yandex/vyandex.go): backoff to 30s, plus a 30s auth timeout on top
    // -> worst case ~60s between failures.
    val openFluxVolgaFailureCounter = LogOccurrenceCounter(windowMs = 90_000, threshold = 6)

    // Mail.ru Docs (transport/mailru/mailru.go): backoff to 15s +50% jitter, plus a 15s
    // fetch/dial timeout on top -> worst case ~37.5s between failures.
    val openFluxMailruFailureCounter = LogOccurrenceCounter(windowMs = 60_000, threshold = 8)

    // Yandex Boards (transport/yandex/boards.go): backoff to 8s +50% jitter, plus a 15s dial and
    // up to ~30s of socket.io handshake waits on top -> worst case ~55s between failures.
    val openFluxBoardsFailureCounter = LogOccurrenceCounter(windowMs = 90_000, threshold = 8)
}

/**
 * Counts repeated occurrences of a log pattern, resetting back to 1 once more than [windowMs]
 * has passed since the last occurrence. [windowMs] = [Long.MAX_VALUE] effectively disables the
 * reset (every occurrence counts, however far apart). Returns true from [recordAndCheckThreshold]
 * once [threshold] occurrences have piled up inside the window - the caller decides what to do
 * then (the counter itself keeps counting past threshold, same as the original ad hoc versions).
 */
class LogOccurrenceCounter(private val windowMs: Long, private val threshold: Int) {
    private var count = 0
    private var lastTime = 0L

    fun recordAndCheckThreshold(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        count = if (now - lastTime > windowMs) 1 else count + 1
        lastTime = now
        return count >= threshold
    }

    fun reset() {
        count = 0
        lastTime = 0L
    }
}

// Suppressed/CaptchaRequired are their own dedicated states with their own UI - a progress
// marker mid-connect shouldn't override either of them. No CoreService instance state involved,
// so plain top-level functions shared by every kernel's parseLogLine.
fun canUpdateConnectingStatus(): Boolean {
    val status = CoreServiceState.status.value
    return status !is CoreStatus.Suppressed && status !is CoreStatus.CaptchaRequired
}

/**
 * Shows a captcha the kernel asked for. VK-based kernels spread their streams over every call link
 * and fetch credentials per stream group, so a captcha often comes up while the other streams keep
 * the tunnel going - that partial one leaves the status alone and waits for the user on
 * HomeScreen's card; only a blocking one takes over the status and opens the dialog itself.
 */
fun requestCaptcha(ctx: KernelLogContext, session: CaptchaSession) {
    CoreServiceState.setCaptchaSession(session)
    if (!session.partial) {
        // null lets the CaptchaRequired status itself show in the notification.
        CoreServiceState.setStatusText(null)
        ctx.launchCaptchaActivityIfForeground(session.url)
    }
}

/** Keeps a pending captcha's [CaptchaSession.partial] in step with whether any stream is up. */
fun syncCaptchaWithTunnel(ctx: KernelLogContext, alive: Boolean) {
    val session = CoreServiceState.captchaSession.value ?: return
    if (session.partial == alive || CoreServiceState.status.value is CoreStatus.Suppressed) return
    requestCaptcha(ctx, session.copy(partial = alive))
}

/**
 * Drops a stdin-bridged captcha (qWDTT/CSQTT) the binary no longer waits for. The pending id goes
 * first, so the session going null isn't taken for a user cancel and echoed back over stdin.
 */
fun clearStaleCaptcha(ctx: KernelLogContext) {
    if (CoreServiceState.captchaSession.value?.needsResultToken != true) return
    ctx.setPendingCaptchaSessionId(-1L)
    CoreServiceState.setCaptchaSession(null)
}

/**
 * VK refusing anonymous guests into a call ("Call requires auth: anonymous calls are disabled",
 * VK error 9005/960, in every VK kernel's own wording around it; FreeTurn before 5.0 also printed
 * a bare "ANON_BLOCKED", qWDTT 1.4.6+ prints "VK_ANON_DISABLED|") - which VK has done for its calls since December 2026. Ends the run with
 * [messageRes] and returns true for [Kernel.parseLogLine] to return, instead of the watchdog
 * restarting into the same refusal. A tunnel already up on other calls is left alone.
 */
fun stopOnVkAnonymousBlocked(
    line: String,
    lower: String,
    state: BinaryOutputState,
    ctx: KernelLogContext,
    messageRes: Int
): Boolean {
    if (!lower.contains("anonymous calls are disabled") && line.trim() != "ANON_BLOCKED" &&
        !line.startsWith("VK_ANON_DISABLED|")
    ) return false
    if (CoreServiceState.status.value is CoreStatus.Connected) return false
    failRun(ctx.getString(messageRes), state, ctx)
    return true
}

/**
 * A double-quoted YAML scalar for the config files the kernels and hev read: the value comes back
 * exactly as given. Raw, a line break would fold into a space and a control character would break
 * the file, so those go in as escapes.
 */
fun yamlQuoted(value: String): String = buildString(value.length + 2) {
    append('"')
    for (c in value) when (c) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if (c < ' ' || c == '\u007f') append("\\x%02x".format(c.code)) else append(c)
    }
    append('"')
}

/** A run that can't get anywhere until the user does something - a restart wouldn't help. */
fun failRun(reason: String, state: BinaryOutputState, ctx: KernelLogContext) {
    if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
        CoreServiceState.setStatus(CoreStatus.Error(reason))
        ctx.setLastFailureReason(reason)
        ctx.updateNotification(ctx.getString(R.string.error_connecting))
    }
    state.startupFailed = true
}

/** Connected, unless the run is suppressed - whether it was set. */
fun markConnected(ctx: KernelLogContext): Boolean {
    if (CoreServiceState.status.value is CoreStatus.Suppressed) return false
    CoreServiceState.setStatus(CoreStatus.Connected)
    ctx.updateNotification(ctx.getString(R.string.core_active))
    return true
}

fun markConnecting() {
    CoreServiceState.setStatus(CoreStatus.Connecting)
    // null, not the literal text - lets a watchdog restart's "Restarting (N/M)" show through
    // instead of being clobbered by a redundant "Connecting".
    CoreServiceState.setStatusText(null)
}

/**
 * One implementation per tunnel backend (Turnable/Olcrtc/Webdav/FreeTurn/Qwdtt/OpenFlux). Adding
 * or removing a kernel means adding/removing one object here and one line in [KernelRegistry] -
 * [com.wireturn.app.CoreService] itself stays generic.
 */
interface Kernel {
    val variant: KernelVariant

    /**
     * False for a "kernel" with no process of its own (see XrayKernel): CoreService then starts
     * nothing and only mirrors Xray's own state, and [buildCommand]/[parseLogLine] are never used.
     */
    val runsBinary: Boolean get() = true

    /** Full argv (binary path at index 0) for launching this kernel's binary with [cfg]. */
    fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String>

    /**
     * What runs, resolved right before each start of the binary - for what the kernel fetches
     * first (qWDTT's credentials service). The rest of the run gets the result.
     * Throws [KernelPrepareException].
     */
    suspend fun prepare(ctx: KernelCommandContext, cfg: ClientConfig): ClientConfig = cfg

    /** Extra environment variables for the binary's process. */
    fun environment(ctx: KernelCommandContext, cfg: ClientConfig): Map<String, String> = emptyMap()

    /**
     * Lines written to the binary's stdin right after it starts, before anything else goes there -
     * secrets it reads from stdin to keep them off the command line (CSQTT's VK token).
     */
    fun initialStdin(ctx: KernelCommandContext, cfg: ClientConfig): List<String> = emptyList()

    /**
     * Once the binary is up, before its output is read: what the run serves it besides stdin -
     * OpenFlux's IPC socket. Work started with [log]'s launch ends with the run.
     */
    fun onStarted(cmd: KernelCommandContext, log: KernelLogContext, cfg: ClientConfig) {}

    /**
     * Full argv of a second binary to run next to this kernel's own for this run, or null for
     * none: started first, stopped along with it, and its exit ends the run too. Its output goes
     * to the log as is; [KernelLogContext.writeToSidecar] feeds its stdin.
     */
    fun buildSidecarCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String>? = null

    /**
     * A line for the binary's stdin when the screen turns on or off (also sent right after start
     * with the screen off), or null if it doesn't take one - qWDTT's SCREEN_ON/SCREEN_OFF.
     */
    fun screenStateCommand(screenOn: Boolean): String? = null

    /**
     * Handles one line of the binary's stdout, updating [CoreServiceState] as needed via [ctx]
     * and [state]. Returns true to stop reading this run's output (fatal error, or a transient
     * failure the watchdog should retry) - same contract as the original per-kernel handlers.
     */
    suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean

    /** Level of one line of this kernel's output, or null to fall back to [LogLevels.detect]. */
    fun logLevel(line: String): LogLevel? = null

    /**
     * Whether [parseLogLine] gets this [LogLevel.DEBUG] line. Every kernel runs with its debug
     * output on (the log level setting decides what's kept), but debug lines reusing the words the
     * status heuristics look for (a failed captcha-proxy request, a credential retry) would trip
     * them - so each kernel lets through only the debug lines it actually uses.
     */
    fun parsesDebugLine(line: String): Boolean = false

    /**
     * Chatty lines the binary logs above debug level (per connection, per retry, periodic stats):
     * shown as [LogLevel.DEBUG], but unlike real debug lines still handed to [parseLogLine] -
     * some of them are status signals too (a per-connection "connection refused", qWDTT's "Relay:").
     */
    fun isNoise(line: String): Boolean = false

    /**
     * Per-packet trace lines a kernel can't be told to leave out without losing the debug output
     * [parseLogLine] relies on: dropped before anything else - never logged, never parsed. Called
     * on every raw line, so it must stay a few cheap string checks.
     */
    fun isDiscarded(line: String): Boolean = false

    /**
     * How long the status may sit in Connecting before CoreService's watchdog restarts the binary.
     * Longer for a kernel that deliberately waits out outages on its own (see TurnableKernel).
     */
    val connectingTimeoutMs: Long get() = 120_000L

    /**
     * Whether this kernel, with this profile, can take the VPN's TUN itself (raw IP packets, no
     * hev in between) - used when the VPN runs without Xray, see [usesNativeTun]. The kernel then
     * gets [KernelCommandContext.nativeTunSocket] in [buildCommand], reports the address/DNS/MTU
     * the VPN is to be built with, and receives the TUN over that socket.
     */
    fun supportsNativeTun(cfg: KernelConfig): Boolean = false

    /** Command-line flags whose values should be redacted in the app's own log (see CoreService). */
    val sensitiveCommandFlags: Set<String> get() = emptySet()

    /**
     * [line] as shown in the app's own log, which the user may share for support: anything secret
     * in the binary's output masked. Only the log gets this - [parseLogLine] still sees [line].
     */
    fun redactLogLine(line: String): String = line

    /** "Name (detail)" of [cfg] for the session-start line in the app's log. */
    fun logLabel(cfg: KernelConfig): String

    /**
     * Whether going from [old] to [new] changes a ClientConfig setting this kernel's command reads
     * besides its KernelConfig (which CoreService compares itself) - its local listen or SOCKS5
     * address and auth - so the running binary has to be restarted. No default: a kernel that
     * forgot one would silently keep running on the old address. See [listenAddrChanged] and
     * [socksListenerChanged].
     */
    fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean

    /**
     * Counted as started and Connecting right at launch, not from its first status line - for a
     * kernel whose output has none until its first session is up.
     */
    val connectingOnStart: Boolean get() = false

    /**
     * A subscription refresh's [new] config for a profile that has [old]: what the subscription
     * doesn't carry (a locally added call link, settings made on this device) is kept from [old].
     * Only called with both of this kernel's type; by default the subscription's config wins.
     */
    fun mergeSubscriptionUpdate(old: KernelConfig, new: KernelConfig): KernelConfig = new

    // --- UI / display metadata (was duplicated per-kernel `when`s across ProfilesUI, XraySetupScreen, CoreTriggerController, ValidatorUtils) ---

    /** Short kernel name, e.g. R.string.kernel_turnable. */
    val displayNameRes: Int

    /** The config screen Activity for editing a profile of this kernel. */
    val configActivityClass: Class<out Activity>

    /** One-line description shown in profile lists/notifications (was `KernelConfig.description()`). */
    fun description(context: Context, cfg: KernelConfig): String

    /** Extra profile-summary tags shown alongside [description] (e.g. non-default security/transport options), empty if this kernel has none. */
    fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> = emptyList()

    /** Profile list icon for this kernel's config (outlined variant used where the kernel has none of its own). */
    fun iconRes(cfg: KernelConfig, outlined: Boolean): Int

    /** "WireGuard isn't used with X" copy shown for SOCKS5-native kernels on the Xray setup screen. */
    val wgNotUsedMessageRes: Int get() = R.string.wg_not_used_with_webdav

    /**
     * Whether this kernel's own SOCKS5 listener accepts username/password auth - false only for
     * OpenFlux, whose embedded server has no auth flags upstream. Irrelevant for non-SOCKS5-native
     * kernels (Turnable/FreeTurn), which never reach the code paths that check this. Mirrors
     * [KernelVariant.socks5SupportsAuth] (the canonical, data-layer source of this fact - also
     * consulted by ClientConfig.socksNativeValidationError) so both stay in sync automatically.
     */
    val socks5SupportsAuth: Boolean get() = variant.socks5SupportsAuth

    /**
     * This kernel's fixed transport requirement ("tcp"/"udp"), if it has one that can conflict
     * with the Xray protocol/link riding on top of it - only Turnable (route-dependent) and
     * FreeTurn (mode-dependent) have one; every other kernel returns null.
     */
    fun requiredTransport(cfg: KernelConfig): String? = null

    // --- Share-link decoding (was the scheme-dispatch `when` in ProfileManager's text-subscription parser) ---

    /** Parses [uri] into this kernel's config, or null if [uri] isn't (validly) this kernel's scheme. */
    fun decodeUri(uri: String): KernelConfig?

    /** Best-effort display name pulled from [uri] itself (e.g. a query param or fragment), if any. */
    fun displayNameFromUri(uri: String): String? = null

    /** Fallback profile name when [displayNameFromUri] found nothing. */
    val defaultProfileName: String
}

/** For [Kernel.localSettingsChanged]: the local UDP/TCP listen address the kernel serves on. */
fun listenAddrChanged(old: ClientConfig, new: ClientConfig): Boolean =
    old.listenAddr != new.listenAddr

/** For [Kernel.localSettingsChanged]: the kernel's own SOCKS5 listener - address and auth. */
fun socksListenerChanged(old: ClientConfig, new: ClientConfig): Boolean =
    old.socksAddr != new.socksAddr ||
            old.isSocksAuthEnabled != new.isSocksAuthEnabled ||
            old.socksUser != new.socksUser ||
            old.socksPass != new.socksPass

object KernelRegistry {
    private val all: List<Kernel> = listOf(
        TurnableKernel,
        OlcrtcKernel,
        WebdavKernel,
        FreeTurnKernel,
        QwdttKernel,
        OpenFluxKernel,
        CsqttKernel,
        // Last: its decodeUri takes any valid vless/trojan/hysteria2 link.
        XrayKernel
    )
    private val byVariant = all.associateBy { it.variant }

    fun get(variant: KernelVariant): Kernel = byVariant.getValue(variant)

    /** Tries every kernel's [Kernel.decodeUri] and returns the first match, if any. */
    fun decodeUri(uri: String): Pair<Kernel, KernelConfig>? =
        all.firstNotNullOfOrNull { k -> k.decodeUri(uri)?.let { k to it } }
}
