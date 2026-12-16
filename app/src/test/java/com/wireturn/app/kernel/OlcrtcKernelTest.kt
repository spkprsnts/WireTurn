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

    @Test
    fun genericLinkFailures_areLeftToTheWatchdog() {
        assertNull(failure("failed to connect link: dial tcp: i/o timeout"))
        assertNull(failure("maxcalls: vchat.joinConversationByLink: api error 300 (NOT_FOUND)"))
    }
}
