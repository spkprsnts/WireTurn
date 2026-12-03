package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.CsqttConfig
import com.wireturn.app.data.kernel.FreeTurnConfig
import com.wireturn.app.data.kernel.QwdttConfig
import com.wireturn.app.data.kernel.TurnableConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Lines from a user's log of the day VK shut anonymous guests out of calls (2026-12-03).
@RunWith(RobolectricTestRunner::class)
class VkAnonymousBlockedTest {

    private var failureReason: String? = null

    private val ctx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) = when (resId) {
            R.string.error_vk_anon_blocked -> "no-account"
            R.string.error_vk_anon_blocked_account -> "account"
            else -> ""
        }
        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
        override fun setLastFailureReason(reason: String) {
            failureReason = reason
        }
    }

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

    private fun feed(kernel: Kernel, cfg: KernelConfig, line: String): Pair<Boolean, BinaryOutputState> = runBlocking {
        val state = BinaryOutputState()
        kernel.parseLogLine(line, line.lowercase(), state, ctx, ClientConfig(kernelConfig = cfg)) to state
    }

    private fun assertStopsWith(message: String, kernel: Kernel, cfg: KernelConfig, line: String) {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        failureReason = null
        val (stop, state) = feed(kernel, cfg, line)
        assertTrue(stop)
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error(message), CoreServiceState.status.value)
        assertEquals(message, failureReason)
    }

    @Test
    fun everyVkKernel_endsTheRunWithItsWayOut() {
        assertStopsWith(
            "no-account", TurnableKernel, KernelConfig.Turnable(TurnableConfig()),
            "2026-12-03 02:52:46.305 [WARN] vk authorize anonymous flow failed error=vk api error 9005: Call requires auth: anonymous calls are disabled"
        )
        assertStopsWith("no-account", FreeTurnKernel, KernelConfig.FreeTurn(FreeTurnConfig()), "ANON_BLOCKED")
        assertStopsWith("account", QwdttKernel, KernelConfig.Qwdtt(QwdttConfig()), "VK_ANON_DISABLED|")
        assertStopsWith(
            "account", QwdttKernel, KernelConfig.Qwdtt(QwdttConfig()),
            "[ГРУППА #1] Ошибка кредов: VK returns error: Call requires auth: anonymous calls are disabled (error_code=9005)"
        )
        val csqttLine = "[STREAM 100] [VK Auth] VK Calls path failed after 2 attempts (VK API error: " +
                "error_code=960 Call requires auth: anonymous calls are disabled), falling back to auto captcha"
        assertTrue(CsqttKernel.parsesDebugLine(csqttLine))
        assertStopsWith("account", CsqttKernel, KernelConfig.Csqtt(CsqttConfig()), csqttLine)
    }

    @Test
    fun aTunnelAlreadyUp_isLeftAlone() {
        CoreServiceState.setStatus(CoreStatus.Connected)
        val (stop, state) = feed(
            QwdttKernel, KernelConfig.Qwdtt(QwdttConfig()),
            "[ГРУППА #2] Ошибка кредов: VK returns error: Call requires auth: anonymous calls are disabled (error_code=9005)"
        )
        assertFalse(stop)
        assertFalse(state.startupFailed)
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }
}
