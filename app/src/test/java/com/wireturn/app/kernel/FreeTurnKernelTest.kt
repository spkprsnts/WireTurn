package com.wireturn.app.kernel

import com.google.gson.JsonParser
import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.FreeTurnConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class FreeTurnKernelTest {

    private val dir: File = Files.createTempDirectory("freeturn").toFile()

    private fun ctx(cookies: String) = object : KernelCommandContext {
        override val filesDir = dir
        override val nativeLibraryDir = "/lib"
        override val vkCookies = cookies
        override val webUserAgent = "UA"
    }

    private val logCtx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) = "sign in"
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
    }

    @After
    fun tearDown() {
        CoreServiceState.setStatus(CoreStatus.Idle)
        dir.deleteRecursively()
    }

    private val vk = FreeTurnConfig(peer = "203.0.113.10:56000", links = "abc")

    private fun cfg(c: FreeTurnConfig) = ClientConfig(kernelConfig = KernelConfig.FreeTurn(c))

    private fun sessionCookies(file: File) =
        JsonParser.parseString(file.readText()).asJsonObject.get("cookies").asString

    @Test
    fun vk_getsTheWebViewsSessionAndNoCaptchaFlags() {
        val cmd = FreeTurnKernel.buildCommand(ctx("remixsid=1"), cfg(vk))
        val file = File(cmd[cmd.indexOf("-vk-cookies-file") + 1])
        val json = JsonParser.parseString(file.readText()).asJsonObject
        assertEquals("remixsid=1", json.get("cookies").asString)
        assertEquals("UA", json.get("ua").asString)
        assertFalse(cmd.any { it.contains("captcha") })

        val direct = FreeTurnKernel.buildCommand(ctx("remixsid=1"), cfg(vk.copy(provider = FreeTurnConfig.PROVIDER_DIRECT)))
        assertFalse("-vk-cookies-file" in direct)
    }

    @Test
    fun workspaceLinks_runAsAGuest_andAreNeverMixedWithVkOnes() {
        val ws = vk.copy(links = "https://calls.myteam.mail.ru/join/Code_1, https://CALLS.myteam.mail.ru/join/x")
        assertTrue(ws.usesWorkspace && ws.isValid())
        val cmd = FreeTurnKernel.buildCommand(ctx("remixsid=1"), cfg(ws))
        assertFalse("-vk-cookies-file" in cmd)
        assertEquals(ws.links, cmd[cmd.indexOf("-links") + 1])

        val mixed = vk.copy(links = "https://calls.myteam.mail.ru/join/Code_1,https://vk.com/call/join/abc")
        assertTrue(mixed.mixesLinkKinds)
        assertFalse(mixed.isValid())
        // Upstream's IsInvite wants https; anything else is a VK call ID to it.
        assertFalse(vk.copy(links = "http://calls.myteam.mail.ru/join/x").usesWorkspace)
        assertFalse(vk.copy(provider = FreeTurnConfig.PROVIDER_DIRECT, links = ws.links).usesWorkspace)
    }

    @Test
    fun workspaceCaptchaOrDeadLink_endsTheRun() = runBlocking {
        for (line in listOf(
            "VK WorkSpace: automatic CAPTCHA handler is unavailable",
            "[ERROR] fatal: VK WorkSpace: guest invitation rejected, status 404",
            "[ERROR] VK WorkSpace: invalid guest invite code"
        )) {
            CoreServiceState.setStatus(CoreStatus.Connecting)
            val state = BinaryOutputState()
            assertTrue(FreeTurnKernel.parseLogLine(line, line.lowercase(), state, logCtx, cfg(vk)))
            assertTrue(state.startupFailed)
            assertTrue(CoreServiceState.status.value is CoreStatus.Error)
        }
    }

    @Test
    fun session_keepsTheCoresRotatedCookiesUntilTheSignInChanges() {
        val file = FreeTurnKernel.prepareVkSession(dir, "remixsid=1", "UA")
        // The core rotates a cookie and writes it back.
        file.writeText("""{"cookies":"remixsid=2","ua":"UA"}""")
        assertEquals("remixsid=2", sessionCookies(FreeTurnKernel.prepareVkSession(dir, "remixsid=1", "UA")))
        // Another sign-in in the app: its session wins.
        assertEquals("remixsid=9", sessionCookies(FreeTurnKernel.prepareVkSession(dir, "remixsid=9", "UA")))
        // Signed out: no cookies, the core asks for them.
        assertEquals("", sessionCookies(FreeTurnKernel.prepareVkSession(dir, "", "UA")))
    }

    @Test
    fun noVkSession_endsTheRunAskingToSignIn() = runBlocking {
        for (line in listOf(
            "[ERROR] vk session file \"/data/x.json\": vk: empty or invalid cookies",
            "[ERROR] сессия VK истекла или отклонена - обновите куки через VK_COOKIES или -vk-cookies-file: VK_SESSION_EXPIRED"
        )) {
            CoreServiceState.setStatus(CoreStatus.Connecting)
            val state = BinaryOutputState()
            assertTrue(FreeTurnKernel.parseLogLine(line, line.lowercase(), state, logCtx, cfg(vk)))
            assertTrue(state.startupFailed)
            assertEquals(CoreStatus.Error("sign in"), CoreServiceState.status.value)
        }
    }
}
