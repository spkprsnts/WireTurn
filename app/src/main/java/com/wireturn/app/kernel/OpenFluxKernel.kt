package com.wireturn.app.kernel

import android.content.Context
import androidx.core.net.toUri
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.LogLevel
import com.wireturn.app.LogLevels
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.kernel.MailruSignIn
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.data.kernel.OpenFluxScripts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.wireturn.app.ui.activities.kernel.OpenFluxConfigActivity
import java.io.File

// OpenFlux (external/openflux, upstream OpenFluxTeam/OpenFlux). Its one captcha flow is Yandex's
// (OpenFluxChecks), and there's no single clean "connected" line either - the transports it wraps (Yandex.Docs, vyandex/"Volga", Yandex
// Boards, Telemost, MAX/oneme, cups.online, Avito, Mail.ru Docs) differ a lot in how much they log,
// so parseLogLine's connected/error detection is split by transport below. log.Fatalf hard failures in main.go also
// exit the process, so the generic "no output before exit" fallback in CoreService.runBinary
// would eventually catch those too, but matching the line directly gives a much faster, more
// specific error.
object OpenFluxKernel : Kernel {
    override val variant: KernelVariant = KernelVariant.OPENFLUX

    // --url carries the Yandex.Docs document link, which is effectively the shared secret/
    // rendezvous point for that transport - as sensitive as FreeTurn's -links/-sub.
    override val sensitiveCommandFlags: Set<String> =
        setOf("--maxToken", "--url", "--session-context")

    override fun logLabel(cfg: KernelConfig): String =
        "OpenFlux (${(cfg as KernelConfig.OpenFlux).config.transport})"

    // No SOCKS5 auth flags exist upstream - only the address matters.
    override fun localSettingsChanged(old: ClientConfig, new: ClientConfig): Boolean =
        old.socksAddr != new.socksAddr

    override val displayNameRes: Int = R.string.kernel_openflux
    override val configActivityClass = OpenFluxConfigActivity::class.java
    override val wgNotUsedMessageRes: Int = R.string.wg_not_used_with_openflux
    // socks5SupportsAuth comes from the default (KernelVariant.socks5SupportsAuth = variant != OPENFLUX).

    // --debug is always on (see buildCommand) and parseLogLine depends on its output.
    override fun parsesDebugLine(line: String): Boolean = true

    // utils.EnableDebug gives the std logger Lshortfile ("... 15:04:05.000000 main.go:42: msg"),
    // while utils.Debugf writes through a second logger without it ("... 15:04:05.000000 msg").
    // Upstream reports transport failures through Debugf too, so a debug-shaped line only drops to
    // DEBUG when its text doesn't read as a warning/error.
    // A script transport's console.* (goja's own logger: whole seconds, then the script's "[TAG]")
    // traces every message it gets - and pretty-printed objects run on over unstamped lines - so
    // it's debug output too, unless it reads as a warning/error.
    override fun logLevel(line: String): LogLevel? {
        val prefix = STD_LOG_PREFIX.find(line)
        val debugShaped = when {
            prefix != null -> prefix.groups[1] == null
            else -> SCRIPT_CONSOLE.containsMatchIn(line) || JSON_CONTINUATION.matches(line)
        }
        if (!debugShaped) return null
        return LogLevels.fromKeywords(line).takeIf { it != LogLevel.INFO } ?: LogLevel.DEBUG
    }

    // Microseconds only appear once EnableDebug has run - earlier lines (deprecated-flag warnings)
    // don't match and fall back to LogLevels.detect.
    private val STD_LOG_PREFIX =
        Regex("""^\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2}\.\d+ (\S+\.go:\d+: )?""")
    private val SCRIPT_CONSOLE = Regex("""^\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2} \[""")
    private val JSON_CONTINUATION = Regex("""\s+"[^"]*": .*|\s*[}\]],?""")

    // Script transports log what they parse off a board's page whole (MTS-Link's "full baseInfo",
    // its init message, the socket URL with the client's id) - board tokens, signatures, the
    // owner's account. Masks the value of any such key, quoted or bare, in JSON or a query string.
    // And the core quotes its KDF contexts ("[KEY] context=...", "no answer from the peer under KDF
    // context ...; trying ..."): the primary one is the document/board link or the profile's own
    // context, the alternates other carrier URLs or a cupsonline room list - all as secret as
    // --url. Only the placeholder and a bare transport name stay readable.
    override fun redactLogLine(line: String): String {
        var masked = SECRET_VALUE.replace(line, "$1***")
        masked = PERSONAL_VALUE.replace(masked, "$1***")
        if (!CONTEXT_LINE.containsMatchIn(masked)) return masked
        return GO_QUOTED.replace(masked) {
            if (it.groupValues[1] in PUBLIC_CONTEXTS) it.value else "\"***\""
        }
    }

    // A masked value: quoted, or bare up to a space, quote or JSON/query separator.
    private const val BARE_CHAR = """[^\s"',&}\]]"""
    private const val VALUE = """("[^"]*"|'[^']*'|$BARE_CHAR+)"""

    private val SECRET_VALUE = Regex(
        """("?\b(?:(?i:\w*(?:token|jwt|signature|secret|password|cookie)\w*)|\w*UID|uid)"?\s*[:=]\s*)""" + VALUE
    )

    // The owner's login, email, account: words the core's own prose uses too ("failed to login:
    // dial tcp ..."), so only as a key - quoted, before "=", right against its value - or before a
    // quoted value or one that looks like an address or a number.
    private const val PERSONAL_KEY = """(?:login|email|account\w*)"""
    private val PERSONAL_VALUE = Regex(
        """("$PERSONAL_KEY"\s*[:=]\s*|\b$PERSONAL_KEY(?:\s*=\s*|:(?=[^\s"'])|:\s*(?=["']|$BARE_CHAR*[@\d])))""" + VALUE
    )
    private val CONTEXT_LINE = Regex("""\[KEY(?:DUMP)?] |KDF context|alternate context""")
    private val GO_QUOTED = Regex(""""((?:[^"\\]|\\.)*)"""")
    private val PUBLIC_CONTEXTS: Set<String> =
        OpenFluxConfig.PLATFORMS.toSet() + OpenFluxConfig.CONTEXT_PLACEHOLDER + "script" + "direct"

    // Routine socket recycles: Yandex.Docs, Mail.ru and Boards servers close a healthy WebSocket
    // with 1005 every ~20-60s, and the transport is back within a second or two - its first
    // reconnect after a healthy session is always "(attempt 0)", later ones mean real failures.
    // parseLogLine still gets these; they just don't read as errors in the log.
    // The session also sends ahead of its transport: a script one is still opening its board when
    // the handshake starts, every link is down between reconnects - a failed send per packet,
    // dozens in the first second. The link's own state lines are what tell its health.
    override fun isNoise(line: String): Boolean =
        ROUTINE_RECYCLE.containsMatchIn(line) || ROUTINE_RECONNECT.containsMatchIn(line) ||
                line.endsWith(": transport not connected")

    // Since 0.1.0 level 2 (--debug=2, which parseLogLine needs) also carries level 1's packet
    // lines and several per-packet traces of its own - thousands a second under load, several per
    // packet with a key. None of them is a status signal; the summaries that are (key mismatch,
    // handshake diagnosis, codec/context fallback) are separate Infof lines.
    override fun isDiscarded(line: String): Boolean {
        val tag = line.indexOf('[')
        return tag in 0..40 && (
                PER_PACKET_TRACES.any { line.startsWith(it, tag) } ||
                        // Boards echoes every object back to its sender, logged per packet as
                        // "[BOARDS] <action>: own echo (...), skip" - the action is a variable, so no prefix.
                        (line.startsWith("[BOARDS] ", tag) && line.contains(": own echo (")) ||
                        // Avito's stats loop logs every room every 5s ("[AVITO-tx-00 <id>] tx=..."); the
                        // "[AVITO-TOTAL]" line after them stays as the one summary, like "[CUPS-TOTAL]".
                        line.startsWith("[AVITO-tx-", tag) || line.startsWith("[AVITO-rx-", tag)
                )
    }

    private val PER_PACKET_TRACES = listOf(
        "[TUNNEL] -> ",
        "[TUNNEL] <- ",
        // Stream mode's own per-frame line (transport/phpbox/log.go), same level as [TUNNEL].
        "[STREAM] -> ",
        "[STREAM] <- ",
        // Boards (transport/yandex/boards.go): every received packet, and the drop-objects
        // that clears each received batch off the board again.
        "[BOARDS<-] ",
        "[BOARDS] dropped ",
        // Telemost's striped link (transport/striped.go): one line per resent piece.
        "[STRIPE] seq ",
        "[BATCH] Send: enqueued",
        "[BATCH] Recv: ",
        "[BATCH] flushLoop: ",
        "[CRYPTO] Send #",
        "[CRYPTO] Recv #",
        "[CRYPTO] Recv raw ",
        "[CRYPTO] Recv DECRYPT FAIL",
        "[CRYPTO] Recv DROP",
        "[SESSION] send IPv4 #",
        "[SESSION] recv IPv4 #",
        "[SESSION] recv from "
    )

    private val ROUTINE_RECYCLE =
        Regex("""\[(?:YDOCS] Read error|M-DOCS] Read error|BOARDS] ws error): (?:read: )?websocket: close 1005""")
    private val ROUTINE_RECONNECT =
        Regex("""\[(?:YDOCS|M-DOCS)] reconnecting in \S+ \(attempt 0\)""")

    // Go's net.DNSError always renders as "... lookup <host>: no such host" - pulls the host back
    // out for error_openflux_dns_lookup_failed (see parseLogLine point 0d) instead of asserting
    // it's the document URL, since a device-level DNS interceptor can be what's actually failing.
    private val DNS_LOOKUP_HOST_REGEX = Regex("lookup ([^:]+): no such host")

    // Lines from the document transports themselves (their own log prefixes, the shared Yandex
    // captcha solver, and main.go's fatal for a synchronous Start() failure) - as opposed to the
    // SOCKS5 inbound's per-connection lines, see parseLogLine point 0d.
    private val TRANSPORT_LOG_MARKERS = listOf(
        "[ydocs]",
        "[volga]",
        "[boards]",
        "[m-docs]",
        "[telemost]",
        "[captcha]",
        "failed to start transport",
        STREAM_START_FAILED
    )

    // Stream mode's own fatal for a carrier that didn't start (main.go runStreamClient:
    // log.Fatalf("--mode=stream: %v") around streamproxy's "start carrier: ...") - its counterpart
    // of the classic "Failed to start transport". Other "--mode=stream: " fatals (the SOCKS5 bind)
    // are point 1's plain hard errors.
    private const val STREAM_START_FAILED = "--mode=stream: start carrier"
    private const val STREAM_FATAL = "--mode=stream: "

    // cupsonline.go's reportRooms: "[CUPS] Cups: живых комнат <alive>/<total>".
    private val CUPS_ALIVE_ROOMS_REGEX = Regex("""живых комнат (\d+)/(\d+)""")

    // avito.go's per-room lines name the room by the first 8 characters of its id:
    // "[AVITO] WS ready: <id> ver=..." and "[AVITO] ws error (<id>): <error>".
    private val AVITO_READY_REGEX = Regex("""\[AVITO] WS ready: (\S+)""")
    private val AVITO_WS_ERROR_REGEX = Regex("""\[AVITO] ws error \(([^)]+)\)""")

    // Same "healthy session" cutoff yandex.go uses before resetting its own reconnect backoff.
    private const val YANDEX_HEALTHY_SESSION_MS = 15_000L

    // How long the watchdog leaves a Yandex check that ended its run (point 0f) before it starts
    // the next one - which asks again, replacing the check, if it's still not passed.
    private const val YANDEX_CHECK_RESTART_DELAY_MS = 60_000L

    // Failed Volga batch sends this close to the burst's first are the same burst (point 4b). Not
    // from the last one: batches failing on and on still count once every this long.
    private const val VOLGA_BATCH_BURST_MS = 5_000L

    private fun newVolgaBatchBurst(state: BinaryOutputState): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        val since = state.volgaBatchBurstAt
        if (since != null && now - since < VOLGA_BATCH_BURST_MS) return false
        state.volgaBatchBurstAt = now
        return true
    }

    // One entry per deterministic "this exact link/config can never work" signal - matched against
    // an already-lowercased log line, scoped to the transport(s) whose own Go source actually
    // produces that wording, so a new transport just adds a row here instead of a new if-block.
    // Doesn't cover 0d (DNS failure - needs isNetworkMissingAndHandled() first and a dynamic host
    // in the message) or point 1 (generic panics - message is the raw line, not a resource lookup).
    private class FastFailRule(
        val transports: Set<String>,
        val messageRes: Int,
        val matcher: (String) -> Boolean
    )

    // Declared before FAST_FAIL_RULES: object properties initialize in declaration order.
    private val ALL_TRANSPORTS =
        setOf("yandex", "vyandex", "boards", "mailru", "cupsonline", "avito", "oneme", "telemost") +
                OpenFluxConfig.SCRIPT_TRANSPORTS

    private val FAST_FAIL_RULES = listOf(
        // 0a. Volga auth failure (transport/yandex/vyandex.go): "action_url missing" means the
        // shared link is a classic Yandex.Docs document with no Volga real-time-editor backend -
        // vyandex can never authenticate against it, no matter how long it retries.
        FastFailRule(setOf("vyandex"), R.string.error_openflux_vyandex_wrong_doc) {
            "action_url missing" in it
        },
        // 0b. The mirror image of 0a: classic yandex transport (transport/yandex/yandex.go
        // fetchDocInfo) pointed at a Volga-only document. All six of these are read from the same
        // already-fetched, already-parsed client-config page - structural for this doc (Yandex
        // migrated it off the legacy editor to only_office/volga, see openflux#10/#31/#86), not a
        // transient fetch hiccup - despite each one's own "will reconnect" wording (point 4 below
        // still retries these forever via openFluxYandexFailureCounter, but that's tuned for
        // routine network noise: 8 occurrences with a growing backoff between them means minutes
        // of a falsely "Connected" status - see point 3 - before it finally gives up).
        FastFailRule(setOf("yandex"), R.string.error_openflux_yandex_wrong_doc) {
            "officeactiondata missing" in it || "editor_config nil" in it ||
                    "officeactiondata.balancer_url missing" in it || "editor_config.document missing" in it ||
                    "editor_config.token missing" in it || "editor_config.document.key missing" in it
        },
        // 0c. Doc URL points nowhere valid: yandex.go's fetchDocInfo says "config not found: ...",
        // vyandex.go's says "client-config not found in ...", both cases where the page fetched
        // successfully but wasn't a real Yandex.Docs/Volga document page (deleted, private, wrong
        // link entirely).
        FastFailRule(setOf("yandex", "vyandex"), R.string.error_openflux_doc_not_found) {
            "config not found" in it
        },
        // 0e. Mail.ru's own analogue of 0c: mailru.go's fetchDocInfo wraps ANY non-200 response
        // from cloud.mail.ru/api/v4/r7/edit as "API returned status %d" - most of that range is
        // routine and stays on the counter below (429/5xx are legitimately transient), but 400
        // (malformed weblink) and 404 (deleted/wrong id) are deterministic given this exact link.
        FastFailRule(setOf("mailru"), R.string.error_openflux_doc_not_found) {
            "api returned status 400" in it || "api returned status 404" in it
        },
        // 0e'. Since 0.14.2 Cloud answers an anonymous r7/edit with 401 ("public is available with
        // auth only"): the document opens only with a Mail.ru sign-in in the cookie store, and since
        // 0.14.3 an exit no longer hands its own to the client. No sign-in (see MailruSignIn), or an
        // expired one - retrying can't get past either.
        FastFailRule(setOf("mailru"), R.string.error_openflux_mailru_login) {
            "api returned status 401" in it
        },
        // 0e''. 403 from r7/edit with a sign-in: Cloud doesn't take the session (expired, or an
        // incomplete jar - see MailruSignIn.verify), or this account may not edit the document
        // (its link shares it for viewing only). Seen live: an exit signed in from a browser opened
        // the same document while the client got 403 on every attempt.
        FastFailRule(setOf("mailru"), R.string.error_openflux_mailru_forbidden) {
            "api returned status 403" in it
        },
        // 0f'. A passport.yandex login redirect: the document isn't open to anonymous access.
        // yandex.go re-fetches every 30s forever ("fetchDocInfo needs external help: ...") and
        // vyandex.go fails Start() ("Failed to start transport: auth: ..."), both with the sentinel
        // error's own text. Its SmartCaptcha sibling is point 0f in parseLogLine.
        FastFailRule(setOf("yandex", "vyandex"), R.string.error_openflux_yandex_login) {
            "yandex docs: login required" in it
        },
        // 0g. Boards' own take on 0f: boards.go only knows the PoW captcha, so anything its solver
        // can't get through (a SmartCaptcha behind it) fails Start() as "boards auth: captcha
        // solve: ...".
        FastFailRule(setOf("boards"), R.string.error_openflux_yandex_captcha) {
            "boards auth: captcha solve" in it
        },
        // 0h. Every room in the cupsonline room list answered as closed (cupsonline.go's
        // enterRooms: "no rooms joined: all rooms are gone") - only a fresh list from the exit
        // node helps. Rooms that merely didn't answer are point 6's retry instead.
        FastFailRule(setOf("cupsonline"), R.string.error_openflux_cups_rooms_gone) {
            "all rooms are gone" in it
        },
        // 0k. The avito url holds no room list the core can unpack (avito.go's enterRooms: a
        // client never creates rooms of its own) - Start() fails with it.
        FastFailRule(setOf("avito"), R.string.error_openflux_avito_bad_rooms) {
            "--url must contain room list" in it
        },
        // 0j. Telemost's own connection-info call (transport/yandex/telemost.go) answering 404: the
        // conference link names no conference (mistyped, or it was ended) - Start() fails with it.
        FastFailRule(setOf("telemost"), R.string.error_openflux_telemost_not_found) {
            "api returned status 404" in it
        },
        // 0i. Since 0.2.0 a keyed profile tries its alternate KDF contexts before giving up, and
        // then says so in one line ("... failed authentication under all N KDF contexts tried ...:
        // the encryption key differs from the peer's") - no retry makes the keys agree.
        FastFailRule(ALL_TRANSPORTS, R.string.error_openflux_key_mismatch) {
            "the encryption key differs from the peer's" in it
        }
    )

    // A passed Yandex check (point 0f) put the status back to Connecting (setCaptchaSession), with
    // "Running as CLIENT" (point 3) possibly long past: the carrier coming up is the way back.
    // And the end of a check still up: the core can ask again before it has taken the cookies of
    // the one just passed, and Yandex then lets the page through with no check to pass - left
    // there, a blank dialog over a running tunnel (seen live).
    private fun connectedAfterCheck(state: BinaryOutputState, ctx: KernelLogContext) {
        if (CoreServiceState.captchaSession.value?.yandexCheckTransport != null) {
            CoreServiceState.setCaptchaSession(null)
        }
        if (!state.yandexCheckRequested || CoreServiceState.status.value !is CoreStatus.Connecting) return
        CoreServiceState.setStatus(CoreStatus.Connected)
        ctx.updateNotification(ctx.getString(R.string.core_active))
    }

    // The core's --ipc-socket, for a Yandex check's cookies (OpenFluxChecks): on this run's
    // abstract socket name.
    private fun ipcSocket(ctx: KernelCommandContext, o: OpenFluxConfig): String? =
        ctx.runSocket.takeIf { o.transport in OpenFluxChecks.TRANSPORTS && it.isNotEmpty() }

    override fun onStarted(cmd: KernelCommandContext, log: KernelLogContext, cfg: ClientConfig) {
        val o = (cfg.kernelConfig as? KernelConfig.OpenFlux)?.config ?: return
        val socket = ipcSocket(cmd, o) ?: return
        log.launch { OpenFluxChecks.serve(socket) }
    }

    // Common tail for every deterministic, non-retriable failure below: sets CoreStatus.Error (skip
    // if a higher-priority Suppressed state is already active), marks the run failed so
    // CoreService's watchdog does NOT retry it, and tells the log-reading loop to stop.
    private fun failFast(
        message: String,
        state: BinaryOutputState,
        ctx: KernelLogContext
    ): Boolean {
        if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
            CoreServiceState.setStatus(CoreStatus.Error(message))
            ctx.updateNotification(ctx.getString(R.string.error_connecting))
        }
        state.startupFailed = true
        return true
    }

    override fun description(context: Context, cfg: KernelConfig): String {
        val config = (cfg as KernelConfig.OpenFlux).config
        return context.getString(displayNameRes) + " " + config.platformDisplayName
    }

    override fun profileSummaryExtra(context: Context, cfg: KernelConfig): List<String> {
        val config = (cfg as KernelConfig.OpenFlux).config
        return listOfNotNull(
            context.getString(R.string.kernel_tag_no_server).takeIf { config.isStream },
            context.getString(R.string.kernel_tag_encrypted)
                .takeIf { !config.isStream && config.encryptionKey.isNotBlank() },
            context.getString(R.string.kernel_tag_legacy_codec)
                .takeIf { !config.isStream && config.legacyCodec }
        )
    }

    override fun iconRes(cfg: KernelConfig, outlined: Boolean): Int =
        when ((cfg as KernelConfig.OpenFlux).config.transport) {
            "yandex", "vyandex" -> R.drawable.ic_yandex_docs
            "oneme" -> R.drawable.ic_max
            "cupsonline" -> R.drawable.ic_cupsonline
            "avito" -> R.drawable.ic_avito
            "mailru" -> R.drawable.ic_mailru
            "boards" -> R.drawable.ic_yandex_boards
            "telemost" -> R.drawable.ic_telemost
            "mtslink" -> R.drawable.ic_mts_link
            in OpenFluxConfig.SCRIPT_TRANSPORTS -> R.drawable.draw_24px
            else -> R.drawable.route_24px
        }

    override val defaultProfileName: String = "OpenFlux Server"

    override fun decodeUri(uri: String): KernelConfig? =
        OpenFluxConfig.parse(uri)?.let { KernelConfig.OpenFlux(it) }

    override fun displayNameFromUri(uri: String): String? = try {
        (OpenFluxConfig.decodeV1(uri) ?: OpenFluxConfig.decodeImport(uri))
            ?.let { return it.get("name")?.takeIf { n -> n.isJsonPrimitive }?.asString?.takeIf(String::isNotBlank) }
        val u = uri.toUri()
        // The legacy scheme carries the name in a "name" query param; OlConnect's dialect (see
        // OpenFluxConfig.parseOlConnectDialect) puts it in the URL-encoded fragment instead
        // ("+" for spaces, like java.net.URLEncoder), so fall back to that.
        u.getQueryParameter("name") ?: u.encodedFragment?.replace("+", "%20")
            ?.let(android.net.Uri::decode)?.takeIf(String::isNotBlank)
    } catch (_: Exception) {
        null
    }

    // Since 0.14.5 Avito's dial gate (transport/avito/dialgate.go) keeps the pause after a 429 -
    // doubling from 30 s up to 30 min - in a file every Avito process reads before it dials. Its
    // default is in the temp directory, which on Android is /data/local/tmp: not writable, the
    // write fails silently and the pause dies with the process. CoreService restarts the kernel on
    // failures, so each new process would dial straight into the 429 again. In filesDir it
    // outlives the restart.
    override fun environment(ctx: KernelCommandContext, cfg: ClientConfig): Map<String, String> {
        val o = (cfg.kernelConfig as? KernelConfig.OpenFlux)?.config ?: return emptyMap()
        if (o.transport != "avito") return emptyMap()
        return mapOf("OPENFLUX_AVITO_GATE_FILE" to avitoGateFile(ctx).absolutePath)
    }

    private fun avitoGateFile(ctx: KernelCommandContext) = File(ctx.filesDir, "openflux-avito-gate")

    /**
     * The gate file ("HOLD BACKOFF LAST429 TAT", ms) also carries the dial budget's schedule (TAT,
     * GCRA): every room's reserved turn pushes it 12 s on, and a new process adopts it. Shared
     * between a node's long-lived processes that's the point; here the process before was killed
     * - a restart, a stop - and its 16 reservations died with it, yet each restart pushed TAT
     * another ~3 min on until no room's turn came within CoreService's connecting timeout (seen
     * live: no room dialed at all, TAT 5 min ahead). Only one Avito process runs at a time, so
     * the schedule starts over at each start; the pause after a 429 stays.
     */
    private fun resetAvitoDialSchedule(file: File) {
        val fields =
            runCatching { file.readText().trim().split(Regex("\\s+")) }.getOrNull() ?: return
        if (fields.size < 3 || fields.any { it.toLongOrNull() == null }) {
            file.delete()
            return
        }
        // Three fields are a valid file to the gate (dialgate.go's adopt: n >= 3), with no TAT.
        val _ = runCatching { file.writeText(fields.take(3).joinToString(" ") + "\n") }
    }

    // A JS transport's package goes where the core reads it (OpenFluxScripts) before the start.
    override suspend fun prepare(ctx: KernelCommandContext, cfg: ClientConfig): ClientConfig {
        val o = (cfg.kernelConfig as? KernelConfig.OpenFlux)?.config ?: return cfg
        if (!o.isScript) return cfg
        withContext(Dispatchers.IO) { OpenFluxScripts.install(ctx, o.transport) }
            ?: throw KernelPrepareException(R.string.error_openflux_script_missing, retryable = false)
        return cfg
    }

    override fun buildCommand(ctx: KernelCommandContext, cfg: ClientConfig): List<String> {
        val cmdArgs = mutableListOf<String>()
        val o = (cfg.kernelConfig as KernelConfig.OpenFlux).config
        if (o.transport == "avito") resetAvitoDialSchedule(avitoGateFile(ctx))
        cmdArgs.add("${ctx.nativeLibraryDir}/libopenflux.so")
        cmdArgs.addAll(
            listOf(
                // "--client" still works (kept as a deprecated alias for one release upstream) but is
                // slated for removal in v2 - "--role client" is the flag that replaces it.
                "--role", "client",
                // "--inbound" deliberately left unset: it defaults to socks5 on every non-macOS
                // platform (Android included), which is what cfg.socksAddr below expects.
                "--socks5", cfg.socksAddr.ifBlank { ClientConfig.DEFAULT_SOCKS_ADDR },
                "--transport", if (o.isScript) "script" else o.transport
            )
        )
        // The package prepare() put in place, checked against its signing key on load; named
        // after the profile's transport, which is also the carrier's name a Session goes by.
        if (o.isScript) {
            cmdArgs.addAll(
                listOf(
                    "--script-path", OpenFluxScripts.file(ctx.filesDir, o.transport).absolutePath,
                    "--script-pubkey", OpenFluxScripts.SIGNING_KEY,
                    "--script-name", o.transport
                )
            )
        }
        // The mode without a server: the stream mux to a PHP exit, still SOCKS5 without --inbound.
        // It has no codec, key or context of its own, so the classic flags below stay out.
        if (o.isStream) cmdArgs.addAll(listOf("--mode", OpenFluxConfig.MODE_STREAM))
        // No SOCKS5 auth flags exist upstream - cfg.isSocksAuthEnabled/socksUser/socksPass
        // don't apply to this kernel, unlike Qwdtt.
        if (o.transport == "oneme") {
            cmdArgs.addAll(listOf("--maxToken", o.maxToken, "--maxUid", o.maxUid))
        } else {
            cmdArgs.addAll(listOf("--url", o.url))
        }
        // Mail.ru opens a document only for a signed-in account since 0.14.2 (see MailruSignIn).
        // The stream mode's carrier never reads a cookie store (main.go's streamCarrier), so it
        // stays out of it.
        if (o.transport == "mailru" && !o.isStream) {
            MailruSignIn.prepareCookieStore(ctx.filesDir, o.url)
            cmdArgs.addAll(
                listOf(
                    "--cookie-store",
                    MailruSignIn.storeFile(ctx.filesDir).absolutePath
                )
            )
        }
        // Go's net takes a leading "@" for the abstract namespace.
        ipcSocket(ctx, o)?.let { cmdArgs.addAll(listOf("--ipc-socket", "@$it")) }
        // The binary's own default codec is "batched" (zstd + coalescing) - both ends of the
        // tunnel must use the same one, it isn't negotiated, so this only gets passed to fall
        // back to the old per-packet-LZ4 behavior for an exit-node that hasn't been updated past
        // the point batching was introduced.
        if (o.legacyCodec && !o.isStream) {
            cmdArgs.addAll(listOf("--codec", "legacy"))
        }
        // Needed for real log visibility: main.go's own client/transport lines (banner, "Running
        // as CLIENT", fatal errors) print unconditionally either way, but everything from the
        // transports' handshake/reconnect loops (utils.Debugf) is a no-op below level 2 - see
        // parseLogLine below, which depends on it to detect a dead session. The level is explicit:
        // since 0.1.0 --debug is a level, a bare one means 1 (a line per packet, no Debugf), and 3
        // adds hexdumps.
        cmdArgs.add("--debug=2")
        // Optional end-to-end encryption on top of the transport (--encryption-key-file, added
        // upstream alongside vyandex) - the flag takes a file path, not the secret itself, so it
        // gets written out fresh on every start rather than passed inline like -maxToken/-url.
        if (o.encryptionKey.isNotBlank() && !o.isStream) {
            val keyFile = File(ctx.filesDir, "openflux_key.txt")
            keyFile.writeText(o.encryptionKey)
            cmdArgs.addAll(listOf("--encryption-key-file", keyFile.absolutePath))
            // Preserve the context of imported links and migrated profiles; blank uses the
            // core's fixed default. Do not elide explicit values that happen to equal the URL.
            o.effectiveSessionContext?.let { cmdArgs.addAll(listOf("--session-context", it)) }
        }
        return cmdArgs
    }

    // "Running as CLIENT" is printed the instant main.go's trans.Start() call *returns* - but
    // both transports' Start() only kick off their handshake in a background goroutine and
    // return immediately (see external/openflux transport/yandex/yandex.go:68-78 and
    // transport/oneme/max_transport.go:35-55), so it is NOT a reliable "tunnel is actually up"
    // signal for either one. It's kept as the Connected signal only for Yandex, which has no
    // better one at all (see below); MAX gets a real one from its own call-signaling log.
    override suspend fun parseLogLine(
        line: String,
        lower: String,
        state: BinaryOutputState,
        ctx: KernelLogContext,
        cfg: ClientConfig
    ): Boolean {
        val o = (cfg.kernelConfig as? KernelConfig.OpenFlux)?.config
        val transport = o?.transport ?: "yandex"

        // 0f. Yandex answered a document carrier with a SmartCaptcha, or didn't take the core's
        // answer to the PoW showcaptchafast one: the user passes it in the app (OpenFluxChecks). yandex.go waits for the cookies, asking again every 30s ("[YDOCS]
        // fetchDocInfo needs external help: ..."), and a Session retries vyandex's start ("[SESSION]
        // carrier ... failed to start: auth: ...") - both go on once they come over --ipc-socket.
        // vyandex without a key fails Start() outright ("Failed to start transport: auth: ..."):
        // the check then seeds the next start, given time before the watchdog's - which comes
        // without the eternal watchdog too: stopping would end the session, and the check with it.
        if (o != null && transport in OpenFluxChecks.TRANSPORTS && OpenFluxChecks.asksForCheck(lower)) {
            state.yandexCheckRequested = true
            OpenFluxChecks.request(ctx, transport, o.url)
            if ("failed to start transport" in lower) {
                ctx.setMinRestartDelay(YANDEX_CHECK_RESTART_DELAY_MS)
                return failFast(ctx.getString(R.string.error_openflux_yandex_captcha), state, ctx)
            }
            state.startupEmitted = true
            return false
        }

        // 0a/0b/0c/0e/0f' (see FAST_FAIL_RULES above for what each one matches and why). Checked before
        // the generic "failed to start transport" catch-all further below, which would otherwise
        // show the raw log line (doc's office-metadata key dump, HTTP status, ...) as the error.
        for (rule in FAST_FAIL_RULES) {
            if (transport in rule.transports && rule.matcher(lower)) {
                return failFast(ctx.getString(rule.messageRes), state, ctx)
            }
        }

        // 0d. Some hostname failed to resolve - Go's net.DNSError text is always "... lookup
        // <host>: no such host". Deterministic *given a real HTTP round-trip attempt* (retrying
        // won't make a nonexistent hostname start resolving) - but the same text is exactly what a
        // device with no network at all produces too (DNS server unreachable), same as every other
        // network-shaped failure below, so check isNetworkMissingAndHandled() first like they do -
        // otherwise a brief connectivity blip (Wi-Fi/mobile handoff) shows a misleading permanent
        // error instead of the WaitingForNetwork state every sibling check falls back to. Excludes
        // cupsonline: it joins several rooms in parallel and tolerates any single room's own DNS
        // hiccup via its own per-room retry (point 6 below owns that transport's failure
        // handling, by how many rooms are still alive) - one room's transient "no such host" isn't fatal to
        // the others, so it must not be intercepted here. Only the transport's own lookups count
        // (TRANSPORT_LOG_MARKERS): every app connection through the SOCKS5 inbound logs the same
        // text for its own dead domain ("[SOCKS5] Dial failed: resolve: lookup <host>: no such
        // host" - e.g. a ColorOS system app probing a nonexistent host, WireTurn#35), which says
        // nothing about the tunnel.
        if (transport != "oneme" && transport != "cupsonline" && lower.contains("no such host") &&
            TRANSPORT_LOG_MARKERS.any { lower.contains(it) }
        ) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            val host = DNS_LOOKUP_HOST_REGEX.find(line)?.groupValues?.get(1) ?: line
            return failFast(
                ctx.getString(R.string.error_openflux_dns_lookup_failed, host),
                state,
                ctx
            )
        }

        // 6a. cupsonline couldn't enter any room, but not every one is closed (0h) - a network or
        // cups.online hiccup, so the watchdog retries instead of point 1 failing for good.
        if (transport == "cupsonline" && lower.contains("no rooms joined") &&
            (lower.contains("failed to start transport") || lower.contains(STREAM_START_FAILED))
        ) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            ctx.setLastFailureReason(ctx.getString(R.string.error_openflux_cups_rooms_unreachable))
            state.startupEmitted = true
            return true
        }

        // 6b. Since 0.2.0 a keyed profile runs as a Session, and a transport that fails to start
        // is no fatal "Failed to start transport" but '[SESSION] carrier "X" failed to start:
        // <error>; retrying in the background' - the core keeps trying on its own. The FAST_FAIL
        // rules above still catch the deterministic errors by their text; anything else only
        // means "not up yet", with the watchdog's connecting timeout as the backstop.
        if (lower.contains("[session] carrier") && lower.contains("failed to start")) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            if (transport == "cupsonline" && lower.contains("no rooms joined")) {
                ctx.setLastFailureReason(ctx.getString(R.string.error_openflux_cups_rooms_unreachable))
            }
            if (canUpdateConnectingStatus()) markConnecting()
            state.startupEmitted = true
        }

        // 1. Hard errors (log.Fatalf in main.go - prints then exits)
        if (lower.startsWith("panic:") ||
            lower.contains("failed to start transport") ||
            lower.contains(STREAM_FATAL) ||
            lower.contains("unknown transport type")
        ) {
            return failFast(line, state, ctx)
        }

        // 2. Connecting - first banner line, printed before the transport handshake starts
        // ("=== Universal Bypass Tool ===" before 0.1.0).
        if (lower.contains("=== openflux ===")) {
            if (canUpdateConnectingStatus()) {
                markConnecting()
            }
            state.startupEmitted = true
        }

        // 3. SOCKS5 listener is up - the transport handshake itself may still be running in the
        // background (see the class-level note above). Only a real "Connected" for Yandex, which
        // never logs a definite success of its own - see point 4. oneme has its own definite
        // success signal (point 5) that always logs *after* this line, so marking Connecting here
        // in the meantime is safe for it. cupsonline is different: trans.Start() (which is where
        // its "[CUPS] transport started" success line - point 6 - comes from) runs *before* this
        // "Running as CLIENT" line in main.go, so by the time this line arrives cupsonline may
        // already be Connected - calling markConnecting() unconditionally here would stomp that
        // back to Connecting with no later line to ever set it again. So cupsonline is left alone
        // entirely at this point; state.startupEmitted is already true from point 2 either way.
        // boards is like cupsonline in that its own definite signal (point 7) can already have
        // arrived - its WebSocket connects in the background right after the synchronous auth in
        // Start() - so it only moves to Connecting here if it isn't Connected yet. avito is the same:
        // its Start() only launches the room sockets, whose own ready lines (point 9) can come first.
        // telemost too: with the exit already in the conference, our lanes pair (point 8) before the
        // Session handshake's 3 s wait is over and this line comes (WireTurn#53).
        // Stream mode prints its own "Running as CLIENT (stream mux over <transport>, SOCKS5 on
        // ...)" once streamproxy.Start (the carrier's Start() included) has returned - the same
        // point in its startup, over the same carriers' own signals.
        if (lower.contains("running as client (socks5 on") || lower.contains("running as client (stream mux over")) {
            state.startupEmitted = true
            if (transport == "boards" || transport == "avito" || transport == "telemost" ||
                transport in OpenFluxConfig.SCRIPT_TRANSPORTS
            ) {
                if (CoreServiceState.status.value !is CoreStatus.Connected && canUpdateConnectingStatus()) {
                    markConnecting()
                }
            } else if (transport != "oneme" && transport != "cupsonline" &&
                CoreServiceState.status.value !is CoreStatus.Suppressed
            ) {
                CoreServiceState.setStatus(CoreStatus.Connected)
                ctx.updateNotification(ctx.getString(R.string.core_active))
            } else if (transport != "cupsonline" && canUpdateConnectingStatus()) {
                markConnecting()
            }
        }

        // NOTE: "[BATCH] decode error" (transport/batched.go's BatchedTransport, the --codec
        // batched layer) was tried as a fast-fail signal for a client/exit-node --codec mismatch
        // here, but turned out unreliable specifically for vyandex: that transport has its own,
        // older internal batching (transport/yandex/vyandex.go's own decodeBatch, predating the
        // shared --codec layer) with a fallback that can hand a stray leftover fragment up to the
        // outer BatchedTransport as if it were a whole frame - triggering this same log line on a
        // perfectly healthy, already-transmitting session (observed: real traffic flowing per
        // [VOLGA-STATS] for several seconds, then one single-byte fragment tripped it and killed
        // the tunnel). Since that fallback can produce any of decodeBatch's error variants
        // (not just this one), there's no substring here that's safe to treat as fatal - removed.

        // 4. Yandex.Docs transport (--debug required, see buildCommand): fetchDocInfo/WebSocket
        // dial/read failures inside transport/yandex.go's connectToDoc() are the only signal this
        // transport ever gives - there's no log line for success, and MaxReconnectAttempts is
        // effectively infinite (999999, no delay) with no "giving up" message either. A "Read
        // error" here is routine - the doc's WebSocket session gets recycled periodically (e.g.
        // "close 1005 (no status)") and connectToDoc() reconnects transparently, traffic keeps
        // flowing right through it - so this must NOT touch CoreStatus below the threshold: since
        // there is no "reconnected" line to ever bring it back from Connecting, doing so would
        // leave the status stuck on Connecting forever after the very first routine reconnect.
        // Only once repeated failures pile up within the window (a genuinely dead doc link, not a
        // routine recycle) do we intervene, forcing a real process restart (fresh CoreService
        // backoff, fresh attempt=0 on relaunch).
        if (transport != "oneme" && lower.contains("[ydocs] websocket connected")) {
            state.yandexConnectedAt = android.os.SystemClock.elapsedRealtime()
            connectedAfterCheck(state, ctx)
        }
        // Start()'s own line is gone in Session mode; the relay pool starts after the auth in both.
        if (transport == "vyandex" && (
                    lower.contains("[volga] transport started") ||
                            lower.contains("[volga] relay pool started")
                    )
        ) {
            connectedAfterCheck(state, ctx)
        }

        if (transport != "oneme" && (
                    lower.contains("[ydocs] fetchdocinfo failed") ||
                            lower.contains("[ydocs] websocket dial failed") ||
                            lower.contains("[ydocs] read error")
                    )
        ) {
            // Check real device connectivity before burning through the failure counter above -
            // if the phone has no network at all, this is not "the doc link is dead", it's just
            // offline, and isNetworkMissingAndHandled() already flips CoreStatus to
            // WaitingForNetwork itself (see TurnableKernel for the same pattern). Otherwise the
            // outer CoreService watchdog loop would eventually reach the same conclusion on its
            // own (it re-checks network state once this process exits either way), but only after
            // the full ~90s threshold window above has already elapsed for nothing.
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            // The server recycles a healthy session's WebSocket every ~65-85s ("close 1005") and
            // connectToDoc() reconnects within seconds. Those gaps are shorter than the counter's
            // window, so counting them would never let it reset and the Nth routine recycle would
            // wrongly kill a working tunnel. yandex.go itself treats a session that lasted more
            // than 15s as healthy (attempt reset) - do the same: only a connection that dropped
            // quickly, or a failed fetch/dial, counts as a failure.
            val healthySessionEnded = lower.contains("[ydocs] read error") &&
                    state.yandexConnectedAt != 0L &&
                    android.os.SystemClock.elapsedRealtime() - state.yandexConnectedAt > YANDEX_HEALTHY_SESSION_MS
            if (healthySessionEnded) {
                state.openFluxYandexFailureCounter.reset()
            } else if (state.openFluxYandexFailureCounter.recordAndCheckThreshold()) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
                state.startupFailed = true
                return true
            }
            state.startupEmitted = true
        }

        // 4b. vyandex ("Volga") transport: Start() itself is synchronous (auth happens before
        // "Running as CLIENT" ever prints), so an auth failure is already caught by point 1
        // above via main.go's own "failed to start transport" fatal line - no heuristic needed
        // for that part, unlike classic Yandex. Once running, though, its WS listener reconnects
        // forever on its own with backoff, same silent-spin risk as classic Yandex's read-error
        // loop above. Since 0.1.0 every drop logs "[VOLGA] WS disconnected: <error type>" (was
        // "WS error: <error>"), including its own session rotation every 30 min and the forced
        // reconnect after a minute of unanswered traffic - one line each, far below the
        // counter's threshold, so only a real reconnect loop trips it.
        // A failed batch send is one too, but a burst of them counts once: the relay pool sends
        // in parallel, so one hiccup fails several batches at the same moment - six 429s within
        // 0.3s ended a working run (seen live). And not 429 at all: that's Yandex's rate limit,
        // the core sends on and the tunnel with it, a session that's alive.
        val volgaFailure = transport == "vyandex" && when {
            lower.contains("[volga] ws disconnected") -> true
            lower.contains("[volga] batch send failed") ->
                !lower.contains("status 429") && newVolgaBatchBurst(state)
            else -> false
        }
        if (volgaFailure) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            if (state.openFluxVolgaFailureCounter.recordAndCheckThreshold()) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
                state.startupFailed = true
                return true
            }
            state.startupEmitted = true
        }

        // 4c. Mail.ru Docs transport (transport/mailru/mailru.go, --debug required): same shape
        // as classic Yandex above - connect/read failures inside connectToDoc() are the only
        // signal, no definite "connected" line of its own beyond "Running as CLIENT" (point 3), and
        // it reconnects forever on its own with backoff - same silent-spin risk. Since 0.13.0 a
        // failed fetch or dial is one "connect failed: <error>" line (the fetchDocInfo/dial ones
        // are gone); a rotated-out carrier closing is "retired carrier closed", not a read error.
        if (transport == "mailru" && (
                    lower.contains("[m-docs] connect failed") ||
                            lower.contains("[m-docs] read error")
                    )
        ) {
            if (ctx.isNetworkMissingAndHandled()) {
                state.startupFailed = true
                return true
            }
            if (state.openFluxMailruFailureCounter.recordAndCheckThreshold()) {
                CoreServiceState.setStatus(CoreStatus.Error(line))
                ctx.updateNotification(ctx.getString(R.string.error_connecting))
                state.startupFailed = true
                return true
            }
            state.startupEmitted = true
        }

        // 5. MAX (oneme) transport call signaling (external/openflux transport/oneme/max_call.go,
        // always logged - not behind --debug). "] DC opened" is the actual data-channel-ready
        // signal (the point traffic can flow), not just "Running as CLIENT" above.
        if (transport == "oneme") {
            if (lower.contains("] dc opened")) {
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                    state.startupEmitted = true
                }
            } else if (lower.contains("signaling error") ||
                lower.contains("error creating pc") ||
                lower.contains("error creating dc") ||
                lower.contains("] dc is nil") ||
                lower.contains("receiver connection died")
            ) {
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Error(line))
                    ctx.updateNotification(ctx.getString(R.string.error_connecting))
                }
                state.startupFailed = true
                return true
            } else if (lower.contains("dial error") ||
                lower.contains("signaling disconnected") ||
                lower.contains("] ice error")
            ) {
                // Transient - max_call.go retries these on its own (e.g. "Reconnecting in 1s...").
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
                if (state.openFluxMaxFailureCounter.recordAndCheckThreshold()) {
                    CoreServiceState.setStatus(CoreStatus.Error(line))
                    ctx.updateNotification(ctx.getString(R.string.error_connecting))
                    state.startupFailed = true
                    return true
                }
                if (canUpdateConnectingStatus()) {
                    markConnecting()
                }
                state.startupEmitted = true
            } else if (lower.contains("accept-call sent") ||
                lower.contains("creating peerconnection") ||
                lower.contains("waiting for calls") ||
                lower.contains("incoming call!") ||
                lower.contains("] calling ") ||
                lower.contains("creating offer") ||
                lower.contains("*** connected! ***")
            ) {
                if (canUpdateConnectingStatus()) {
                    markConnecting()
                }
                state.startupEmitted = true
            }
        }

        // 6. cups.online transport (external/openflux transport/cupsonline/cupsonline.go). Room
        // joins happen synchronously inside Start() - a total failure there is 0h/6a above.
        // "[CUPS] transport started" is the definite success signal (at least one room entered),
        // taking over from "Running as CLIENT" at point 3, which this transport is excluded from.
        // Each room's WebSocket then reconnects on its own; after 5 failed connects in a row (or
        // the room page saying so) the room counts as closed and is only re-probed every 1-30 min.
        // Every such change logs "живых комнат N/M" - traffic keeps flowing while N > 0, so that's
        // the status. At 0 it goes to Connecting rather than an error: 5 failed connects can also
        // be a cups.online outage, and the watchdog's restart re-enters the rooms, where 0h/6a
        // tell a closed list from an unreachable one. A plain "[CUPS] ws error" is no signal of
        // its own any more - a single dying room logs 5 of them in seconds while the rest work.
        if (transport == "cupsonline") {
            val rooms = CUPS_ALIVE_ROOMS_REGEX.find(line)
            if (lower.contains("[cups] transport started")) {
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                }
                state.startupEmitted = true
            } else if (rooms != null) {
                if (rooms.groupValues[1] != "0") {
                    if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                        CoreServiceState.setStatus(CoreStatus.Connected)
                        ctx.updateNotification(ctx.getString(R.string.core_active))
                    }
                } else {
                    if (ctx.isNetworkMissingAndHandled()) {
                        state.startupFailed = true
                        return true
                    }
                    ctx.setLastFailureReason(ctx.getString(R.string.error_openflux_cups_rooms_unreachable))
                    if (canUpdateConnectingStatus()) markConnecting()
                }
            } else if (lower.contains("[cups] ws error")) {
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
            }
        }

        // 7. Yandex Boards transport (transport/yandex/boards.go, --debug required). Auth runs
        // synchronously in Start() (failures trip point 1 / 0g via main.go's "Failed to start
        // transport"), then the WebSocket connects in the background: "[BOARDS] handshake done"
        // is the definite ready signal, and "[BOARDS] ws error" is its reconnect loop's only
        // failure signal, retried forever with backoff. Yandex recycles a healthy board socket
        // every ~20-30s ("close 1005") and it's back within a second or two, so a session that
        // lasted past the same 15s "healthy" cutoff as point 4 is a routine recycle: the counter
        // resets and the status is left alone (showing Connecting for each one just made it flap
        // twice a minute). Only a drop that came quickly, or a dial that never got a session up,
        // counts towards the failure threshold and shows as Connecting until the next handshake.
        if (transport == "boards") {
            if (lower.contains("[boards] handshake done")) {
                state.boardsConnectedAt = android.os.SystemClock.elapsedRealtime()
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                }
                state.startupEmitted = true
            } else if (lower.contains("[boards] ws error")) {
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
                val healthySessionEnded = state.boardsConnectedAt != 0L &&
                        android.os.SystemClock.elapsedRealtime() - state.boardsConnectedAt > YANDEX_HEALTHY_SESSION_MS
                state.boardsConnectedAt = 0L
                if (healthySessionEnded) {
                    state.openFluxBoardsFailureCounter.reset()
                } else {
                    if (state.openFluxBoardsFailureCounter.recordAndCheckThreshold()) {
                        CoreServiceState.setStatus(CoreStatus.Error(line))
                        ctx.updateNotification(ctx.getString(R.string.error_connecting))
                        state.startupFailed = true
                        return true
                    }
                    if (CoreServiceState.status.value is CoreStatus.Connected) {
                        markConnecting()
                    }
                }
                state.startupEmitted = true
            }
        }

        // 8. Telemost (transport/yandex/telemost*.go): Start() only joins the conference, so
        // "Running as CLIENT" (point 3) leaves it Connecting. The definite signal is a lane of
        // ours pairing with one of the exit's ("[Telemost] lane N -> watching <peer>", Infof) - the
        // exit's participants are there and its video is what this lane now reads. A WebSocket
        // drop reconnects on its own; offline is the only thing worth reacting to, the
        // connecting watchdog covers an exit that never shows up.
        if (transport == "telemost") {
            if (lower.contains("[telemost] lane ") && lower.contains(" -> watching ")) {
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                }
                state.startupEmitted = true
            } else if (lower.contains("[telemost] ws dial failed") || lower.contains("[telemost] read error")) {
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
            }
        }

        // 9. Avito (transport/avito/avito.go). Start() only splits the room list into send and
        // receive rooms and launches a WebSocket per room, so its own "[AVITO] transport started"
        // says nothing yet. Each room logs "WS ready: <id>" once subscribed and "ws error (<id>)"
        // when it drops, then redials on its own forever (100ms backoff growing to 10s). Rooms
        // are tracked by those lines: any one up means the link is (the striped link spreads
        // over whichever are alive), none means Connecting until one is back. Rooms that never
        // come up are left to the connecting watchdog, like Telemost.
        if (transport == "avito") {
            val ready = AVITO_READY_REGEX.find(line)
            val dropped = if (ready == null) AVITO_WS_ERROR_REGEX.find(line) else null
            if (ready != null) {
                state.avitoReadyRooms.add(ready.groupValues[1])
                if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                    CoreServiceState.setStatus(CoreStatus.Connected)
                    ctx.updateNotification(ctx.getString(R.string.core_active))
                }
                state.startupEmitted = true
            } else if (dropped != null) {
                if (ctx.isNetworkMissingAndHandled()) {
                    state.startupFailed = true
                    return true
                }
                state.avitoReadyRooms.remove(dropped.groupValues[1])
                if (state.avitoReadyRooms.isEmpty()) {
                    ctx.setLastFailureReason(ctx.getString(R.string.error_openflux_avito_rooms_unreachable))
                    if (canUpdateConnectingStatus()) markConnecting()
                }
                state.startupEmitted = true
            }
        }

        // 10. JS transports (transport/script/host.go): the script's own setState is the only
        // word on its link, logged as "[SCRIPT:<name>] state=<state> err=...". "connected" is up;
        // "connecting"/"reconnecting" is its own retry loop at work; "dead" is a script giving up
        // for good (the board's page has no board, no link at all) - nothing a restart changes.
        if (transport in OpenFluxConfig.SCRIPT_TRANSPORTS && lower.contains("[script:")) {
            when {
                lower.contains("] state=connected") -> {
                    if (CoreServiceState.status.value !is CoreStatus.Suppressed) {
                        CoreServiceState.setStatus(CoreStatus.Connected)
                        ctx.updateNotification(ctx.getString(R.string.core_active))
                    }
                    state.startupEmitted = true
                }

                lower.contains("] state=reconnecting") -> {
                    if (ctx.isNetworkMissingAndHandled()) {
                        state.startupFailed = true
                        return true
                    }
                    if (CoreServiceState.status.value is CoreStatus.Connected) markConnecting()
                }

                lower.contains("] state=dead") ->
                    return failFast(ctx.getString(R.string.error_openflux_board_unavailable), state, ctx)
            }
        }

        return false
    }
}
