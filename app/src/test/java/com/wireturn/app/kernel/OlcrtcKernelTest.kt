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

    private fun failure(line: String, provider: String) = failure(line, base.copy(provider = provider))

    @Test
    fun token_goesToAuthQuotedAndOnlyWhenSet() {
        assertFalse(yaml(base).contains("token:"))
        val y = yaml(base.copy(token = "a\"b\\c"))
        assertTrue(y.contains("auth:\n  provider: \"wbstream\"\n  token: \"a\\\"b\\\\c\"\n"))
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
        assertEquals(R.string.error_room_not_found, failure(wrap + "dion: room gone", "dion"))
        assertEquals(R.string.error_room_not_found, failure(wrap + "mtslink: the event has no session", "mtslink"))
        assertEquals(R.string.error_room_not_found, failure(wrap + "ktalk: space unknown", "ktalk"))
        assertEquals(
            R.string.error_olcrtc_room_link,
            failure(wrap + "vkcalls: room url must be https://vk.ru/call/join/<id>", "vkcalls")
        )
        assertEquals(R.string.error_olcrtc_room_link, failure(wrap + "jitsi: invalid room URL (x)"))
        assertEquals(R.string.error_olcrtc_guests_refused, failure(wrap + "ktalk: guests refused", "ktalk"))
        assertEquals(
            R.string.error_olcrtc_token_required,
            failure(wrap + "maxcalls: a calls session key or token (auth.token) is required", "max")
        )
        assertEquals(
            R.string.error_olcrtc_token_rejected,
            failure(wrap + "maxcalls: auth.anonymLogin: api error 401 (AUTH_LOGIN)", "max")
        )
        assertEquals(
            R.string.error_olcrtc_token_rejected,
            failure(wrap + "maxcalls: vchat.joinConversationByLink: api error 102 (SESSION_EXPIRED)", "max")
        )
        assertEquals(R.string.error_vk_captcha, failure(wrap + "vkcalls: login: api error 14 (Captcha needed)", "vkcalls"))
        assertEquals(R.string.error_room_not_found, failure("failed to connect link: join room failed: status 404"))
        assertEquals(
            R.string.error_vk_anon_blocked,
            failure(wrap + "vkcalls: login: api error 960 (Call requires auth)", "vkcalls")
        )
        // Another carrier's marker is not looked for.
        assertNull(failure(wrap + "ktalk: guests refused", "jitsi"))
    }

    @Test
    fun vkteamsErrors_mapToShortReasons() {
        val wrap = "failed to create link: auth provider rejected the request: "
        fun vkteams(error: String) = failure(wrap + error, "vkteams")
        assertEquals(R.string.error_olcrtc_room_link, vkteams("vkteams: room link is not a vkteams calls link"))
        assertEquals(
            R.string.error_room_not_found,
            vkteams("vkteams: the link is unknown: vchat.joinConversationByLink answered fb.do error 1114")
        )
        assertEquals(
            R.string.error_room_not_found,
            vkteams("vkteams: call link outside the guest's scope: rapi/okcalls/callLinkInfo answered 40300")
        )
        assertEquals(
            R.string.error_olcrtc_guests_refused,
            vkteams("vkteams: guests refused: auth.anonymLogin answered fb.do error 960")
        )
        // Logged on the way to every join, not a refusal.
        assertNull(failure("vkteams: vkteams: call link info forbidden: rapi/okcalls/callLinkInfo answered 40003", "vkteams"))
    }

    @Test
    fun vkteams_parsesUnderBothNamesAndTakesNoToken() {
        val room = "https://calls.myteam.mail.ru/join/abc"
        for (name in listOf("vkteams", "myteam")) {
            val c = OlcrtcConfig.parse("olcrtc://$name?vp8channel@$room#key")!!
            assertEquals("vkteams", c.provider)
            assertEquals(room, c.id)
        }
        assertFalse(yaml(base.copy(provider = "vkteams", token = "left over")).contains("token:"))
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
        // Go writes a minute and over with its minutes.
        assertTrue(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 1m12.4s dark"))
        assertTrue(OlcrtcKernel.isLongDark("vp8channel: data: the peer answers again after 1h0m3s dark"))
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
    fun telemost_aLongDarkLongAgo_isForgotten() {
        // One stall, then minutes of traffic: a later blip or a second stall is not the relay.
        assertNull(
            telemostVerdict(
                4.0 to ack, 30.0 to back("26.565s"),
                400.0 to "control unhealthy role=client session=x missed=4",
                800.0 to ack, 830.0 to back("27s")
            )
        )
    }

    @Test
    fun telemost_aDarkOpenWhenTheSessionIsRebuilt_isNotCarriedOver() {
        // Dark, then a carrier reconnect and a new session that never logs "answers again".
        assertNull(
            telemostVerdict(
                3.5 to ack,
                10.0 to "client reconnect reason=carrier - tearing down smux session",
                12.0 to "session 2 reopened (device=x)",
                3600.0 to "control unhealthy role=client session=x missed=4"
            )
        )
    }

    @Test
    fun yaml_keepsLineBreaksAndControlCharacters() {
        assertEquals("\"a\\\\b\\\"c\\nd\\r\\te\\x01\"", yamlQuoted("a\\b\"c\nd\r\te\u0001"))
        // A carrier from a subscription can't add keys of its own.
        assertTrue(yaml(base.copy(provider = "jitsi\ndebug: false")).contains("  provider: \"jitsi\\ndebug: false\"\n"))
    }

    @Test
    fun genericLinkFailures_areLeftToTheWatchdog() {
        assertNull(failure("failed to connect link: dial tcp: i/o timeout"))
        assertNull(failure("maxcalls: vchat.joinConversationByLink: api error 300 (NOT_FOUND)"))
    }
}
