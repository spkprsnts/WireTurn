package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.VkCallJoinResult
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.data.vkSignInNeed
import org.junit.After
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

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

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
        // The default calls are its own mode's, for when the service can't be reached.
        val cfg = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile), defaultVkCalls = "defaultCall")
        assertEquals("defaultCall", (cfg.withVkDefaults().kernelConfig as KernelConfig.Qwdtt).config.vkHashes)
        val teams = cfg.copy(kernelConfig = KernelConfig.Qwdtt(profile.withVkMode(VkMode.TEAMS)))
        assertEquals("", (teams.withVkDefaults().kernelConfig as KernelConfig.Qwdtt).config.vkHashes)
        assertNull(cfg.vkSignInNeed(signedIn = false))
    }

    private suspend fun unreachable(profile: QwdttConfig, signedIn: Boolean = true): QwdttConfig =
        (QwdttKernel.prepare(ctx(signedIn), ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile)))
            .kernelConfig as KernelConfig.Qwdtt).config

    private suspend fun assertNoRun(profile: QwdttConfig, signedIn: Boolean = true) {
        try {
            unreachable(profile, signedIn)
            fail("ran without the service")
        } catch (e: KernelPrepareException) {
            assertTrue(e.retryable)
        }
    }

    // Unreachable at a start: the profile's own mode, as if it had no service.
    @Test
    fun unreachableService_vkTeamsProfile_runsItsGuests() = runBlocking {
        for (signedIn in listOf(true, false)) {
            val run = unreachable(profile("b").withVkMode(VkMode.TEAMS), signedIn)
            assertFalse(run.hasCredsService())
            assertTrue(run.usesVkTeams())
            assertTrue(QwdttKernel.initialStdin(ctx, ClientConfig(kernelConfig = KernelConfig.Qwdtt(run))).isEmpty())
            val cmd = QwdttKernel.buildCommand(ctx, ClientConfig(kernelConfig = KernelConfig.Qwdtt(run)))
            assertEquals("teams", cmd[cmd.indexOf("-vk-auth") + 1])
        }
    }

    @Test
    fun unreachableService_anonymousProfile_joinsItsCalls() = runBlocking {
        val run = unreachable(profile("c").withVkMode(VkMode.ANONYMOUS).copy(vkHashes = "own"), signedIn = false)
        assertFalse(run.hasCredsService())
        assertFalse(run.accountMode())
        assertEquals("own", run.vkHashes)
        val cmd = QwdttKernel.buildCommand(ctx, ClientConfig(kernelConfig = KernelConfig.Qwdtt(run)))
        assertEquals("own", cmd[cmd.indexOf("-vk") + 1])
        assertFalse("-vk-auth" in cmd)
    }

    @Test
    fun unreachableService_accountProfile_needsTheSignIn() = runBlocking {
        val profile = profile("d").withVkMode(VkMode.ACCOUNT).copy(vkHashes = "own")
        val run = unreachable(profile, signedIn = true)
        assertFalse(run.hasCredsService())
        assertTrue(run.joinsAsVkAccount())
        assertEquals("own", run.vkHashes)
        assertNoRun(profile, signedIn = false)
    }

    @Test
    fun unreachableService_withoutCalls_isAnError() = runBlocking {
        assertNoRun(profile("e").withVkMode(VkMode.ANONYMOUS))
    }

    private class RenewalCtx(override val vkSignedIn: Boolean) : KernelLogContext {
        val written = mutableListOf<String>()
        val joined = mutableListOf<String>()
        override fun getString(resId: Int, vararg args: Any) = ""
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
        override fun writeToKernel(line: String) { written += line }
        override fun joinVkCall(link: String, token: String?, onResult: (VkCallJoinResult) -> Unit) {
            joined += link
        }
    }

    private fun renew(profile: QwdttConfig, logCtx: RenewalCtx, state: BinaryOutputState): Boolean = runBlocking {
        val run = ClientConfig(kernelConfig = KernelConfig.Qwdtt(profile.copy(vkHashes = "call1")))
        QwdttKernel.parseLogLine("VK_AUTH_REQUIRED|call1", "vk_auth_required|call1", state, logCtx, run)
        QwdttKernel.parseLogLine("[СТАТИСТИКА] Активных: 1", "[статистика] активных: 1", state, logCtx, run)
    }

    // Unreachable mid-run: the profile's own mode - a restart into it (prepare), or the VK account
    // joined in place, the run kept.
    @Test
    fun unreachableOnARenewal_restartsIntoTheOwnMode() {
        for (mode in listOf(VkMode.TEAMS, VkMode.ANONYMOUS, VkMode.ACCOUNT)) {
            val logCtx = RenewalCtx(vkSignedIn = mode != VkMode.ACCOUNT)
            val state = BinaryOutputState()
            assertTrue(renew(profile("f-$mode").withVkMode(mode), logCtx, state))
            assertTrue(state.credsServiceRestart)
            assertFalse(state.startupFailed)
            assertEquals(listOf("TURN_CREDS|error:cancelled"), logCtx.written)
            assertTrue(logCtx.joined.isEmpty())
        }
    }

    @Test
    fun unreachableOnARenewal_accountMode_joinsInPlace() {
        val logCtx = RenewalCtx(vkSignedIn = true)
        val state = BinaryOutputState()
        assertFalse(renew(profile("g").withVkMode(VkMode.ACCOUNT), logCtx, state))
        assertFalse(state.credsServiceRestart)
        assertEquals(listOf("call1"), logCtx.joined)
    }
}
