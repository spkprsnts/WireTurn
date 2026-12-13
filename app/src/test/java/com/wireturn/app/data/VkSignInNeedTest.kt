package com.wireturn.app.data

import com.wireturn.app.data.kernel.CsqttConfig
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.TurnablePlatform
import com.wireturn.app.data.kernel.TurnableServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VkSignInNeedTest {

    private fun cfg(k: KernelConfig, defaultToken: String = "") =
        ClientConfig(kernelConfig = k, defaultVkToken = defaultToken)

    @Test
    fun freeTurnOverVk_needsTheSession_directDoesNot() {
        val vk = cfg(KernelConfig.FreeTurn(FreeTurnConfig()))
        assertEquals(VkSignInNeed.Session, vk.vkSignInNeed(signedIn = false))
        assertNull(vk.vkSignInNeed(signedIn = true))

        val direct = cfg(KernelConfig.FreeTurn(FreeTurnConfig(provider = FreeTurnConfig.PROVIDER_DIRECT)))
        assertNull(direct.vkSignInNeed(signedIn = false))

        val workspace = cfg(KernelConfig.FreeTurn(FreeTurnConfig(links = "https://calls.myteam.mail.ru/join/abc")))
        assertNull(workspace.vkSignInNeed(signedIn = false))
    }

    @Test
    fun qwdtt_needsTheSessionOnlyInAccountMode() {
        assertEquals(
            VkSignInNeed.Session,
            cfg(KernelConfig.Qwdtt(QwdttConfig(vkAccount = true))).vkSignInNeed(signedIn = false)
        )
        assertNull(cfg(KernelConfig.Qwdtt(QwdttConfig(vkAccount = true))).vkSignInNeed(signedIn = true))
        assertNull(cfg(KernelConfig.Qwdtt(QwdttConfig(vkAccount = false))).vkSignInNeed(signedIn = false))
    }

    @Test
    fun qwdttByToken_needsATokenOfItsOwnOrTheSettings_notTheSession() {
        val byToken = KernelConfig.Qwdtt(QwdttConfig(vkAccount = true, vkByToken = true))
        assertEquals(VkSignInNeed.Token, cfg(byToken).vkSignInNeed(signedIn = true))
        assertNull(cfg(byToken, defaultToken = "shared").vkSignInNeed(signedIn = false))
        assertNull(
            cfg(KernelConfig.Qwdtt(QwdttConfig(vkAccount = true, vkByToken = true, vkToken = "own")))
                .vkSignInNeed(signedIn = false)
        )
        // Anonymous, the switch means nothing.
        assertNull(
            cfg(KernelConfig.Qwdtt(QwdttConfig(vkAccount = false, vkByToken = true))).vkSignInNeed(signedIn = false)
        )
    }

    @Test
    fun csqttAccount_needsATokenOfItsOwnOrTheSettings_notTheSession() {
        val account = KernelConfig.Csqtt(CsqttConfig(vkAccount = true))
        assertEquals(VkSignInNeed.Token, cfg(account).vkSignInNeed(signedIn = true))
        assertNull(cfg(account, defaultToken = "shared").vkSignInNeed(signedIn = false))
        assertNull(
            cfg(KernelConfig.Csqtt(CsqttConfig(vkAccount = true, vkToken = "own"))).vkSignInNeed(signedIn = false)
        )
        assertNull(cfg(KernelConfig.Csqtt(CsqttConfig(vkAccount = false))).vkSignInNeed(signedIn = false))
    }

    @Test
    fun turnable_needsTheSessionOnlyWithNothingButVk() {
        fun turnable(vararg platforms: String) = KernelConfig.Turnable(
            TurnableConfig(
                servers = listOf(
                    TurnableServer(id = "s", platforms = platforms.map { TurnablePlatform(id = it, platform = it) })
                )
            )
        )
        assertEquals(VkSignInNeed.Session, cfg(turnable("vk")).vkSignInNeed(signedIn = false))
        assertNull(cfg(turnable("vk")).vkSignInNeed(signedIn = true))
        assertNull(cfg(turnable("vk", "vkteams")).vkSignInNeed(signedIn = false))
    }

    @Test
    fun otherKernels_needNothing() {
        assertNull(cfg(KernelConfig.Turnable()).vkSignInNeed(signedIn = false))
    }
}
