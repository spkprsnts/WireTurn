package com.wireturn.app.kernel

import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.CsqttConfig
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.data.kernel.VkOAuth
import com.wireturn.app.data.vkSignInNeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
class CsqttKernelTest {

    private val ctx = object : KernelCommandContext {
        override val filesDir = File("build/tmp")
        override val nativeLibraryDir = "/lib"
    }

    // Call IDs mode, the one the tests switch from - a new profile is in account mode.
    private val base = CsqttConfig(peer = "203.0.113.10:46000", password = "secret", vkAccount = false)

    private fun cfg(c: CsqttConfig) = ClientConfig(kernelConfig = KernelConfig.Csqtt(c))

    @Test
    fun account_runsAutoJsWithTheTokenOnStdinOnly() {
        val c = base.copy(vkAccount = true, vkToken = "vk1.a.token", vkHashes = "abc")
        val cmd = CsqttKernel.buildCommand(ctx, cfg(c))
        assertTrue(cmd.containsAll(listOf("-vk-hash-mode", "auto_js", "-vk-auth-mode")))
        assertFalse("-vk" in cmd)
        assertFalse(cmd.any { it.contains("vk1.a.token") })

        val line = CsqttKernel.initialStdin(ctx, cfg(c)).single()
        assertTrue(line.startsWith("VK_JS_BOOTSTRAP:"))
        val json = String(Base64.getDecoder().decode(line.removePrefix("VK_JS_BOOTSTRAP:")))
        assertEquals("""{"token":"vk1.a.token"}""", json)
    }

    @Test
    fun hashes_keepTheirCommandAndNoStdin() {
        val c = base.copy(vkHashes = "abc, def")
        val cmd = CsqttKernel.buildCommand(ctx, cfg(c))
        assertEquals("abc,def", cmd[cmd.indexOf("-vk") + 1])
        assertFalse("-vk-hash-mode" in cmd)
        assertTrue(CsqttKernel.initialStdin(ctx, cfg(c)).isEmpty())
    }

    @Test
    fun account_needsAToken() {
        assertFalse(base.copy(vkAccount = true).isValid())
        assertTrue(base.copy(vkAccount = true, vkToken = "t").isValid())
        // Call IDs don't matter to an account profile, nor a token to a call ID one.
        assertFalse(base.copy(vkToken = "t").isValid())
    }

    @Test
    fun defaultToken_fillsOnlyABlankAccountToken() {
        fun run(c: CsqttConfig) =
            (ClientConfig(kernelConfig = KernelConfig.Csqtt(c), defaultVkToken = " shared ")
                .withVkDefaults().kernelConfig as KernelConfig.Csqtt).config

        assertEquals("shared", run(base.copy(vkAccount = true)).vkToken)
        assertTrue(run(base.copy(vkAccount = true)).isValid())
        assertEquals("own", run(base.copy(vkAccount = true, vkToken = "own")).vkToken)
        assertEquals("", run(base.copy(vkHashes = "abc")).vkToken)
        assertFalse(ClientConfig(kernelConfig = KernelConfig.Csqtt(base.copy(vkAccount = true))).isValid)
    }

    @Test
    fun profileToken_takesAPastedRedirect() {
        val pasted = "https://oauth.vk.ru/blank.html#access_token=vk1.a.xyz&expires_in=0&user_id=1"
        assertEquals("vk1.a.xyz", base.copy(vkToken = pasted).profileToken())
        assertEquals("vk1.a.xyz", base.copy(vkToken = "  vk1.a.xyz ").profileToken())
        assertEquals("", base.copy(vkToken = "two words").profileToken())
    }

    // Plain v2 links: the encrypted form needs a JCE provider Robolectric's JVM won't verify.
    @Test
    fun link_carriesTheTokenOrTheHashes() {
        val link = "csqtt://connect?v=2&host=203.0.113.10&peer=46000&password=secret"
        val local = base.copy(vkHashes = "old")
        val parsed = CsqttConfig.parse("$link&token=vk1.a.token", current = local)!!
        assertTrue(parsed.vkAccount)
        assertEquals("vk1.a.token", parsed.vkToken)

        // A link with neither keeps the mode it finds.
        assertTrue(CsqttConfig.parse(link, current = parsed)!!.vkAccount)

        // A hashes link only replaces the call IDs: the mode and the token stay.
        val hashes = CsqttConfig.parse("$link&hashes=abc", current = parsed)!!
        assertTrue(hashes.vkAccount)
        assertEquals("vk1.a.token", hashes.vkToken)
        assertEquals("abc", hashes.vkHashes)
        assertFalse(CsqttConfig.parse("$link&hashes=abc", current = local)!!.vkAccount)

        // A new profile from a link - with hashes too - joins as a VK Teams guest; a profile
        // from before VK Teams keeps its mode.
        assertEquals(VkMode.TEAMS, CsqttConfig.parse("$link&hashes=abc")!!.vkMode())
        assertEquals(VkMode.ACCOUNT, CsqttConfig().vkMode())
        assertEquals(VkMode.ACCOUNT, CsqttConfig.parse("$link&token=t")!!.vkMode())
    }

    @Test
    fun teams_runsAsAWorkspaceGuestWithNothingElse() {
        val c = base.copy(vkToken = "t").withVkMode(VkMode.TEAMS)
        val cmd = CsqttKernel.buildCommand(ctx, cfg(c))
        assertEquals("vk_workspace", cmd[cmd.indexOf("-provider") + 1])
        assertFalse("-vk" in cmd)
        assertFalse("-vk-hash-mode" in cmd)
        assertTrue(CsqttKernel.initialStdin(ctx, cfg(c)).isEmpty())
        // No call IDs, no token needed - and switching back finds the mode it had.
        assertTrue(base.withVkMode(VkMode.TEAMS).isValid())
        assertNull(cfg(base.withVkMode(VkMode.TEAMS).copy(vkAccount = true)).vkSignInNeed(false))
        assertEquals(VkMode.ACCOUNT, base.copy(vkAccount = true).withVkMode(VkMode.TEAMS).copy(vkTeams = false).vkMode())
    }

    @Test
    fun subscriptionUpdate_takesWhatTheLinkBrings() {
        val local = base.copy(vkHashes = "abc", workers = 40)
        val withToken = CsqttKernel.mergeSubscriptionUpdate(
            KernelConfig.Csqtt(local), KernelConfig.Csqtt(base.copy(vkAccount = true, vkToken = "t"))
        ) as KernelConfig.Csqtt
        assertTrue(withToken.config.vkAccount)
        assertEquals("t", withToken.config.vkToken)
        assertEquals(40, withToken.config.workers)

        val bare = CsqttKernel.mergeSubscriptionUpdate(withToken, KernelConfig.Csqtt(base)) as KernelConfig.Csqtt
        assertEquals("t", bare.config.vkToken)
    }

    @Test
    fun oauthRedirect_givesTheToken() {
        assertTrue(VkOAuth.isRedirect("https://oauth.vk.com/blank.html#access_token=a"))
        assertFalse(VkOAuth.isRedirect("https://vk.ru/blank.html"))
        assertEquals("vk1.a.b", VkOAuth.tokenFromRedirect("https://oauth.vk.ru/blank.html#access_token=vk1.a.b&expires_in=0"))
        assertNull(VkOAuth.tokenFromRedirect("https://oauth.vk.ru/blank.html#error=access_denied"))
    }
}
