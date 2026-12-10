package com.wireturn.app.data

import com.google.gson.JsonElement
import com.wireturn.app.domain.RoutingProfile

/** [settings] of the selected profile's subscription, in effect - see AppPreferences. */
data class ActiveSubscriptionSettings(
    val subscriptionName: String,
    val settings: SubscriptionSettings
)

/**
 * The app settings a subscription sets while one of its profiles is selected (INCY's model: they
 * are laid over the user's own, which stay as they are - another subscription's profile, or this
 * one deleted, and the user's are back). Only with the user's consent: Subscription.settingsAllowed.
 *
 * Sent like the panels' Profile-Title & co: a response header, a "#key: value" line in a text
 * body, or a "settings" object in a ProfileBundle - the headers win. Key names are Happ's where
 * the meaning is the same, so one provider config serves both apps. A flag is on with "1" or
 * "true", off with anything else; a blank value leaves the setting to the user.
 */
data class SubscriptionSettings(
    val vpnEnabled: Boolean? = null,
    val perAppMode: PerAppMode? = null,
    // INCY's per-app-proxy-enable: the per-app mode on or off, its kind left to [perAppMode].
    val perAppEnabled: Boolean? = null,
    val perAppList: Set<String>? = null,
    val routing: RoutingProfile? = null,
    val routingEnabled: Boolean? = null,
    val fragment: Boolean? = null,
    // Its parts (FragmentParams), each only when valid.
    val fragmentPackets: String? = null,
    val fragmentLength: String? = null,
    val fragmentDelay: String? = null,
    // The server's domain through DoH (ServerResolveParams), each part only when valid.
    val serverResolve: Boolean? = null,
    val serverResolveDoh: String? = null,
    val serverResolveIp: String? = null,
    // Junk UDP packets before the first one (NoiseParams): the -noise JSON built from its keys.
    val noise: Boolean? = null,
    val noisePackets: String? = null,
    val dpiBypass: Boolean? = null,
    val dpiBypassArgs: String? = null,
    val dpiBypassRoute: String? = null,
    val watchdogEternal: Boolean? = null,
    val bypassLan: Boolean? = null,
    val ipv6: Boolean? = null,
    val watchdogMaxInterval: Int? = null,
    val waitForNetwork: Boolean? = null,
    val reloadOnNetworkChange: Boolean? = null
) {
    enum class PerAppMode {
        /** Every app through the VPN. */
        OFF,

        /** Only the listed apps through the VPN. */
        ON,

        /** Every app but the listed ones. */
        BYPASS
    }

    /** Which settings it sets, for the consent dialog and the screens' notes. */
    val keys: List<Key> = buildList {
        if (vpnEnabled != null) add(Key.VPN)
        if (perAppMode != null || perAppEnabled != null || perAppList != null) add(Key.PER_APP)
        if (routing != null || routingEnabled != null) add(Key.ROUTING)
        if (fragment != null || fragmentPackets != null || fragmentLength != null || fragmentDelay != null) {
            add(Key.FRAGMENT)
        }
        if (serverResolve != null || serverResolveDoh != null || serverResolveIp != null) add(Key.SERVER_RESOLVE)
        if (noise != null || noisePackets != null) add(Key.NOISE)
        if (dpiBypass != null || dpiBypassArgs != null || dpiBypassRoute != null) add(Key.DPI_BYPASS)
        if (watchdogEternal != null || watchdogMaxInterval != null) add(Key.WATCHDOG)
        if (bypassLan != null) add(Key.LAN)
        if (ipv6 != null) add(Key.IPV6)
        if (waitForNetwork != null) add(Key.WAIT_FOR_NETWORK)
        if (reloadOnNetworkChange != null) add(Key.RELOAD_ON_NETWORK_CHANGE)
    }

    val isEmpty: Boolean get() = keys.isEmpty()

    /** The routing profile in effect: none when routing is turned off, whatever profile came with it. */
    val effectiveRouting: RoutingProfile? get() = routing?.takeIf { routingEnabled != false }

    /** The groups the settings screens show what a subscription sets in. */
    enum class Key {
        VPN, PER_APP, ROUTING, FRAGMENT, SERVER_RESOLVE, NOISE, DPI_BYPASS, WATCHDOG,
        LAN, IPV6, WAIT_FOR_NETWORK, RELOAD_ON_NETWORK_CHANGE
    }

    fun applyTo(v: VpnSettings): VpnSettings {
        var out = v
        vpnEnabled?.let { out = out.copy(enabled = it) }
        when (perAppMode) {
            PerAppMode.OFF -> out = out.copy(filteringEnabled = false)
            PerAppMode.ON -> out = out.copy(filteringEnabled = true, bypassMode = false)
            PerAppMode.BYPASS -> out = out.copy(filteringEnabled = true, bypassMode = true)
            null -> {}
        }
        // Off wins over a mode sent with it; on alone keeps the user's kind of list.
        perAppEnabled?.let { out = out.copy(filteringEnabled = it) }
        perAppList?.let { out = out.copy(excludedApps = it) }
        bypassLan?.let { out = out.copy(bypassLan = it) }
        ipv6?.let { out = out.copy(ipv6 = it) }
        return out
    }

    fun applyTo(x: XraySettings): XraySettings {
        var out = x
        // The routing profile's DNS - its rules go to the routing rules (applyTo(RoutingSettings)).
        if (routingEnabled != false) routing?.let { r ->
            r.remoteDnsIp?.let { out = out.copy(dns = it) }
            r.fakeDns?.let { out = out.copy(fakeDns = it) }
        }
        fragment?.let { out = out.copy(fragment = it) }
        fragmentPackets?.let { out = out.copy(fragmentPackets = it) }
        fragmentLength?.let { out = out.copy(fragmentLength = it) }
        fragmentDelay?.let { out = out.copy(fragmentDelay = it) }
        serverResolve?.let { out = out.copy(serverResolve = it) }
        serverResolveDoh?.let { out = out.copy(serverResolveDoh = it) }
        serverResolveIp?.let { out = out.copy(serverResolveIp = it) }
        noise?.let { out = out.copy(noise = it) }
        noisePackets?.let { out = out.copy(noisePackets = it) }
        dpiBypass?.let { out = out.copy(dpiBypass = it) }
        dpiBypassArgs?.let { out = out.copy(dpiBypassArgs = it) }
        reloadOnNetworkChange?.let { out = out.copy(reloadOnNetworkChange = it) }
        return out
    }

    /**
     * The routing rules while it's in effect. Routing off wins over a profile sent with it:
     * everything into the tunnel. A profile replaces the user's rules, as the import does - the
     * geo files it names stay the installed ones: switching those takes a download, not a
     * profile switch. The user's ByeDPI rules stay either way, unless it sends ByeDPI's sites.
     */
    fun applyTo(r: com.wireturn.app.domain.RoutingSettings): com.wireturn.app.domain.RoutingSettings {
        var out = r
        if (routingEnabled == false) {
            out = com.wireturn.app.domain.RoutingSettings().withDpiRulesOf(r)
        } else routing?.let { profile ->
            out = com.wireturn.app.domain.RoutingSettings.fromProfile(profile).withDpiRulesOf(r)
        }
        dpiBypassRoute?.let { out = out.withDpiRoute(it) }
        return out
    }

    fun applyTo(w: WatchdogSettings): WatchdogSettings {
        var out = w
        watchdogEternal?.let { out = out.copy(eternal = it) }
        watchdogMaxInterval?.let { out = out.copy(maxIntervalMinutes = it) }
        return out
    }

    /** The "wait for the network" setting - see AppPreferences.waitForNetworkFlow. */
    fun applyWaitForNetwork(user: Boolean): Boolean = waitForNetwork ?: user

    companion object {
        const val VPN_ENABLE = "vpn-enable"
        const val PER_APP_MODE = "per-app-proxy-mode"
        const val PER_APP_LIST = "per-app-proxy-list"

        /** INCY's: the per-app mode on or off - its "proxy" mode is Happ's "on". */
        const val PER_APP_ENABLE = "per-app-proxy-enable"

        /** Happ's: every app but the listed ones selected - the mode's meaning turned around. */
        const val PER_APP_LIST_INVERT = "per-app-proxy-list-invert"

        /** Happ's name for the list that replaces the user's - as [PER_APP_LIST] does here. */
        const val PER_APP_LIST_SET = "per-app-proxy-list-set"
        const val ROUTING = "routing"
        const val ROUTING_ENABLE = "routing-enable"
        const val FRAGMENTATION_ENABLE = "fragmentation-enable"
        const val FRAGMENTATION_PACKETS = "fragmentation-packets"
        const val FRAGMENTATION_LENGTH = "fragmentation-length"
        const val FRAGMENTATION_INTERVAL = "fragmentation-interval"
        const val SERVER_RESOLVE_ENABLE = "server-address-resolve-enable"
        const val SERVER_RESOLVE_DOH = "server-address-resolve-dns-domain"
        const val SERVER_RESOLVE_IP = "server-address-resolve-dns-ip"
        const val NOISES_ENABLE = "noises-enable"

        /** INCY's name for the packet's type ([NOISES_PACKET_TYPE] is Happ's) - rand among them. */
        const val NOISES_TYPE = "noises-type"
        const val NOISES_PACKET_TYPE = "noises-packet-type"
        const val NOISES_PACKET = "noises-packet"
        const val NOISES_DELAY = "noises-delay"
        const val NOISES_RAND = "noises-rand"
        const val NOISES_RAND_RANGE = "noises-rand-range"
        const val DPI_BYPASS_ENABLE = "dpi-bypass-enable"
        const val DPI_BYPASS_ARGS = "dpi-bypass-args"
        const val DPI_BYPASS_ROUTE = "dpi-bypass-route"
        const val WATCHDOG_ETERNAL = "watchdog-eternal"
        const val EXCLUDE_LOCAL_NETWORKS = "exclude-local-networks-enable"
        const val IPV6_ENABLE = "ipv6-enable"
        const val WATCHDOG_MAX_INTERVAL = "watchdog-max-interval"
        const val WAIT_FOR_NETWORK = "wait-for-network"
        const val RELOAD_ON_NETWORK_CHANGE = "reload-on-network-change"

        /** Not an app setting: the subscription's own backup URL, see Subscription.fallbackUrl. */
        const val FALLBACK_URL = "fallback-url"

        /** Not an app setting either: the subscription's new address, replacing its URL for good. */
        const val NEW_URL = "new-url"

        /** Nor this: its HWID is sent even if the user turned that off (Subscription.hwidRequired). */
        const val ALWAYS_HWID = "subscription-always-hwid-enable"

        /** INCY's order for its servers: ping, name or none (its own) - see [sortModeOf]. */
        const val SORT_ORDER = "sort-order"

        /** INCY's support address, for a mail button - see [supportEmailOf]. */
        const val SUPPORT_EMAIL = "support-email"

        /** The subscription's own keys, taken without the user's consent - they touch only it. */
        val SUBSCRIPTION_KEYS =
            listOf(FALLBACK_URL, NEW_URL, ALWAYS_HWID, SORT_ORDER, SUPPORT_EMAIL) + ProviderNotices.KEYS

        val KEYS = listOf(
            VPN_ENABLE, PER_APP_MODE, PER_APP_ENABLE, PER_APP_LIST, PER_APP_LIST_INVERT,
            PER_APP_LIST_SET, ROUTING, ROUTING_ENABLE, FRAGMENTATION_ENABLE, FRAGMENTATION_PACKETS,
            FRAGMENTATION_LENGTH, FRAGMENTATION_INTERVAL, SERVER_RESOLVE_ENABLE, SERVER_RESOLVE_DOH,
            SERVER_RESOLVE_IP, NOISES_ENABLE, NOISES_TYPE, NOISES_PACKET_TYPE, NOISES_PACKET,
            NOISES_DELAY, NOISES_RAND, NOISES_RAND_RANGE,
            DPI_BYPASS_ENABLE, DPI_BYPASS_ARGS, DPI_BYPASS_ROUTE, WATCHDOG_ETERNAL,
            EXCLUDE_LOCAL_NETWORKS, IPV6_ENABLE, WATCHDOG_MAX_INTERVAL, WAIT_FOR_NETWORK,
            RELOAD_ON_NETWORK_CHANGE
        )

        /** Everything a subscription may send: its app settings and its own addresses. */
        val ALL_KEYS = (KEYS + SUBSCRIPTION_KEYS).toSet()

        private val EMAIL = Regex("""^[^\s@:/?#]+@[^\s@:/?#]+\.[^\s@:/?#]+$""")

        /** [SORT_ORDER]'s value as a Subscription.sortMode, or null when it's none of them. */
        fun sortModeOf(value: String?): String? = when (value?.trim()?.lowercase()) {
            "ping" -> Subscription.SORT_PING
            "name" -> Subscription.SORT_NAME
            "none" -> Subscription.SORT_SERVER
            else -> null
        }

        /** [SUPPORT_EMAIL]'s value when it's an address (no more than one, nothing past it). */
        fun supportEmailOf(value: String?): String? =
            value?.trim()?.removePrefix("mailto:")?.takeIf { it.length <= 254 && EMAIL.matches(it) }

        private val PACKAGE = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")

        /** The package names in [value] (commas, spaces or lines between), or null for none. */
        fun packagesOf(value: String?): Set<String>? = value?.split(Regex("[,\\s]+"))
            ?.map { it.trim() }?.filter { PACKAGE.matches(it) }?.toSet()
            ?.takeIf { it.isNotEmpty() }

        /** [raw]: the keys as sent, lowercase - see Subscription.managedSettings. */
        fun from(raw: Map<String, String>?): SubscriptionSettings {
            if (raw.isNullOrEmpty()) return SubscriptionSettings()
            fun value(key: String) = raw[key]?.trim()?.takeIf { it.isNotEmpty() }
            fun flag(key: String) =
                value(key)?.let { it == "1" || it.equals("true", ignoreCase = true) }
            return SubscriptionSettings(
                vpnEnabled = flag(VPN_ENABLE),
                perAppMode = perAppModeOf(raw),
                perAppEnabled = flag(PER_APP_ENABLE),
                perAppList = packagesOf(value(PER_APP_LIST_INVERT))
                    ?: packagesOf(value(PER_APP_LIST)) ?: packagesOf(value(PER_APP_LIST_SET)),
                routing = value(ROUTING)?.let(RoutingProfile::parse),
                routingEnabled = flag(ROUTING_ENABLE),
                fragment = flag(FRAGMENTATION_ENABLE),
                fragmentPackets = value(FRAGMENTATION_PACKETS)?.lowercase()
                    ?.takeIf(FragmentParams::isValidPackets),
                fragmentLength = value(FRAGMENTATION_LENGTH)?.takeIf(FragmentParams::isValidLength),
                fragmentDelay = value(FRAGMENTATION_INTERVAL)?.takeIf(FragmentParams::isValidDelay),
                serverResolve = flag(SERVER_RESOLVE_ENABLE),
                serverResolveDoh = value(SERVER_RESOLVE_DOH)?.takeIf(ServerResolveParams::isValidDoh),
                serverResolveIp = value(SERVER_RESOLVE_IP)?.takeIf(ServerResolveParams::isValidIp),
                noise = flag(NOISES_ENABLE),
                noisePackets = NoiseParams.fromProvider(
                    type = value(NOISES_PACKET_TYPE) ?: value(NOISES_TYPE),
                    packet = value(NOISES_PACKET),
                    delay = value(NOISES_DELAY),
                    rand = value(NOISES_RAND),
                    randRange = value(NOISES_RAND_RANGE)
                ),
                dpiBypass = flag(DPI_BYPASS_ENABLE),
                // ByeDpi.userArgs drops what would take over the process, as for the user's own.
                dpiBypassArgs = value(DPI_BYPASS_ARGS),
                dpiBypassRoute = value(DPI_BYPASS_ROUTE),
                watchdogEternal = flag(WATCHDOG_ETERNAL),
                bypassLan = flag(EXCLUDE_LOCAL_NETWORKS),
                ipv6 = flag(IPV6_ENABLE),
                // Minutes, in the range the settings screen takes.
                watchdogMaxInterval = value(WATCHDOG_MAX_INTERVAL)?.toIntOrNull()?.takeIf {
                    it in WatchdogSettings.MIN_MAX_INTERVAL_MINUTES..WatchdogSettings.MAX_MAX_INTERVAL_MINUTES
                },
                waitForNetwork = flag(WAIT_FOR_NETWORK),
                reloadOnNetworkChange = flag(RELOAD_ON_NETWORK_CHANGE)
            )
        }

        // Happ's on/off/bypass, INCY's proxy (Happ's on); an inverted list turns on and bypass
        // around - "all but these" through the tunnel is these bypassing it.
        private fun perAppModeOf(raw: Map<String, String>): PerAppMode? {
            val mode = when (raw[PER_APP_MODE]?.trim()?.lowercase()) {
                "off" -> PerAppMode.OFF
                "on", "proxy" -> PerAppMode.ON
                "bypass" -> PerAppMode.BYPASS
                else -> null
            }
            if (packagesOf(raw[PER_APP_LIST_INVERT]) == null) return mode
            return when (mode) {
                PerAppMode.ON, null -> PerAppMode.BYPASS
                PerAppMode.BYPASS -> PerAppMode.ON
                PerAppMode.OFF -> PerAppMode.OFF
            }
        }

        /**
         * A ProfileBundle's "settings" object as the raw keys: strings and numbers as they are,
         * booleans as "true"/"false", arrays joined with commas. Keys WireTurn doesn't read are
         * dropped; anything not an object is no settings at all.
         */
        fun rawFromJson(element: JsonElement?): Map<String, String> {
            if (element == null || !element.isJsonObject) return emptyMap()
            return element.asJsonObject.entrySet().mapNotNull { (k, v) ->
                val key = k.trim().lowercase()
                if (key !in ALL_KEYS) return@mapNotNull null
                val value = when {
                    v.isJsonPrimitive -> v.asJsonPrimitive.asString
                    v.isJsonArray -> v.asJsonArray.filter { it.isJsonPrimitive }
                        .joinToString(",") { it.asJsonPrimitive.asString }
                    // A routing profile may come as its JSON object.
                    v.isJsonObject && key == ROUTING -> v.toString()
                    else -> null
                }
                value?.let { key to it }
            }.toMap()
        }
    }
}
