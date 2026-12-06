package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.OpenFluxConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpenFluxKernelTest {

    private val ctx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) = ""
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
    }

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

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
}
