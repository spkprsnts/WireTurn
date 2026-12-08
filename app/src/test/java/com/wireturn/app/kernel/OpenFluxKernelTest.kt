package com.wireturn.app.kernel

import com.google.gson.JsonParser
import com.wireturn.app.CaptchaSession
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.LogLevel
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.data.kernel.OpenFluxCookieStore
import com.wireturn.app.data.kernel.OpenFluxScripts
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpenFluxKernelTest {

    private var minRestartDelay = 0L
    private var retriedFailedStart = false

    private val ctx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) =
            if (resId == R.string.error_openflux_yandex_captcha) "captcha" else ""
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
        override fun setMinRestartDelay(delayMs: Long) {
            minRestartDelay = delayMs
        }
        override fun retryFailedStart() {
            retriedFailedStart = true
        }
    }

    private val dir = java.io.File("build/tmp/openflux-kernel-test").apply { mkdirs() }

    private val doc = "https://docs.yandex.ru/docs/view?url=ya-disk-public%3A%2F%2Fabc"

    @After
    fun tearDown() {
        CoreServiceState.setCaptchaSession(null)
        CoreServiceState.setStatus(CoreStatus.Idle)
    }

    private fun feedCfg(o: OpenFluxConfig, vararg lines: String): BinaryOutputState = runBlocking {
        val cfg = ClientConfig(kernelConfig = KernelConfig.OpenFlux(o))
        val state = BinaryOutputState()
        for (line in lines) {
            if (OpenFluxKernel.parseLogLine(line, line.lowercase(), state, ctx, cfg)) break
        }
        state
    }

    // yandex.go waits for the cookies, asking every 30s: one check for the user, not one a line.
    @Test
    fun yandexCaptcha_asksForTheCheck_andKeepsTheRun() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val line = "[YDOCS] fetchDocInfo needs external help: yandex docs: captcha required"
        val state = feedCfg(OpenFluxConfig(transport = "yandex", url = doc), line)
        val session = CoreServiceState.captchaSession.value
        assertNotNull(session)
        assertEquals(doc, session!!.url)
        assertEquals("yandex", session.yandexCheckTransport)
        assertEquals(CoreStatus.CaptchaRequired(session), CoreServiceState.status.value)
        assertFalse(state.startupFailed)

        feedCfg(OpenFluxConfig(transport = "yandex", url = doc), line)
        assertEquals(session.sessionId, CoreServiceState.captchaSession.value?.sessionId)

        // Passed: back to Connecting, and the carrier's WebSocket coming up is the way back.
        CoreServiceState.setCaptchaSession(null)
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
        runBlocking {
            val l = "[YDOCS] WebSocket connected to docs.yandex.ru"
            OpenFluxKernel.parseLogLine(l, l.lowercase(), state, ctx, ClientConfig(kernelConfig = KernelConfig.OpenFlux(OpenFluxConfig(transport = "yandex", url = doc))))
        }
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }

    // vyandex without a key: Yandex didn't take the core's PoW answer and Start() failed (seen
    // live) - the check is asked for, and the run retried after it even without the eternal
    // watchdog, or the stopped session would close the check with it.
    @Test
    fun vyandexPowRejected_asksForTheCheck_andRetriesTheStart() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val state = feedCfg(
            OpenFluxConfig(transport = "vyandex", url = doc),
            "main.go:1192: Failed to start transport: auth: captcha solve: captcha POST unexpected status 403"
        )
        assertEquals("vyandex", CoreServiceState.captchaSession.value?.yandexCheckTransport)
        assertTrue(state.startupFailed)
        assertTrue(retriedFailedStart)
        assertEquals(60_000L, minRestartDelay)
        // The solver's own progress isn't one.
        CoreServiceState.setCaptchaSession(null)
        feedCfg(OpenFluxConfig(transport = "vyandex", url = doc), "[CAPTCHA] solve start: url=https://disk.yandex.ru")
        assertNull(CoreServiceState.captchaSession.value)
    }

    // A check asked for again just before the core took the last one's cookies: the carrier
    // coming up ends it, or a blank dialog stays over the tunnel.
    @Test
    fun vyandexCarrierUp_endsACheckStillUp() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val state = feedCfg(
            OpenFluxConfig(transport = "vyandex", url = doc),
            "[SESSION] transport \"vyandex\" start retry #2: auth: yandex docs: captcha required"
        )
        assertNotNull(CoreServiceState.captchaSession.value)
        runBlocking {
            val l = "[VOLGA] relay pool started: 2000 workers, batch=20 timeout=2ms"
            OpenFluxKernel.parseLogLine(l, l.lowercase(), state, ctx, ClientConfig(kernelConfig = KernelConfig.OpenFlux(OpenFluxConfig(transport = "vyandex", url = doc))))
        }
        assertNull(CoreServiceState.captchaSession.value)
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }

    // The relay pool sends in parallel: six 429s within 0.3s ended a working run (seen live).
    @Test
    fun volgaBatchFailures_countOncePerBurst_andNotForTheRateLimit() {
        CoreServiceState.setStatus(CoreStatus.Connected)
        val o = OpenFluxConfig(transport = "vyandex", url = doc)
        assertFalse(feedCfg(o, *Array(12) { "[VOLGA] batch send failed: status 429" }).startupFailed)
        val failed = "[VOLGA] batch send failed: Post \"https://docs.yandex.ru/x\": EOF"
        assertFalse(feedCfg(o, *Array(12) { failed }).startupFailed)

        // Batches failing on and on still end it, a burst every few seconds.
        val cfg = ClientConfig(kernelConfig = KernelConfig.OpenFlux(o))
        val state = BinaryOutputState()
        runBlocking {
            repeat(6) {
                org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(6))
                OpenFluxKernel.parseLogLine(failed, failed.lowercase(), state, ctx, cfg)
            }
        }
        assertTrue(state.startupFailed)
    }

    // A check whose page settled without a pass held off every check after it (seen live, after a
    // network change): the core asking on a while later gets a new one.
    @Test
    fun unpassedCheck_givesWayToTheNextAsk() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val o = OpenFluxConfig(transport = "yandex", url = doc)
        val line = "[YDOCS] fetchDocInfo needs external help: yandex docs: captcha required"
        feedCfg(o, line)
        val first = CoreServiceState.captchaSession.value!!
        OpenFluxChecks.submit(dir, first, emptyMap(), passed = false)
        assertEquals(first, CoreServiceState.captchaSession.value)

        // Not before the core had the time to try what it gave.
        feedCfg(o, line)
        assertEquals(first.sessionId, CoreServiceState.captchaSession.value?.sessionId)

        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(35))
        feedCfg(o, line)
        val next = CoreServiceState.captchaSession.value
        assertNotNull(next)
        assertTrue(next!!.sessionId != first.sessionId)

        // One still being passed stays.
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(35))
        feedCfg(o, line)
        assertEquals(next.sessionId, CoreServiceState.captchaSession.value?.sessionId)
    }

    // vyandex without a key fails Start() with it: the check stays for the next start.
    @Test
    fun vyandexCaptcha_onAStartThatFailed_endsTheRun_butKeepsTheCheck() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val state = feedCfg(
            OpenFluxConfig(transport = "vyandex", url = doc),
            "main.go:1192: Failed to start transport: auth: yandex docs: captcha required"
        )
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error("captcha"), CoreServiceState.status.value)
        assertEquals("vyandex", CoreServiceState.captchaSession.value?.yandexCheckTransport)
        assertTrue(minRestartDelay >= 60_000L)
    }

    @Test
    fun ipcSocket_onlyForTheCarriersWithACheck() {
        val cmdCtx = object : KernelCommandContext {
            override val filesDir = dir
            override val nativeLibraryDir = "/lib"
            override val runSocket = "wireturn_run_1"
        }
        fun args(o: OpenFluxConfig) =
            OpenFluxKernel.buildCommand(cmdCtx, ClientConfig(kernelConfig = KernelConfig.OpenFlux(o)))

        val yandex = args(OpenFluxConfig(transport = "yandex", url = doc))
        assertEquals("@wireturn_run_1", yandex[yandex.indexOf("--ipc-socket") + 1])
        assertFalse("--ipc-socket" in args(OpenFluxConfig(transport = "cupsonline", url = doc)))
    }

    // No core to take them: they wait in its store, under the --url as given.
    @Test
    fun passedCheck_withNoCoreUp_goesIntoTheStore() {
        val store = OpenFluxCookieStore.file(dir, "vyandex")
        store.writeText("""{"$doc":{"yandexuid":"1","old":"x"},"other":{"a":"b"}}""")
        val session = CaptchaSession(doc, 42L, yandexCheckTransport = "vyandex")
        CoreServiceState.setCaptchaSession(session)

        OpenFluxChecks.submit(dir, session, mapOf("spravka" to "s", "yandexuid" to "2"))

        assertNull(CoreServiceState.captchaSession.value)
        val saved = JsonParser.parseString(store.readText()).asJsonObject
        val jar = saved.getAsJsonObject(doc)
        assertEquals("s", jar.get("spravka").asString)
        assertEquals("2", jar.get("yandexuid").asString)
        assertEquals("x", jar.get("old").asString)
        assertEquals("b", saved.getAsJsonObject("other").get("a").asString)
    }

    private fun importLink(json: String) = "openflux://import?data=" +
        android.util.Base64.encodeToString(
            json.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
        )

    // wlruscfd/openflux-server's panel links: the document is in the link, the key token stays out.
    @Test
    fun importLink_isThePlainCarrierOnItsDocument() {
        val board = "https://boards.yandex.ru/whiteboard?hash=abc"
        val link = importLink(
            """{"control_url":"https://203.0.113.1:8443","doc_url":"$board","key_token":"key_x","mode":"key","name":"tg-1-boards","transport":"boards"}"""
        )
        val cfg = OpenFluxConfig.parse(link)!!
        assertEquals("boards", cfg.transport)
        assertEquals(board, cfg.url)
        assertEquals("", cfg.encryptionKey)
        assertEquals("tg-1-boards", OpenFluxKernel.displayNameFromUri(link))

        assertEquals("vyandex", OpenFluxConfig.parse(importLink("""{"doc_url":"$doc","transport":"volga"}"""))!!.transport)
        // That fork's app ignores the flag on boards, as here.
        assertNotNull(OpenFluxConfig.parse(importLink("""{"doc_url":"$board","transport":"boards","e2e_encryption":true}""")))
    }

    @Test
    fun importLink_withItsOwnEncryption_orNoDocument_isTurnedAway() {
        assertNull(OpenFluxConfig.parse(importLink("""{"doc_url":"$doc","transport":"yandex","e2e_encryption":true}""")))
        assertNull(OpenFluxConfig.parse(importLink("""{"doc_url":"","mode":"key","key_token":"key_x"}""")))
        assertNull(OpenFluxConfig.parse(importLink("""{"doc_url":"$doc","transport":"mts"}""")))
        assertNull(OpenFluxConfig.parse(importLink("""{"transport":"max","max_token":"t"}""")))
    }

    @Test
    fun ipcFrame_isTheCoresFraming() {
        val frame = OpenFluxIpc.frame(OpenFluxIpc.COOKIES_OFFER, "{}")
        assertEquals(listOf<Byte>(0, 0, 0, 3, 2, '{'.code.toByte(), '}'.code.toByte()), frame.toList())
    }

    // OpenFluxTeam 0.18's KDFContexts: the document URL, or the placeholder where it can't name
    // the channel - and a blank field shares what the core derives, as its own share.Make does.
    @Test
    fun blankContext_isTheCoresRule_andGoesIntoTheLink() {
        val doc = "https://disk.yandex.ru/i/abc"
        assertEquals(doc, OpenFluxConfig(transport = "yandex", url = doc).derivedContext)
        for (t in listOf("cupsonline", "avito", "oneme")) {
            assertEquals(OpenFluxConfig.CONTEXT_PLACEHOLDER, OpenFluxConfig(transport = t, url = doc).derivedContext)
        }
        assertEquals(OpenFluxConfig.CONTEXT_PLACEHOLDER, OpenFluxConfig(transport = "mailru").derivedContext)

        val shared = OpenFluxConfig(transport = "yandex", url = doc, encryptionKey = "k".repeat(16)).toUri()
        assertEquals(doc, OpenFluxConfig.parse(shared)!!.sessionContext)
    }

    private fun feed(transport: String, vararg lines: String) = runBlocking {
        val cfg = ClientConfig(kernelConfig = KernelConfig.OpenFlux(OpenFluxConfig(transport = transport)))
        val state = BinaryOutputState()
        for (line in lines) OpenFluxKernel.parseLogLine(line, line.lowercase(), state, ctx, cfg)
    }

    @Test
    fun telemost_staysConnectedWhenLanesPairBeforeTheSocksListener() {
        // WireTurn#53: the exit already sits in the conference, so a lane pairs during the
        // Session handshake's wait - before "Running as CLIENT".
        CoreServiceState.setStatus(CoreStatus.Connecting)
        feed(
            "telemost",
            "[Telemost] lane 0 -> watching \"peer\"",
            "main.go:1429: Running as CLIENT (SOCKS5 on 127.0.0.1:2081, legacy gVisor path)"
        )
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }

    @Test
    fun telemost_connectsOnlyOnceALanePairs() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        feed("telemost", "main.go:1429: Running as CLIENT (SOCKS5 on 127.0.0.1:2081, legacy gVisor path)")
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
        feed("telemost", "[Telemost] lane 0 -> watching \"peer\"")
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }

    private val board = "https://my.mts-link.ru/j/123/456/board"

    private fun scriptCtx(assets: Map<String, ByteArray>) = object : KernelCommandContext {
        override val filesDir = dir
        override val nativeLibraryDir = "/lib"
        override fun openAsset(path: String) = assets[path]?.inputStream()
    }

    // The core has these only as signed JS packages: --transport script, the package the app put
    // in place, the key it's signed with, and the board as --url.
    @Test
    fun scriptTransport_runsItsPackage_withTheBoardAndKey() {
        val o = OpenFluxConfig(transport = "mtslink", url = board, encryptionKey = "k".repeat(16))
        val args = OpenFluxKernel.buildCommand(scriptCtx(emptyMap()), ClientConfig(kernelConfig = KernelConfig.OpenFlux(o)))
        fun arg(flag: String) = args[args.indexOf(flag) + 1]
        assertEquals("script", arg("--transport"))
        assertEquals(OpenFluxScripts.file(dir, "mtslink").absolutePath, arg("--script-path"))
        assertEquals(OpenFluxScripts.SIGNING_KEY, arg("--script-pubkey"))
        assertEquals("mtslink", arg("--script-name"))
        assertEquals(board, arg("--url"))
        assertTrue("--encryption-key-file" in args)
    }

    @Test
    fun scriptPackage_isPutInPlaceOnce_andAMissingOneFailsTheRun() {
        val bytes = byteArrayOf(1, 2, 3)
        val ctx = scriptCtx(mapOf("openflux/scripts/bitrix.flux" to bytes))
        val file = OpenFluxScripts.install(ctx, "bitrix")!!
        assertTrue(file.readBytes().contentEquals(bytes))
        val written = file.lastModified()
        file.setLastModified(written - 10_000)
        OpenFluxScripts.install(ctx, "bitrix")
        assertEquals(written - 10_000, file.lastModified())

        val cfg = ClientConfig(kernelConfig = KernelConfig.OpenFlux(OpenFluxConfig(transport = "mtslink", url = board)))
        val failure = runCatching { runBlocking { OpenFluxKernel.prepare(ctx, cfg) } }.exceptionOrNull()
        assertEquals(R.string.error_openflux_script_missing, (failure as KernelPrepareException).messageRes)
    }

    // The script's own setState is the only word on its link.
    @Test
    fun scriptState_drivesTheStatus() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        feed("mtslink", "main.go:1476: Running as CLIENT (SOCKS5 on 127.0.0.1:2081, legacy gVisor path)")
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
        feed("mtslink", "2026/12/06 18:00:00.000000 [SCRIPT:mtslink] state=connected err=\"\"")
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
        feed("mtslink", "2026/12/06 18:00:09.000000 [SCRIPT:mtslink] state=reconnecting err=\"ws closed\"")
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)

        val cfg = ClientConfig(kernelConfig = KernelConfig.OpenFlux(OpenFluxConfig(transport = "mtslink")))
        val state = BinaryOutputState()
        val line = "[SCRIPT:mtslink] state=dead err=\"no board URL provided\""
        assertTrue(runBlocking { OpenFluxKernel.parseLogLine(line, line.lowercase(), state, ctx, cfg) })
        assertTrue(state.startupFailed)
    }

    // MTS-Link's script dumps what it read off the board's page, tokens and all (seen live).
    @Test
    fun scriptConsole_secretsAreMasked_inTheLogOnly() {
        val k = OpenFluxKernel
        assertEquals(
            "2026/12/06 18:25:21 [MTS] connecting to: wss://wsboard.mts-link.ru/boards/ws/1?clientUID=***&locale=en",
            k.redactLogLine("2026/12/06 18:25:21 [MTS] connecting to: wss://wsboard.mts-link.ru/boards/ws/1?clientUID=c0ffee12&locale=en")
        )
        assertEquals("  \"jwt\": ***,", k.redactLogLine("  \"jwt\": \"eyJhbGciOi.x.y\","))
        assertEquals("  \"boardAccessToken\": ***,", k.redactLogLine("  \"boardAccessToken\": \"\","))
        assertEquals("  \"accountName\": ***,", k.redactLogLine("  \"accountName\": \"Some One\","))
        assertEquals("  \"temporary\": true,", k.redactLogLine("  \"temporary\": true,"))
        assertEquals("[MTS] got sessionUID: ***", k.redactLogLine("[MTS] got sessionUID: 11e8796c-d0a6"))
        assertEquals("{login:*** email=***}", k.redactLogLine("{login:ivanov email=a@b.ru}"))
        assertEquals("[MTS] owner login: ***", k.redactLogLine("[MTS] owner login: someone@example.com"))
        assertEquals("[MTS] account: ***", k.redactLogLine("[MTS] account: 1234567"))
        // The core's own lines keep their words.
        listOf(
            "2026/12/06 18:08:59.651144 [SESSION] created side=EXIT local=3c8dbf0b params.caps=0x7",
            "2026/12/06 18:08:59.900104 [SCRIPT:bitrix] state=connecting err=\"\"",
            "main.go:1212: Authenticated peer: IPv4 TCP; UDP=true; ICMP errors=false; maximum packet=65000",
            "[MTS] token not found in HTML",
            "[MAILRU] failed to login: dial tcp: i/o timeout",
            "[YDOCS] account: not signed in"
        ).forEach { assertEquals(it, k.redactLogLine(it)) }
    }

    // The core quotes its KDF contexts - the document/board link by default (seen live).
    @Test
    fun kdfContexts_areMasked_butThePlaceholderAndTransportNamesStay() {
        val k = OpenFluxKernel
        assertEquals(
            "encrypted.go:335: [CRYPTO] no answer from the peer under KDF context \"***\" for 2s; trying \"http://#\"",
            k.redactLogLine("encrypted.go:335: [CRYPTO] no answer from the peer under KDF context \"https://pruffme.com/landing/u1/tmp2\" for 2s; trying \"http://#\"")
        )
        assertEquals(
            "encrypted.go:335: [CRYPTO] no answer from the peer under KDF context \"http://#\" for 2s; trying \"script\"",
            k.redactLogLine("encrypted.go:335: [CRYPTO] no answer from the peer under KDF context \"http://#\" for 2s; trying \"script\"")
        )
        assertEquals(
            "2026/12/06 18:37:41.813959 [KEY] context=\"***\" sha256=5f83eeb9 (MUST match on both peers; 2 alternates tried on mismatch)",
            k.redactLogLine("2026/12/06 18:37:41.813959 [KEY] context=\"https://disk.yandex.ru/i/abc\" sha256=5f83eeb9 (MUST match on both peers; 2 alternates tried on mismatch)")
        )
        assertEquals(
            "[KEYDUMP] digest side=EXIT context=\"***\" contextSHA256=5f83eeb9457dbadd",
            k.redactLogLine("[KEYDUMP] digest side=EXIT context=\"my \\\"own\\\" context\" contextSHA256=5f83eeb9457dbadd")
        )
        // A quoted error elsewhere keeps its text, "context deadline" and all.
        val err = "[SCRIPT:bitrix] state=reconnecting err=\"dial: context deadline exceeded\""
        assertEquals(err, k.redactLogLine(err))
    }

    @Test
    fun scriptConsole_andSendsAheadOfTheLink_areDebug() {
        val k = OpenFluxKernel
        assertEquals(LogLevel.DEBUG, k.logLevel("2026/12/06 18:25:21 [MTS] parsed binary JSON message: fast view"))
        assertEquals(LogLevel.DEBUG, k.logLevel("  \"wsDomain\": \"wss://wsboard.mts-link.ru/boards\","))
        assertEquals(LogLevel.DEBUG, k.logLevel("}"))
        assertEquals(LogLevel.ERROR, k.logLevel("2026/12/06 18:25:21 [BITRIX] ping error: closed"))
        // Not the script's: the deprecated-flag warnings before --debug, the core's banner.
        assertNull(k.logLevel("2026/12/06 18:08:59 warning: exit on l4 (gVisor)"))
        assertNull(k.logLevel("written by p1neappleXpress"))

        assertTrue(k.isNoise("2026/12/06 18:16:03.792000 [BATCH] send error (total=47): transport not connected"))
        assertTrue(k.isNoise("2026/12/06 18:16:03.792000 [CRYPTO] Send FAILED: transport not connected"))
        assertFalse(k.isNoise("2026/12/06 18:16:03.792000 [BATCH] send error (total=0): write: broken pipe"))
    }

    // No place in the core's link for a script transport: it goes out in the legacy format, with
    // the board as the context both ends derive.
    @Test
    fun scriptProfile_needsItsKey_andTravelsInTheLegacyLink() {
        val keyless = OpenFluxConfig(transport = "mtslink", url = board)
        assertFalse(keyless.isValid())
        assertEquals(
            R.string.error_openflux_script_key,
            ClientConfig(kernelConfig = KernelConfig.OpenFlux(keyless)).getValidationErrorResId()
        )

        val o = keyless.copy(encryptionKey = "k".repeat(16))
        assertTrue(o.isValid())
        val link = o.toUri("board")
        assertFalse(link.startsWith(OpenFluxConfig.V1_PREFIX))
        val back = OpenFluxConfig.parse(link)!!
        assertEquals("mtslink", back.transport)
        assertEquals(board, back.url)
        assertEquals(o.encryptionKey, back.encryptionKey)
        assertEquals(board, back.sessionContext)
        assertEquals(board, o.derivedContext)
    }
}
