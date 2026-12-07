package com.wireturn.app.data

import com.google.gson.annotations.SerializedName

enum class ThemeMode { DARK, LIGHT, SYSTEM }

data class VpnSettings(
    val enabled: Boolean = true,
    val hideSystemApps: Boolean = false,
    val bypassMode: Boolean = true,
    val filteringEnabled: Boolean = true,
    val groupAppsByLetter: Boolean = true,
    val excludedApps: Set<String> = emptySet(),
    val mtu: Int = DEFAULT_MTU,
    val ipv6: Boolean = false,
    val icmpReply: Boolean = true,
    // Local network ranges stay off the tun - see domain/LanRoutes.
    val bypassLan: Boolean = true
) {
    companion object {
        const val DEFAULT_MTU = 1350
        const val MIN_MTU = 576
        const val MAX_MTU = 9000
        const val DEFAULT_IPV6 = false
    }
}

data class AutoLaunchSettings(
    val enabled: Boolean = false,
    val checkUrl: String = "https://www.google.com",
    val intervalMinutes: Int = 15
)

/**
 * The watchdogs' (CoreService, XrayService) restart policy. [eternal]: no attempt limit - past the
 * regular limit the wait between attempts keeps doubling up to [maxIntervalMinutes], and a failed
 * start is retried too instead of ending the session (except what retrying can't fix: an invalid
 * config, a kernel not built for the device).
 */
data class WatchdogSettings(
    val eternal: Boolean = false,
    val maxIntervalMinutes: Int = DEFAULT_MAX_INTERVAL_MINUTES
) {
    val maxIntervalMs: Long
        get() = maxIntervalMinutes.coerceIn(
            MIN_MAX_INTERVAL_MINUTES,
            MAX_MAX_INTERVAL_MINUTES
        ) * 60_000L

    companion object {
        const val DEFAULT_MAX_INTERVAL_MINUTES = 15
        const val MIN_MAX_INTERVAL_MINUTES = 1
        const val MAX_MAX_INTERVAL_MINUTES = 1440

        // Past the regular limit: 30s, 1m, 2m, 4m... up to [maxIntervalMs].
        fun eternalDelayMs(attemptsPastLimit: Int, maxIntervalMs: Long): Long =
            (30_000L shl (attemptsPastLimit - 1).coerceIn(0, 16)).coerceAtMost(maxIntervalMs)
    }
}

data class Subscription(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("url") val url: String,
    @SerializedName("description") val description: String? = null,
    @SerializedName("updatedAt") val updatedAt: Long = 0,
    @SerializedName("bytesUsed") val bytesUsed: Long = 0,
    @SerializedName("bytesTotal") val bytesTotal: Long = 0,
    // When the subscription runs out, epoch millis; 0 = not given.
    @SerializedName("expiresAt") val expiresAt: Long = 0,
    // When the traffic quota resets (a daily/monthly limit), epoch millis; 0 = not given.
    @SerializedName("refillAt") val refillAt: Long = 0,
    // The provider's notice and links (the panels' Announce / Support-Url / Profile-Web-Page-Url).
    @SerializedName("announce") val announce: String? = null,
    @SerializedName("supportUrl") val supportUrl: String? = null,
    @SerializedName("webPageUrl") val webPageUrl: String? = null,
    // Where to write to the provider (INCY's support-email).
    @SerializedName("supportEmail") val supportEmail: String? = null,
    @SerializedName("autoUpdate") val autoUpdate: Boolean = false,
    @SerializedName("updateIntervalMinutes") val updateIntervalMinutes: Int = 1440, // Default 24h
    @SerializedName("activeProfileId") val activeProfileId: String? = null,
    @SerializedName("onlyUpdateIfSelected") val onlyUpdateIfSelected: Boolean = false,
    @SerializedName("requireTunnelForUpdate") val requireTunnelForUpdate: Boolean = false,
    @SerializedName("pinned") val pinned: Boolean = false,
    @SerializedName("collapsed") val collapsed: Boolean = false,
    @SerializedName("sortMode") val sortMode: String = SORT_SERVER,
    // The user picked [sortMode] themselves - the provider's (INCY's sort-order) no longer applies.
    @SerializedName("sortChosen") val sortChosen: Boolean = false,
    // Its profiles whose last check failed (ProfileManager.PING_FAILED) left out of the list -
    // kept, not deleted: a refresh would bring deleted ones back, and a later check that gets
    // through shows them again.
    @SerializedName("hideUnavailable") val hideUnavailable: Boolean = false,
    // The User-Agent it's fetched with: null - automatic, see SubscriptionUserAgents.
    @SerializedName("userAgent") val userAgent: String? = null,
    // The app settings it sends (SubscriptionSettings.KEYS, raw, lowercase keys) as of its last
    // refresh - in effect only with [settingsAllowed], while one of its profiles is selected.
    @SerializedName("managedSettings") val managedSettings: Map<String, String>? = null,
    // The user's consent to [managedSettings]; [settingsAsked] once they've answered, so the
    // home screen's question comes up once per subscription.
    @SerializedName("settingsAllowed") val settingsAllowed: Boolean = false,
    @SerializedName("settingsAsked") val settingsAsked: Boolean = false,
    // The provider's backup address (Happ's fallback-url header): fetched when [url] fails.
    @SerializedName("fallbackUrl") val fallbackUrl: String? = null,
    // Fetched without the device's HWID (DeviceHwid) - the user's choice; sent by default.
    @SerializedName("hwidDisabled") val hwidDisabled: Boolean = false,
    // The provider requires it (Happ's subscription-always-hwid-enable): sent whatever
    // [hwidDisabled] says, as of its last refresh.
    @SerializedName("hwidRequired") val hwidRequired: Boolean = false,
    // Where its announce leads (INCY's announce-url).
    @SerializedName("announceUrl") val announceUrl: String? = null,
    // The provider's message block and its word that the subscription runs out (ProviderNotices).
    @SerializedName("banner") val banner: ProviderBanner? = null,
    @SerializedName("expiryNotice") val expiryNotice: ExpiryNotice? = null,
    // A notification a day in its last 3 (Happ's notification-subs-expire); [expiryNotifiedAt] -
    // when the last one went out.
    @SerializedName("notifyExpiry") val notifyExpiry: Boolean = false,
    @SerializedName("expiryNotifiedAt") val expiryNotifiedAt: Long = 0
) {
    /** Whether it's fetched with the device's HWID. */
    val sendsHwid: Boolean get() = hwidRequired || !hwidDisabled

    /** What it sets, parsed - empty when it sends nothing. */
    val settings: SubscriptionSettings get() = SubscriptionSettings.from(managedSettings)

    /** Its settings, when the user allowed them and there are any. */
    val settingsInEffect: SubscriptionSettings?
        get() = if (settingsAllowed) settings.takeIf { !it.isEmpty } else null

    /**
     * Gson builds this without its constructor, so a field missing from JSON saved by an older
     * version comes back null despite its non-null type and default - copy() then throws on it.
     * Fills those in; the explicit argument keeps copy() from reading the null one.
     */
    @Suppress("SENSELESS_COMPARISON")
    fun withDefaults(): Subscription =
        if (sortMode == null) copy(sortMode = SORT_SERVER) else this

    companion object {
        const val SORT_SERVER = "server"
        const val SORT_PING = "ping"
        const val SORT_NAME = "name"
    }
}

data class ProfileBundle(
    @SerializedName("version") val version: Int = 1,
    @SerializedName("name") val name: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("profiles") val profiles: List<Profile> = emptyList(),
    @SerializedName("updatedAt") val updatedAt: Long? = null,
    @SerializedName("bytesUsed") val bytesUsed: Long? = null,
    @SerializedName("bytesTotal") val bytesTotal: Long? = null,
    // Epoch millis, like updatedAt.
    @SerializedName("expiresAt") val expiresAt: Long? = null,
    @SerializedName("refillAt") val refillAt: Long? = null,
    @SerializedName("announce") val announce: String? = null,
    @SerializedName("supportUrl") val supportUrl: String? = null,
    @SerializedName("webPageUrl") val webPageUrl: String? = null,
    @SerializedName(
        "recommendedProfileId",
        alternate = ["activeProfileId"]
    ) val recommendedProfileId: String? = null,
    @SerializedName("updateIntervalMinutes") val updateIntervalMinutes: Int? = null,
    @SerializedName("onlyUpdateIfSelected") val onlyUpdateIfSelected: Boolean? = null,
    // App settings the subscription sets ({"vpn-enable": true, ...}) - see SubscriptionSettings.
    // Any element: a "settings" of another shape in some panel's JSON mustn't fail the bundle.
    @SerializedName("settings") val settings: com.google.gson.JsonElement? = null
)
