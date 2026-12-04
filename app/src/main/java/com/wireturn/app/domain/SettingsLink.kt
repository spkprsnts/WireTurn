package com.wireturn.app.domain

import com.wireturn.app.data.SubscriptionSettings

/**
 * `wireturn://settings?<key>=<value>&...` (or `wt://`): app settings a provider hands out as one
 * link instead of explaining which switch goes where. The keys and values are a subscription's
 * (SubscriptionSettings - Happ's names where they mean the same), but applied once to the user's
 * own settings, after confirming - not laid over them like a subscription's.
 */
object SettingsLink {

    /** The link's settings, or null if it isn't a settings link. Empty when it sets nothing known. */
    fun parse(link: String): SubscriptionSettings? {
        val body = link.trim().let {
            when {
                it.startsWith("wireturn://", ignoreCase = true) -> it.substringAfter("://")
                it.startsWith("wt://", ignoreCase = true) -> it.substringAfter("://")
                else -> return null
            }
        }
        val path = body.substringBefore('?').trimEnd('/')
        if (!path.equals("settings", ignoreCase = true)) return null
        val query = body.substringAfter('?', "").substringBefore('#')
        val raw = query.split('&').mapNotNull { pair ->
            if (pair.isBlank()) return@mapNotNull null
            val key = decode(pair.substringBefore('=')).trim().lowercase()
            if (key !in SubscriptionSettings.KEYS) return@mapNotNull null
            key to decode(pair.substringAfter('=', ""))
        }.toMap()
        return SubscriptionSettings.from(raw)
    }

    // Percent-decoding only: a "+" stays a "+" - a routing profile's base64 has them, and a link
    // written by hand rarely encodes them.
    private fun decode(s: String): String = try {
        java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        s
    }
}
