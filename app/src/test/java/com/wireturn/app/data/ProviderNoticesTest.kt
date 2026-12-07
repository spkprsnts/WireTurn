package com.wireturn.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderNoticesTest {

    // Stand-ins for SubscriptionParser's: "base64:" decoded, links only http(s)/tg.
    private fun reader(vararg pairs: Pair<String, String>) = ProviderNotices.Reader(
        pairs.toMap(),
        decode = { if (it.startsWith("base64:")) String(java.util.Base64.getDecoder().decode(it.removePrefix("base64:"))) else it },
        link = { url -> url.takeIf { it.startsWith("https://") || it.startsWith("tg://") } }
    )

    @Test
    fun happInfoBlock() {
        val banner = reader(
            "sub-info-text" to "Скидка 20%",
            "sub-info-color" to "green",
            "sub-info-button-text" to "Купить",
            "sub-info-button-link" to "https://example.com/buy"
        ).banner!!
        assertEquals("Скидка 20%", banner.text)
        assertEquals("Купить", banner.buttonText)
        assertEquals("https://example.com/buy", banner.buttonUrl)
        assertEquals(ProviderBanner.Tone.GREEN, banner.tone)
    }

    @Test
    fun zeroOrBlankTakesTheBlockBack() {
        assertNull(reader("sub-info-text" to "0").banner)
        assertNull(reader("sub-info-text" to "  ").banner)
        assertNull(reader().banner)
    }

    @Test
    fun incyBannerWithBase64AndHexColor() {
        val text = "base64:" + java.util.Base64.getEncoder().encodeToString("Привет".toByteArray())
        val banner = reader(
            "banner-text" to text,
            "banner-button-text" to "Go",
            "banner-url" to "https://example.com/sale",
            "banner-bg-color" to "#E53E3E"
        ).banner!!
        assertEquals("Привет", banner.text)
        assertEquals("https://example.com/sale", banner.buttonUrl)
        assertEquals(ProviderBanner.Tone.RED, banner.tone)
    }

    @Test
    fun unsafeLinksAreDropped() {
        val banner = reader(
            "sub-info-text" to "x",
            "sub-info-button-text" to "Open",
            "sub-info-button-link" to "intent://evil"
        ).banner!!
        assertNull(banner.buttonUrl)
    }

    @Test
    fun textsAreCappedAsHappDoes() {
        val banner = reader("sub-info-text" to "a".repeat(300), "sub-info-button-text" to "b".repeat(40)).banner!!
        assertEquals(200, banner.text.length)
        assertEquals(25, banner.buttonText!!.length)
    }

    @Test
    fun expiryFromEitherApp() {
        assertNull(reader().expiry)
        assertNull(reader("sub-expire" to "0").expiry)
        val happ = reader("sub-expire" to "1", "sub-expire-button-link" to "https://example.com/renew").expiry!!
        assertNull(happ.text)
        assertEquals("https://example.com/renew", happ.buttonUrl)
        val incy = reader("expiry-banner-text" to "Продлите", "expiry-banner-url" to "https://example.com/r").expiry!!
        assertEquals("Продлите", incy.text)
        assertEquals("https://example.com/r", incy.buttonUrl)
    }

    @Test
    fun expiryIsDueInTheLastThreeDaysAndAfter() {
        val now = 1_000_000_000_000L
        val day = 24L * 60 * 60 * 1000
        assertFalse(ExpiryNotice.isDue(0, now))
        assertFalse(ExpiryNotice.isDue(now + 4 * day, now))
        assertTrue(ExpiryNotice.isDue(now + 2 * day, now))
        assertTrue(ExpiryNotice.isDue(now - day, now))
    }

    @Test
    fun announceUrlAndNotification() {
        assertEquals("tg://resolve?domain=x", reader("announce-url" to "tg://resolve?domain=x").announceUrl)
        assertTrue(reader("notification-subs-expire" to "true").notifyExpiry)
        assertFalse(reader().notifyExpiry)
    }

    @Test
    fun hexColorsByHue() {
        assertEquals(ProviderBanner.Tone.GREEN, ProviderNotices.toneOf("#38A169"))
        assertEquals(ProviderBanner.Tone.BLUE, ProviderNotices.toneOf("#3182CE"))
        assertEquals(ProviderBanner.Tone.BLUE, ProviderNotices.toneOf("#808080"))
        assertNull(ProviderNotices.toneOf("red"))
    }
}
