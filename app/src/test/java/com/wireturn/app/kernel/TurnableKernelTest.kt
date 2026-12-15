package com.wireturn.app.kernel

import com.wireturn.app.CoreServiceState
import com.wireturn.app.CoreStatus
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.TurnablePlatform
import com.wireturn.app.data.kernel.TurnableRoute
import com.wireturn.app.data.kernel.TurnableServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TurnableKernelTest {

    private val ctx = object : KernelLogContext {
        override fun getString(resId: Int, vararg args: Any) = when (resId) {
            R.string.error_turnable_auth_rejected -> "rejected"
            R.string.error_turnable_vk_rejected -> "vk-rejected"
            else -> ""
        }

        override fun updateNotification(text: String) {}
        override fun isNetworkAvailable() = true
        override suspend fun getNetworkQuality() = throw UnsupportedOperationException()
        override suspend fun isNetworkMissingAndHandled() = false
        override fun launchCaptchaActivityIfForeground(url: String) {}
    }

    private fun config(vararg platforms: String) = TurnableConfig(
        uuid = "550e8400-e29b-41d4-a716-446655440000",
        servers = listOf(
            TurnableServer(
                id = "main", gateway = "203.0.113.1:56000", pubKey = "k",
                platforms = platforms.map { TurnablePlatform(id = it, platform = it) }
            )
        ),
        routes = listOf(TurnableRoute("r", "udp"))
    )

    private fun feed(line: String, cfg: TurnableConfig = config("vkteams")): Pair<Boolean, BinaryOutputState> =
        runBlocking {
            val state = BinaryOutputState()
            TurnableKernel.parseLogLine(
                line, line.lowercase(), state, ctx,
                ClientConfig(kernelConfig = KernelConfig.Turnable(cfg))
            ) to state
        }

    @After
    fun tearDown() = CoreServiceState.setStatus(CoreStatus.Idle)

    @Test
    fun automatic_putsVkTeamsFirstAndKeepsTheRest() {
        assertEquals("main/vkteams,@", config("vk", "vkteams").autoPlatformSpec)
        // Nothing to reorder, or a platform picked by hand.
        assertNull(config("vkteams").autoPlatformSpec)
        assertNull(config("vk").autoPlatformSpec)
        assertNull(config("vk", "vkteams").copy(platformChoice = "main/vk").autoPlatformSpec)
    }

    @Test
    fun loginCookie_isThePCookieOfTheHeader() {
        assertEquals("abc.def", TurnableKernel.loginCookie("remixlang=0; p=abc.def; l=1"))
        assertNull(TurnableKernel.loginCookie("remixsid=x; pp=y"))
        assertNull(TurnableKernel.loginCookie(""))
    }

    @Test
    fun firstPeer_connects_andLosingEveryPeer_dropsBackToConnecting() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        feed("2026-12-13 10:00:00.000 [INFO] first peer connected session=1 wanted_peers=10")
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)

        feed("[WARN] active peers changed from=10 to=0 wanted=10")
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
        feed("[INFO] session resumed session=1")
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)

        feed("[INFO] starting reconnect reason=\"every peer connection died\"")
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
        feed("[INFO] active peers changed from=0 to=3 wanted=10")
        assertEquals(CoreStatus.Connected, CoreServiceState.status.value)
    }

    @Test
    fun serverRejection_endsTheRun() {
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val (stop, state) = feed("[ERROR] reconnect stopped: fatal error error=\"server rejected authorization: unknown user\"")
        assertTrue(stop)
        assertTrue(state.startupFailed)
        assertEquals(CoreStatus.Error("rejected"), CoreServiceState.status.value)
    }

    @Test
    fun aBadVkAccount_endsTheRunOnlyWhenVkIsTheOnlyWay() {
        val line = "[WARN] reconnect attempt failed, retrying error=\"vk: all 1 logged in accounts are marked bad\""
        CoreServiceState.setStatus(CoreStatus.Connecting)
        val (stop, _) = feed(line, config("vk"))
        assertTrue(stop)
        assertEquals(CoreStatus.Error("vk-rejected"), CoreServiceState.status.value)

        CoreServiceState.setStatus(CoreStatus.Connecting)
        val (goesOn, _) = feed(line, config("vk", "vkteams"))
        assertFalse(goesOn)
        assertEquals(CoreStatus.Connecting, CoreServiceState.status.value)
    }

    @Test
    fun command_runsTheSelectedRouteAndChosenPlatform() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val cmd = TurnableKernel.buildCommand(
            object : KernelCommandContext {
                override val filesDir = dir
                override val nativeLibraryDir = "/lib"
            },
            ClientConfig(kernelConfig = KernelConfig.Turnable(config("vk", "vkteams").copy(platformChoice = "main/vkteams")))
        )
        assertEquals("/lib/libturnable.so", cmd.first())
        assertEquals("main", cmd[cmd.indexOf("--server") + 1])
        assertEquals("vkteams", cmd[cmd.indexOf("--platform") + 1])
        assertTrue(cmd.contains("data_path=${java.io.File(dir, "turnable").absolutePath}"))
        assertTrue(java.io.File(dir, "turnable.json").readText().contains("\"routes\":{\"r\""))
        dir.deleteRecursively()
    }
}
