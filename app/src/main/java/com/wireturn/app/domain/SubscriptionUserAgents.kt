package com.wireturn.app.domain

import android.content.Context

/**
 * The User-Agent a subscription is fetched with (Subscription.userAgent). Panels pick what to serve
 * by it - Frostbite hands turnable:// links only to Turnable's apps, others serve an HTML page to
 * a client they don't know - so a subscription can be pinned to the client a panel expects.
 * Null is [AUTO]; anything else is sent as it is, except [WIRETURN], which stands for the app's own
 * versioned one.
 */
object SubscriptionUserAgents {
    /** WireTurn's own, then - for an HTML answer only - the kernels' clients' in turn. */
    val AUTO: String? = null

    /** WireTurn's own ("WireTurn/<version>"), with nothing tried after it. */
    const val WIRETURN = "wireturn"

    @Volatile
    private var wireTurnUserAgent: String? = null

    /** The app's own User-Agent, "WireTurn/<version>" - for subscriptions and whatever else it fetches. */
    fun wireTurn(context: Context): String = wireTurnUserAgent ?: run {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
        "WireTurn/$version".also { wireTurnUserAgent = it }
    }

    // The official clients of the kernels WireTurn runs. qWDTT and CSQTT identify their Android
    // apps; FreeTurn fetches from Go without setting one, so net/http sends its default.
    const val QWDTT = "qWDTT-Subscription/1.0"
    const val CSQTT = "csqtt-client"

    // Turnable's panels (Frostbite) serve turnable:// links only to Turnable's own apps.
    const val TURNABLE = "Turnable-Android/1.0"
    const val FREETURN = "Go-http-client/1.1"

    // INCY's ("INCY/<version>/<platform>", docs.incy.cc): Xray panels (Remnawave and others)
    // serve it full Xray configs, each server's own routing included (XrayJsonConfig), rather
    // than links. Not among AUTO's fallbacks: a panel that knows it answers with JSON, not HTML.
    const val INCY = "INCY/1.0/Android"

    /** What [AUTO] tries after WireTurn's own when the panel answers with a web page. */
    val autoFallbacks = listOf(QWDTT, CSQTT, TURNABLE, FREETURN)

    /** The presets offered for a subscription, [AUTO] first; any other value is a custom one. */
    val presets: List<String?> = listOf(AUTO, WIRETURN, QWDTT, CSQTT, TURNABLE, FREETURN, INCY)

    /** [value] as it goes out, with WireTurn's own UA for [AUTO] and [WIRETURN]. */
    fun resolve(value: String?, wireTurnUserAgent: String): String =
        value?.trim()?.takeIf { it.isNotEmpty() && it != WIRETURN } ?: wireTurnUserAgent

    /** A stored value cleaned up: blank is [AUTO]. */
    fun normalize(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
}
