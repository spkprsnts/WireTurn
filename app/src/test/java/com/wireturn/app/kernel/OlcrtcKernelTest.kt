package com.wireturn.app.kernel

import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.kernel.OlcrtcConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class OlcrtcKernelTest {

    private val ctx = object : KernelCommandContext {
        override val filesDir = File("build/tmp").apply { mkdirs() }
        override val nativeLibraryDir = "/lib"
    }

    private val base = OlcrtcConfig(provider = "wbstream", id = "room", key = "k")

    private fun yaml(c: OlcrtcConfig): String {
        val cmd = OlcrtcKernel.buildCommand(ctx, ClientConfig(kernelConfig = KernelConfig.Olcrtc(c)))
        return File(cmd.last()).readText()
    }

    private fun failure(line: String, c: OlcrtcConfig = base) =
        OlcrtcKernel.providerFailure(line.lowercase(), c)

    @Test
    fun token_goesToAuthQuotedAndOnlyWhenSet() {
        assertFalse(yaml(base).contains("token:"))
        val y = yaml(base.copy(token = "a\"b\\c"))
        assertTrue(y.contains("auth:\n  provider: wbstream\n  token: \"a\\\"b\\\\c\"\n"))
    }

    @Test
    fun max_needsAToken_wbstreamDoesNot() {
        assertTrue(base.isValid())
        assertFalse(base.copy(provider = "max").isValid())
        assertTrue(base.copy(provider = "max", token = "t").isValid())
    }

    @Test
    fun token_staysOutOfTheLink() {
        val c = base.copy(token = "secret-token")
        assertFalse(c.toUri().contains("secret-token"))
        assertEquals("", OlcrtcConfig.parse(c.toUri())!!.token)
    }

    @Test
    fun subscriptionUpdate_keepsTheTokenForTheSameCarrier() {
        val old = KernelConfig.Olcrtc(base.copy(token = "t", id = "old"))
        val same = OlcrtcKernel.mergeSubscriptionUpdate(old, KernelConfig.Olcrtc(base.copy(id = "new")))
        assertEquals("t", (same as KernelConfig.Olcrtc).config.token)
        assertEquals("new", same.config.id)
        val other = OlcrtcKernel.mergeSubscriptionUpdate(
            old, KernelConfig.Olcrtc(base.copy(provider = "telemost"))
        )
        assertEquals("", (other as KernelConfig.Olcrtc).config.token)
    }

    @Test
    fun providerErrors_mapToShortReasons() {
        val wrap = "failed to create link: auth provider rejected the request: "
        assertEquals(R.string.error_room_not_found, failure(wrap + "dion: room gone"))
        assertEquals(R.string.error_room_not_found, failure(wrap + "mtslink: the event has no session"))
        assertEquals(R.string.error_room_not_found, failure(wrap + "ktalk: space unknown"))
        assertEquals(
            R.string.error_olcrtc_room_link,
            failure(wrap + "vkcalls: room url must be https://vk.ru/call/join/<id>")
        )
        assertEquals(R.string.error_olcrtc_room_link, failure(wrap + "jitsi: invalid room URL (x)"))
        assertEquals(R.string.error_olcrtc_guests_refused, failure(wrap + "ktalk: guests refused"))
        assertEquals(
            R.string.error_olcrtc_token_required,
            failure(wrap + "maxcalls: a calls session key or token (auth.token) is required")
        )
        assertEquals(
            R.string.error_olcrtc_token_rejected,
            failure(wrap + "maxcalls: auth.anonymLogin: api error 401 (AUTH_LOGIN)")
        )
        assertEquals(
            R.string.error_olcrtc_token_rejected,
            failure(wrap + "maxcalls: vchat.joinConversationByLink: api error 102 (SESSION_EXPIRED)")
        )
        assertEquals(R.string.error_vk_captcha, failure(wrap + "vkcalls: login: api error 14 (Captcha needed)"))
    }

    @Test
    fun wbstream401_isTheTokenOnlyWhenOneIsSet() {
        val line = "failed to connect link: join room failed: status 401"
        assertNull(failure(line))
        assertEquals(R.string.error_olcrtc_token_rejected, failure(line, base.copy(token = "t")))
    }

    @Test
    fun longDark_isAStallOf15sOrMore() {
        // Lines from the 2026-12-16 phone run: Telemost's stalls, then a slow Jitsi VP8's.
        assertTrue(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 26.565s dark"))
        assertTrue(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 15s dark"))
        assertFalse(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 7.982s dark"))
        assertFalse(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 128ms dark"))
        assertFalse(
            OlcrtcKernel.isLongDark(
                "vp8channel: data: nothing acknowledged for 30.0s, holding pushes back until the peer answers"
            )
        )
    }

    /** Feeds (seconds since start, line) pairs; the second at which it decides, or null. */
    private fun telemostVerdict(vararg lines: Pair<Double, String>): Double? {
        val state = BinaryOutputState()
        return lines.firstOrNull { (t, line) ->
            OlcrtcKernel.telemostPassesNoData(line.lowercase(), state, (t * 1000).toLong())
        }?.first
    }

    private val ack = "vp8channel: data: nothing acknowledged for 3.0s, holding pushes back until the peer answers"
    private fun back(s: String) = "vp8channel: data: the peer answers again after $s dark"

    @Test
    fun telemost_controlLostAfterALongDark_passesNoData() {
        // The 2026-12-16 phone run (05:59:48 = 0): 11.2s, 3.7s, 36.9s dark, then the control dies.
        val verdict = telemostVerdict(
            3.5 to ack, 14.7 to back("11.2s"), 18.0 to ack, 21.7 to back("3.716s"),
            32.1 to ack, 69.1 to back("36.951s"), 73.1 to ack,
            90.0 to "control unhealthy role=client session=x missed=4"
        )
        assertEquals(90.0, verdict!!, 0.0)
    }

    @Test
    fun telemost_twoLongDarks_passNoData() {
        assertEquals(
            60.0,
            telemostVerdict(4.0 to ack, 30.0 to back("26.565s"), 38.0 to ack, 60.0 to back("22.097s"))!!,
            0.0
        )
    }

    @Test
    fun slowButWorkingVp8_isNotFlagged() {
        // Jitsi VP8 on the phone: darks of 5-8s, and a reconnect after short ones only.
        assertNull(
            telemostVerdict(
                31.0 to ack, 36.0 to back("5.3s"), 41.0 to ack, 49.0 to back("7.982s"),
                56.0 to ack, 63.0 to back("7.866s"), 70.0 to ack, 72.0 to back("2.1s"),
                80.0 to "client reconnect reason=liveness - tearing down smux session"
            )
        )
    }

    @Test
    fun genericLinkFailures_areLeftToTheWatchdog() {
        assertNull(failure("failed to connect link: dial tcp: i/o timeout"))
        assertNull(failure("maxcalls: vchat.joinConversationByLink: api error 300 (NOT_FOUND)"))
    }
}
