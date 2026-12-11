package com.wireturn.app.domain

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID

/** Where a rule sends what it matches - vless-client's -routing "action". */
enum class RouteAction(val json: String) {
    PROXY("proxy"),
    DIRECT("direct"),
    BLOCK("block"),

    /** Through ByeDPI while vless-client's check finds it working, else on to the next rules. */
    DPI("dpi");

    companion object {
        fun of(json: String?): RouteAction? = entries.find { it.json.equals(json, ignoreCase = true) }
    }
}

enum class RouteNetwork(val json: String) { TCP("tcp"), UDP("udp") }

/** The protocols Xray's sniffers name - see vless-client's README, "Ordered routing rules". */
enum class RouteProtocol(val json: String) { HTTP("http"), TLS("tls"), QUIC("quic"), BITTORRENT("bittorrent") }

/**
 * One rule of vless-client's -routing file. Conditions of different kinds must all match, the
 * values of one kind are alternatives - except [domains] and [ips], which together mean "any of
 * these sites or addresses" (vless-client splits such a rule in two).
 */
data class RoutingRule(
    val id: String = newId(),
    val name: String = "",
    val enabled: Boolean = true,
    val action: RouteAction = RouteAction.DIRECT,
    val domains: List<String> = emptyList(),
    val ips: List<String> = emptyList(),
    // Xray's port syntax: "443", "80,443", "1000-2000". Blank: any.
    val ports: String = "",
    // Empty (or both): any.
    val networks: Set<RouteNetwork> = emptySet(),
    val protocols: Set<RouteProtocol> = emptySet()
) {
    val hasConditions: Boolean
        get() = domains.isNotEmpty() || ips.isNotEmpty() || ports.isNotBlank() ||
                networks.isNotEmpty() || protocols.isNotEmpty()

    /** A ByeDPI rule with no conditions: vless-client's built-in YouTube and Discord list. */
    val usesBuiltInDpiList: Boolean get() = action == RouteAction.DPI && !hasConditions

    /** Sites and addresses as one list, as the editor shows them: domains first. */
    val entries: List<String> get() = domains + ips

    /** Whether vless-client takes it: a condition (ByeDPI's may go without), each one well formed. */
    val isValid: Boolean
        get() = (hasConditions || action == RouteAction.DPI) &&
                domains.all(RoutingEntries::isValidDomain) && ips.all(RoutingEntries::isValidIp) &&
                (ports.isBlank() || RoutingEntries.isValidPorts(ports))

    /** The rule alone, id and switch included - for handing it to the editor and back. */
    fun toJson(): String = toJsonObject(withIds = true).toString()

    internal fun toJsonObject(withIds: Boolean) = JsonObject().apply {
        if (withIds) {
            addProperty("id", id)
            addProperty("enabled", enabled)
        }
        if (name.isNotBlank()) addProperty("name", name)
        addProperty("action", action.json)
        if (domains.isNotEmpty()) add("domain", domains.toJsonArray())
        if (ips.isNotEmpty()) add("ip", ips.toJsonArray())
        if (ports.isNotBlank()) addProperty("port", ports)
        // Both is no condition at all.
        if (networks.size == 1) addProperty("network", networks.first().json)
        if (protocols.isNotEmpty()) {
            add("protocol", RouteProtocol.entries.filter { it in protocols }.map { it.json }.toJsonArray())
        }
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        /** A rule [toJson] wrote - as it is, a new one without conditions too. */
        fun fromJson(json: String?): RoutingRule? {
            if (json.isNullOrBlank()) return null
            return runCatching { JsonParser.parseString(json) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject?.let(::parse)
        }

        internal fun parse(o: JsonObject): RoutingRule? {
            val action = RouteAction.of(o.string("action")) ?: return null
            val networks = o.string("network")?.split(',')?.mapNotNull { n ->
                RouteNetwork.entries.find { it.json == n.trim().lowercase() }
            }?.toSet().orEmpty()
            return RoutingRule(
                id = o.string("id")?.takeIf { it.isNotBlank() } ?: newId(),
                name = o.string("name").orEmpty(),
                enabled = o.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
                action = action,
                domains = o.strings("domain"),
                ips = o.strings("ip"),
                ports = o.get("port")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty(),
                networks = if (networks.size == RouteNetwork.entries.size) emptySet() else networks,
                protocols = o.strings("protocol").mapNotNull { p ->
                    RouteProtocol.entries.find { it.json == p.lowercase() }
                }.toSet()
            )
        }

        /** A rule for the comma- or line-separated [list] of sites and addresses, or null when it's empty. */
        fun forList(action: RouteAction, list: String, name: String = "", id: String = newId()): RoutingRule? {
            val (domains, ips) = RoutingEntries.split(RoutingEntries.parse(list))
            if (domains.isEmpty() && ips.isEmpty()) return null
            return RoutingRule(id = id, name = name, action = action, domains = domains, ips = ips)
        }
    }
}

/**
 * The routing rules: first match wins, [defaultAction] (PROXY or DIRECT) takes the rest. Stored
 * as vless-client's -routing JSON plus each rule's id.
 */
data class RoutingSettings(
    val rules: List<RoutingRule> = emptyList(),
    val defaultAction: RouteAction = RouteAction.PROXY,
    // The preset last picked (its key), told apart this way from another one with the same rules.
    val preset: String? = null
) {
    val dpiRules: List<RoutingRule> get() = rules.filter { it.action == RouteAction.DPI }

    /** Whether ByeDPI has anything to do: an enabled rule sending traffic through it. */
    val usesDpi: Boolean get() = rules.any { it.enabled && it.action == RouteAction.DPI }

    fun toJson(): String = toJsonObject(withIds = true, includeDpi = true).toString()

    /**
     * The -routing file vless-client reads: enabled rules only, ByeDPI's only with [includeDpi]
     * (vless-client would just skip them, with a warning, when ByeDPI isn't running).
     */
    fun toVlessClientJson(includeDpi: Boolean): String =
        toJsonObject(withIds = false, includeDpi = includeDpi).toString()

    private fun toJsonObject(withIds: Boolean, includeDpi: Boolean) = JsonObject().apply {
        addProperty("default", defaultAction.json)
        if (withIds) preset?.let { addProperty("preset", it) }
        add("rules", JsonArray().apply {
            for (rule in rules) {
                if (!withIds && !rule.enabled) continue
                if (!includeDpi && rule.action == RouteAction.DPI) continue
                add(rule.toJsonObject(withIds))
            }
        })
    }

    /** [source]'s ByeDPI rules in place of these ones: after the leading block rules, as before rules existed. */
    fun withDpiRulesOf(source: RoutingSettings): RoutingSettings {
        val others = rules.filter { it.action != RouteAction.DPI }
        val at = others.indexOfFirst { it.action != RouteAction.BLOCK }.takeIf { it != -1 } ?: others.size
        return copy(rules = others.take(at) + source.dpiRules + others.drop(at))
    }

    /**
     * ByeDPI's sites as [route] (the old field's, a subscription's): one rule in place of the
     * ByeDPI ones - where the first of them was, else after the block rules. Blank: the built-in list.
     */
    fun withDpiRoute(route: String): RoutingSettings {
        val (domains, ips) = RoutingEntries.split(RoutingEntries.parse(route))
        val first = dpiRules.firstOrNull()
        val rule = RoutingRule(
            id = first?.id ?: "sub-dpi",
            name = first?.name.orEmpty(),
            action = RouteAction.DPI,
            domains = domains,
            ips = ips
        )
        val firstAt = rules.indexOfFirst { it.action == RouteAction.DPI }
        if (firstAt != -1) {
            val out = rules.toMutableList()
            out[firstAt] = rule
            return copy(rules = out.filterIndexed { i, r -> i == firstAt || r.action != RouteAction.DPI })
        }
        return copy(rules = rules + rule).withDpiRulesOf(RoutingSettings(listOf(rule)))
    }

    companion object {
        /** Stored rules, or null when [json] isn't any - rules vless-client wouldn't take are left out. */
        fun fromJson(json: String?): RoutingSettings? {
            if (json.isNullOrBlank()) return null
            val obj = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val default = RouteAction.of(obj.string("default"))
                ?.takeIf { it == RouteAction.PROXY || it == RouteAction.DIRECT } ?: RouteAction.PROXY
            val rules = obj.get("rules")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject?.let(RoutingRule::parse) }
                ?.filter { it.isValid }
                .orEmpty()
            // Two rules with one id would edit as one.
            val seen = HashSet<String>()
            return RoutingSettings(
                rules = rules.map { if (seen.add(it.id)) it else it.copy(id = RoutingRule.newId()) },
                defaultAction = default,
                preset = obj.string("preset")
            )
        }

        /**
         * The rules the old fields made: blocked, then ByeDPI's (always there - blank is its
         * built-in list), then direct - the order vless-client applied them in.
         */
        // Fixed ids, as fromProfile's and withDpiRoute's: these are made anew on every read of the
        // settings, and new ids each time made them differ - Xray restarted on any write to them.
        fun fromLegacy(routeDirect: String, routeBlock: String, dpiRoute: String): RoutingSettings =
            RoutingSettings(
                listOfNotNull(
                    RoutingRule.forList(RouteAction.BLOCK, routeBlock, id = "legacy-block"),
                    RoutingRule.forList(RouteAction.DPI, dpiRoute, id = "legacy-dpi")
                        ?: RoutingRule(id = "legacy-dpi", action = RouteAction.DPI),
                    RoutingRule.forList(RouteAction.DIRECT, routeDirect, id = "legacy-direct")
                )
            )

        /**
         * A Happ/INCY routing profile as rules: blocked, proxied, direct. GlobalProxy off is
         * "only the proxied lists through the tunnel" - the rest goes direct.
         */
        fun fromProfile(profile: RoutingProfile): RoutingSettings {
            fun rule(action: RouteAction, domains: List<String>, ips: List<String>) =
                RoutingRule(id = "sub-${action.json}", action = action, domains = domains, ips = ips)
                    .takeIf { domains.isNotEmpty() || ips.isNotEmpty() }
            return RoutingSettings(
                rules = listOfNotNull(
                    rule(RouteAction.BLOCK, profile.blockSites, profile.blockIp),
                    rule(RouteAction.PROXY, profile.proxySites, profile.proxyIp),
                    rule(RouteAction.DIRECT, profile.directSites, profile.directIp)
                ),
                defaultAction = if (profile.globalProxy == false) RouteAction.DIRECT else RouteAction.PROXY
            )
        }

    }
}

private fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString

// An array of strings or one comma-separated string, as people write them by hand.
private fun JsonObject.strings(key: String): List<String> {
    val v = get(key) ?: return emptyList()
    val items = when {
        v.isJsonArray -> v.asJsonArray.mapNotNull { it.takeIf(JsonElement::isJsonPrimitive)?.asString }
        v.isJsonPrimitive -> v.asString.split(',')
        else -> emptyList()
    }
    return items.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

private fun List<String>.toJsonArray() = JsonArray().also { a -> forEach(a::add) }

/** The sites, addresses and ports a rule names, as people type them. */
object RoutingEntries {
    /** [text] as entries: separated by commas, spaces or lines. */
    fun parse(text: String): List<String> =
        text.split(',', '\n', ' ', '\t', '\r').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** [entries] as domains and addresses - geoip:, IPs and CIDRs are addresses, as vless-client splits them. */
    fun split(entries: List<String>): Pair<List<String>, List<String>> = entries.partition { !isAddress(it) }

    fun isAddress(entry: String): Boolean =
        entry.startsWith("geoip:", ignoreCase = true) || isIpOrCidr(entry)

    fun isValidDomain(entry: String): Boolean =
        entry.isNotBlank() && entry.none { it.isWhitespace() || it == ',' } && !isAddress(entry)

    fun isValidIp(entry: String): Boolean = when {
        entry.startsWith("geoip:", ignoreCase = true) -> entry.length > "geoip:".length
        entry.startsWith("ext:", ignoreCase = true) -> entry.length > "ext:".length
        else -> isIpOrCidr(entry)
    }

    /** Xray's port list: "443", "80,443", "1000-2000" - each 1..65535, a range not backwards. */
    fun isValidPorts(spec: String): Boolean {
        val parts = spec.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() }) return false
        return parts.all { part ->
            val bounds = part.split('-').map { it.trim() }
            val nums = bounds.map { it.toIntOrNull()?.takeIf { n -> n in 1..65535 } ?: return@all false }
            when (nums.size) {
                1 -> true
                2 -> nums[0] <= nums[1]
                else -> false
            }
        }
    }

    /**
     * An entry vless-client would reject or misread: an empty geosite:/geoip:, or one shaped like
     * an address that isn't one ("10.0.0.300", "1.2.3.4/40") - it would go in as a domain.
     */
    fun isMalformed(entry: String): Boolean {
        val lower = entry.lowercase()
        return when {
            lower.startsWith("regexp:") -> entry.length == "regexp:".length
            PREFIXES.any { lower == it } -> true
            PREFIXES.any { lower.startsWith(it) } -> false
            isIpOrCidr(entry) -> false
            else -> '/' in entry || DIGITS_DOTS.matches(entry) ||
                    (entry.count { it == ':' } >= 2 && IPV6_CHARS.matches(entry))
        }
    }

    private val PREFIXES = listOf("geosite:", "geoip:", "domain:", "full:", "keyword:", "ext:")
    private val DIGITS_DOTS = Regex("""^[0-9.]+$""")

    private val IPV4 = Regex("""^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$""")
    private val IPV6_CHARS = Regex("""^[0-9a-fA-F:.]+$""")

    fun isIpOrCidr(entry: String): Boolean {
        val address = entry.substringBefore('/')
        val prefix = if ('/' in entry) entry.substringAfter('/').toIntOrNull() ?: return false else null
        return when {
            IPV4.matches(address) -> prefix == null || prefix in 0..32
            ':' in address && IPV6_CHARS.matches(address) ->
                // A literal: no lookup happens for one.
                runCatching { java.net.InetAddress.getByName(address) is java.net.Inet6Address }
                    .getOrDefault(false) && (prefix == null || prefix in 0..128)

            else -> false
        }
    }
}
