package com.wireturn.app.kernel

import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.vkSignInNeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class TurnCredsServiceTest {

    @Test
    fun answer_givesEachCallsCredentials_andExpiresBeforeTheFirstOne() {
        val now = System.currentTimeMillis() / 1000
        val fetched = TurnCredsService.parse(
            """{"version": 1, "generated_at": $now, "hashes": {
                "callA": {"code": "callA", "u": "${now + 3600}:1", "p": "pa", "urls": ["turn:1.2.3.4:19302"], "exp": ${now + 3600}},
                "callB": {"code": "callB", "u": "${now + 7200}:2", "p": "pb", "urls": ["turn:5.6.7.8:19302", ""], "exp": ${now + 7200}},
                "noPass": {"u": "x", "p": "", "urls": ["turn:9.9.9.9:19302"]},
                "noUrls": {"u": "x", "p": "y", "urls": []}
            }}"""
        )
        assertEquals(listOf("callA", "callB"), fetched.byCall.keys.toList())
        assertEquals("pa", fetched.byCall.getValue("callA").password)
        assertEquals(listOf("turn:5.6.7.8:19302"), fetched.byCall.getValue("callB").urls)
        // The first expiry, less the margin.
        assertTrue(fetched.expiresAtMs <= (now + 3600) * 1000)
        assertTrue(fetched.expiresAtMs > (now + 3000) * 1000)
    }

    @Test
    fun credentialsExpiringWithinTheMargin_stillServeAWhile() {
        val now = System.currentTimeMillis()
        val fetched = TurnCredsService.parse(
            """{"hashes": {"c": {"u": "u", "p": "p", "urls": ["turn:1.2.3.4:19302"], "exp": ${now / 1000 + 120}}}}"""
        )
        assertTrue(fetched.usable(now))
        assertFalse(fetched.usable(now + 10 * 60_000L))
    }

    @Test
    fun aTokenHttpWouldRefuse_isDropped() {
        val base = profile("token")
        assertEquals("tps2.a.b", base.copy(credsToken = " tps2.a.b ").sanitize().credsToken)
        assertEquals("", base.copy(credsToken = "токен").sanitize().credsToken)
        assertEquals("", base.copy(credsToken = "a\u0000b").sanitize().credsToken)
    }

    @Test(expected = IOException::class)
    fun answerWithoutCalls_isAnError() {
        TurnCredsService.parse("""{"error": "unauthorized"}""")
    }

    private fun ctx(signedIn: Boolean) = object : KernelCommandContext {
        override val filesDir = File("build/tmp")
        override val nativeLibraryDir = "/lib"
        override val vkCookies = if (signedIn) "remixsid=x" else ""
    }
    private val ctx = ctx(signedIn = true)

    // Nothing listens there: refused at once.
    private fun profile(path: String) = QwdttConfig(
        peer = "203.0.113.10:56000",
        password = "secret",
        credsUrl = "https://127.0.0.1:1/$path",
        credsToken = "t"
    )

    @Test
    fun credsServiceProfile_needsNoCallIdsOrSignIn() {
        val profile = profile("a")
        assertTrue(profile.isValid())
        assertFalse(profile.copy(credsToken = "").isValid())
        // The default calls still go in - the fallback's.
        val cfg = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile), defaultVkCalls = "defaultCall")
        assertEquals("defaultCall", (cfg.withVkDefaults().kernelConfig as KernelConfig.Qwdtt).config.vkHashes)
        assertNull(cfg.vkSignInNeed(signedIn = false))
    }

    @Test
    fun unreachableService_joinsTheCallsAsTheVkAccount() = runBlocking {
        // In VK Teams too: the service gave the calls, not its guests.
        val cfg = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile("b").copy(vkHashes = "own", vkTeams = true)))
        val run = (QwdttKernel.prepare(ctx, cfg).kernelConfig as KernelConfig.Qwdtt).config
        assertEquals("own", run.vkHashes)
        assertTrue(run.vkAccount)
        assertTrue(run.accountMode())
        assertFalse(run.usesVkTeams())
        assertFalse(run.hasCredsService())
        assertTrue(QwdttKernel.initialStdin(ctx, cfg).isEmpty())
    }

    @Test
    fun unreachableService_withNoCallsToFallBackOn_isARetryableError() = runBlocking {
        val cfg = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile("c")))
        try {
            QwdttKernel.prepare(ctx, cfg)
            fail("expected KernelPrepareException")
        } catch (e: KernelPrepareException) {
            assertTrue(e.retryable)
        }
    }

    // The profile never asked for a VK sign-in: signed out, no fallback to end on "sign in".
    @Test
    fun unreachableService_signedOutOfVk_isARetryableError() = runBlocking {
        val cfg = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile("d").copy(vkHashes = "own")))
        try {
            QwdttKernel.prepare(ctx(signedIn = false), cfg)
            fail("expected KernelPrepareException")
        } catch (e: KernelPrepareException) {
            assertTrue(e.retryable)
        }
    }
}
