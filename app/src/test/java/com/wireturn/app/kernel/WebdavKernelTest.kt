package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.WebdavBackend
import com.wireturn.app.data.kernel.WebdavConfig
import com.wireturn.app.data.kernel.WebdavTuningPreset
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class WebdavKernelTest {

    private val dir = File("build/tmp/webdav-kernel-test").apply { mkdirs() }

    private val cmdCtx = object : KernelCommandContext {
        override val filesDir = dir
        override val nativeLibraryDir = "/lib"
    }

    private val logCtx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) = when (resId) {
            R.string.error_webdav_enc_mismatch -> "enc"
            R.string.error_webdav_server_unavailable -> "server"
            else -> ""
        }
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = NetworkQuality.FAST
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
    }

    private val base = WebdavConfig(webdav = "https://dav.example.com", login = "u", password = "p")

    private fun cfg(c: WebdavConfig) = ClientConfig(kernelConfig = KernelConfig.Webdav(c))

    private fun feed(c: WebdavConfig, state: BinaryOutputState, line: String) = runBlocking {
        WebdavKernel.parseLogLine(line, line.lowercase(), state, logCtx, cfg(c))
    }

    private fun yaml(c: WebdavConfig): String {
        WebdavKernel.buildCommand(cmdCtx, cfg(c))
        return File(dir, "webdav.yaml").readText()
    }

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

    @Test
    fun yaml_carries040sDefaults_andAUserAgentOnlyWhenSet() {
        val plain = yaml(base)
        assertTrue(plain.contains("  puts: 16"))
        assertTrue(plain.contains("  read-max: 16"))
        assertFalse(plain.contains("user-agent"))

        assertTrue(yaml(base.copy(userAgent = "rclone/v1.68.2")).contains("user-agent: \"rclone/v1.68.2\""))
        // The binary refuses control characters at startup.
        assertEquals("ab", base.copy(userAgent = "a\nb").fillDefaults().userAgent)
    }

    @Test
    fun presets_fillTheTuning_andANewProfileIsOnTheStandardOne() {
        assertEquals(WebdavTuningPreset.STANDARD, base.tuningPreset())
        // A profile saved on 0.3's defaults is left as it was: set by hand, as far as presets go.
        assertNull(base.copy(puts = "8", readMax = "8").tuningPreset())

        val throttled = base.copy(puts = "8").withPreset(WebdavTuningPreset.THROTTLED)
        assertEquals(WebdavTuningPreset.THROTTLED, throttled.tuningPreset())
        assertEquals("32", throttled.puts)
        assertEquals("65535", throttled.chunkSize)
        assertEquals("https://dav.example.com", throttled.webdav)
        // Every preset is told apart from the others.
        for (p in WebdavTuningPreset.entries) assertEquals(p, base.withPreset(p).tuningPreset())
    }

    @Test
    fun userAgent_travelsInTheLink() {
        val link = base.copy(userAgent = "rclone/v1.68.2", tlsChrome = false).toUri()
        val parsed = WebdavConfig.parse(link)!!
        assertEquals("rclone/v1.68.2", parsed.userAgent)
        assertFalse(parsed.tlsChrome)
    }

    @Test
    fun unpickedSessions_endTheRunOnlyOnceEachBackendHadItsTurn() {
        val line = "[s1] server has not picked up the session on backend dav.example.com within 45s — is the server running? Reconnecting"
        val two = base.copy(backends = listOf(WebdavBackend(url = "https://b.example.com", login = "u", password = "p")))
        CoreServiceState.setStatus(CoreStatus.Connecting)

        val state = BinaryOutputState()
        assertFalse(feed(two, state, line))
        // A session the server picks up starts the count over.
        feed(two, state, "[s2] server connected")
        CoreServiceState.setStatus(CoreStatus.Connecting)
        assertFalse(feed(two, state, line))
        assertTrue(feed(two, state, line))
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error("server"), CoreServiceState.status.value)
    }

    @Test
    fun encryptionMismatch_endsTheRun() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val state = BinaryOutputState()
        val line = "[s1] cannot decrypt down seq=0: cipher: message authentication failed — is -enc on, with the same WebDAV login and password, on both sides?"
        assertTrue(feed(base, state, line))
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error("enc"), CoreServiceState.status.value)
    }
}
