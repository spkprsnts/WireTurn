package com.wireturn.app.data

import com.google.gson.annotations.SerializedName

/**
 * A provider's message block under its subscription's header: Happ's "sub-info-*" or INCY's
 * "banner-*" keys - its text, a button opening a link, and a tone (Happ names three; an INCY hex
 * color picks the nearest of them, so it stays in the app's theme).
 */
data class ProviderBanner(
    @SerializedName("text") val text: String,
    @SerializedName("buttonText") val buttonText: String? = null,
    @SerializedName("buttonUrl") val buttonUrl: String? = null,
    // Null from an entry stored without it (Gson skips the default) - read as BLUE.
    @SerializedName("tone") val tone: Tone? = null
) {
    enum class Tone { BLUE, GREEN, RED }
}

/**
 * The provider's word that the subscription runs out (Happ's "sub-expire", INCY's "expiry-banner-*"):
 * shown in its last 3 days and once it's over, with a renew button when a link came with it. No
 * [text] - the app says how many days are left.
 */
data class ExpiryNotice(
    @SerializedName("text") val text: String? = null,
    @SerializedName("buttonText") val buttonText: String? = null,
    @SerializedName("buttonUrl") val buttonUrl: String? = null
) {
    companion object {
        const val SHOWN_FOR_MS = 3L * 24 * 60 * 60 * 1000

        /** Whether it's up now, for a subscription running out at [expiresAt] (0 - unknown). */
        fun isDue(expiresAt: Long, now: Long = System.currentTimeMillis()): Boolean =
            expiresAt > 0 && expiresAt - now <= SHOWN_FOR_MS
    }
}

/** The keys behind [ProviderBanner], [ExpiryNotice] and the announce's link - read from the raw ones. */
object ProviderNotices {
    // Happ
    private const val INFO_TEXT = "sub-info-text"
    private const val INFO_COLOR = "sub-info-color"
    private const val INFO_BUTTON_TEXT = "sub-info-button-text"
    private const val INFO_BUTTON_LINK = "sub-info-button-link"
    private const val EXPIRE = "sub-expire"
    private const val EXPIRE_BUTTON_LINK = "sub-expire-button-link"
    private const val NOTIFY_EXPIRE = "notification-subs-expire"

    // INCY
    private const val ANNOUNCE_URL = "announce-url"
    private const val BANNER_TEXT = "banner-text"
    private const val BANNER_BUTTON_TEXT = "banner-button-text"
    private const val BANNER_BUTTON_URL = "banner-button-url"
    private const val BANNER_URL = "banner-url"
    private const val BANNER_BG_COLOR = "banner-bg-color"
    private const val EXPIRY_TEXT = "expiry-banner-text"
    private const val EXPIRY_BUTTON_TEXT = "expiry-banner-button-text"
    private const val EXPIRY_BUTTON_URL = "expiry-banner-button-url"
    private const val EXPIRY_URL = "expiry-banner-url"

    val KEYS = listOf(
        INFO_TEXT, INFO_COLOR, INFO_BUTTON_TEXT, INFO_BUTTON_LINK, EXPIRE, EXPIRE_BUTTON_LINK,
        NOTIFY_EXPIRE, ANNOUNCE_URL, BANNER_TEXT, BANNER_BUTTON_TEXT, BANNER_BUTTON_URL, BANNER_URL,
        BANNER_BG_COLOR, EXPIRY_TEXT, EXPIRY_BUTTON_TEXT, EXPIRY_BUTTON_URL, EXPIRY_URL
    )

    // As Happ limits them.
    private const val MAX_TEXT = 200
    private const val MAX_BUTTON_TEXT = 25

    /**
     * [raw]: the keys as sent, lowercase. [decode] reads a text ("base64:" or plain, see
     * SubscriptionParser.decodeProfileTitle), [link] lets through a link that's safe to open.
     */
    class Reader(
        private val raw: Map<String, String>,
        private val decode: (String) -> String?,
        private val link: (String) -> String?
    ) {
        // "0" or blank turns a text off (Happ: how a provider takes its block back).
        private fun text(key: String, max: Int) = raw[key]?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
            ?.let(decode)?.trim()?.takeIf { it.isNotEmpty() }?.take(max)

        private fun url(vararg keys: String) =
            keys.firstNotNullOfOrNull { key -> raw[key]?.trim()?.takeIf { it.isNotEmpty() }?.let(link) }

        private fun flag(key: String) =
            raw[key]?.trim()?.let { it == "1" || it.equals("true", ignoreCase = true) } == true

        val banner: ProviderBanner?
            get() {
                val happ = text(INFO_TEXT, MAX_TEXT)
                val text = happ ?: text(BANNER_TEXT, MAX_TEXT) ?: return null
                // One app's block whole - not its text with the other's button.
                return if (happ != null) ProviderBanner(
                    text = text,
                    buttonText = text(INFO_BUTTON_TEXT, MAX_BUTTON_TEXT),
                    buttonUrl = url(INFO_BUTTON_LINK),
                    tone = when (raw[INFO_COLOR]?.trim()?.lowercase()) {
                        "red" -> ProviderBanner.Tone.RED
                        "green" -> ProviderBanner.Tone.GREEN
                        else -> ProviderBanner.Tone.BLUE
                    }
                ) else ProviderBanner(
                    text = text,
                    buttonText = text(BANNER_BUTTON_TEXT, MAX_BUTTON_TEXT),
                    buttonUrl = url(BANNER_BUTTON_URL, BANNER_URL),
                    tone = raw[BANNER_BG_COLOR]?.let(::toneOf) ?: ProviderBanner.Tone.BLUE
                )
            }

        val expiry: ExpiryNotice?
            get() {
                val text = text(EXPIRY_TEXT, MAX_TEXT)
                if (!flag(EXPIRE) && text == null) return null
                return ExpiryNotice(
                    text = text,
                    buttonText = text(EXPIRY_BUTTON_TEXT, MAX_BUTTON_TEXT),
                    buttonUrl = url(EXPIRE_BUTTON_LINK, EXPIRY_BUTTON_URL, EXPIRY_URL)
                )
            }

        val announceUrl: String? get() = url(ANNOUNCE_URL)

        val notifyExpiry: Boolean get() = flag(NOTIFY_EXPIRE)
    }

    /** "#RRGGBB" by its hue: reds and greens as such, anything else (and gray) blue. */
    internal fun toneOf(hex: String): ProviderBanner.Tone? {
        val rgb = hex.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: return null
        val r = (rgb shr 16 and 0xFF) / 255f
        val g = (rgb shr 8 and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        if (max == 0f || delta / max < 0.25f) return ProviderBanner.Tone.BLUE
        val hue = when (max) {
            r -> 60 * (((g - b) / delta).mod(6f))
            g -> 60 * ((b - r) / delta + 2)
            else -> 60 * ((r - g) / delta + 4)
        }
        return when {
            hue < 25 || hue >= 330 -> ProviderBanner.Tone.RED
            hue in 75f..170f -> ProviderBanner.Tone.GREEN
            else -> ProviderBanner.Tone.BLUE
        }
    }
}
