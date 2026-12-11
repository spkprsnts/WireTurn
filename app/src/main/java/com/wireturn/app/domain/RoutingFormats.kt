package com.wireturn.app.domain

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID

/**
 * A routing rule set saved by the user - their own or an imported one. [routing] holds no ByeDPI
 * rules: those stay the device's own (see RoutingSettings.withDpiRulesOf). [geo]: the geo files
 * its rules are meant for, switched to when it's chosen; null - whichever are installed.
 */
data class SavedRoutingPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val routing: RoutingSettings,
    val geo: GeoResourceSet? = null
) {
    companion object {
        fun listToJson(list: List<SavedRoutingPreset>): String = JsonArray().apply {
            list.forEach { p ->
                add(JsonObject().apply {
                    addProperty("id", p.id)
                    addProperty("name", p.name)
                    add("routing", JsonParser.parseString(p.routing.toJson()))
                    p.geo?.let { add("geo", geoToJson(it, withCustomId = true)) }
                })
            }
        }.toString()

        fun listFromJson(json: String?): List<SavedRoutingPreset> {
            if (json.isNullOrBlank()) return emptyList()
            val array = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            return array.mapNotNull { e ->
                val o = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val routing = RoutingSettings.fromJson(o.get("routing")?.toString()) ?: return@mapNotNull null
                SavedRoutingPreset(
                    id = o.str("id") ?: UUID.randomUUID().toString(),
                    name = o.str("name").orEmpty(),
                    routing = routing,
                    geo = o.get("geo")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::geoFromJson)
                )
            }
        }
    }
}

enum class RoutingFormat { WIRETURN, HAPP, V2RAYNG }

/** What an export left out because its format has no place for it. */
enum class RoutingExportLoss {
    // ByeDPI's rules: never part of a preset, in any format.
    DPI_RULES,

    // Rules with ports, a network or protocols (Happ: only lists of sites and addresses).
    CONDITIONS,

    // The order of rules (Happ: one list per action).
    ORDER,

    // Switched-off rules (Happ: no such thing).
    DISABLED,

    // The geo files' links (v2rayNG: its own geo files).
    GEO
}

/** An export: [text] to copy or share, [fileText] to save as a file, [losses] what it left out. */
data class RoutingExport(val text: String, val fileText: String, val losses: Set<RoutingExportLoss>)

/** A rule set read from one of the formats, with what came along it. */
data class ImportedRouting(
    val format: RoutingFormat,
    val name: String?,
    val routing: RoutingSettings,
    val geoipUrl: String? = null,
    val geositeUrl: String? = null,
    val dns: String? = null,
    val fakeDns: Boolean? = null,
    // Fields it carries that have no counterpart here, as named in it.
    val unsupported: List<String> = emptyList()
)

/**
 * The rule set formats: WireTurn's own (everything), Happ/INCY's routing profile (three lists -
 * see [RoutingProfile]) and v2rayNG's custom rule set (a JSON array of its rule items).
 */
object RoutingFormats {
    private const val WIRETURN_FORMAT = "wireturn-routing"
    private const val HAPP_LINK = "happ://routing/onadd/"
    private val pretty = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val compact = GsonBuilder().disableHtmlEscaping().create()

    fun export(format: RoutingFormat, name: String, routing: RoutingSettings, geo: GeoResourceSet?): RoutingExport {
        val losses = mutableSetOf<RoutingExportLoss>()
        if (routing.dpiRules.isNotEmpty()) losses += RoutingExportLoss.DPI_RULES
        val rules = routing.rules.filter { it.action != RouteAction.DPI }
        return when (format) {
            RoutingFormat.WIRETURN -> {
                val o = JsonObject().apply {
                    addProperty("format", WIRETURN_FORMAT)
                    addProperty("version", 1)
                    if (name.isNotBlank()) addProperty("name", name)
                    addProperty("default", routing.defaultAction.json)
                    add("rules", JsonArray().apply {
                        rules.forEach { r ->
                            add(r.toJsonObject(withIds = false).apply { if (!r.enabled) addProperty("enabled", false) })
                        }
                    })
                    geo?.let { add("geo", geoToJson(it, withCustomId = false)) }
                }
                RoutingExport(compact.toJson(o), pretty.toJson(o), losses)
            }

            RoutingFormat.HAPP -> {
                val kept = rules.filter { r ->
                    when {
                        !r.enabled -> { losses += RoutingExportLoss.DISABLED; false }
                        r.ports.isNotBlank() || r.networks.isNotEmpty() || r.protocols.isNotEmpty() || r.entries.isEmpty() -> {
                            losses += RoutingExportLoss.CONDITIONS; false
                        }

                        else -> true
                    }
                }
                // The order RoutingSettings.fromProfile reads them back in.
                val rank = mapOf(RouteAction.BLOCK to 0, RouteAction.PROXY to 1, RouteAction.DIRECT to 2)
                if (kept.zipWithNext().any { (a, b) -> rank.getValue(a.action) > rank.getValue(b.action) }) {
                    losses += RoutingExportLoss.ORDER
                }
                fun list(action: RouteAction, ips: Boolean) = JsonArray().apply {
                    kept.filter { it.action == action }.flatMap { if (ips) it.ips else it.domains }.distinct().forEach(::add)
                }
                val o = JsonObject().apply {
                    if (name.isNotBlank()) addProperty("Name", name)
                    add("DirectSites", list(RouteAction.DIRECT, ips = false))
                    add("DirectIp", list(RouteAction.DIRECT, ips = true))
                    add("ProxySites", list(RouteAction.PROXY, ips = false))
                    add("ProxyIp", list(RouteAction.PROXY, ips = true))
                    add("BlockSites", list(RouteAction.BLOCK, ips = false))
                    add("BlockIp", list(RouteAction.BLOCK, ips = true))
                    addProperty("GlobalProxy", if (routing.defaultAction == RouteAction.DIRECT) "false" else "true")
                    geo?.let {
                        addProperty("Geoipurl", it.geoipUrl)
                        addProperty("Geositeurl", it.geositeUrl)
                    }
                }
                val json = compact.toJson(o)
                val link = HAPP_LINK + java.util.Base64.getEncoder().encodeToString(json.toByteArray())
                RoutingExport(link, pretty.toJson(o), losses)
            }

            RoutingFormat.V2RAYNG -> {
                if (geo != null) losses += RoutingExportLoss.GEO
                val items = JsonArray().apply {
                    rules.forEach { r ->
                        add(JsonObject().apply {
                            addProperty("remarks", r.name)
                            addProperty("outboundTag", r.action.json)
                            if (r.domains.isNotEmpty()) add("domain", r.domains.toArray())
                            if (r.ips.isNotEmpty()) add("ip", r.ips.toArray())
                            if (r.ports.isNotBlank()) addProperty("port", r.ports)
                            if (r.networks.size == 1) addProperty("network", r.networks.first().json)
                            if (r.protocols.isNotEmpty()) {
                                add("protocol", RouteProtocol.entries.filter { it in r.protocols }.map { it.json }.toArray())
                            }
                            addProperty("enabled", r.enabled)
                            addProperty("locked", false)
                        })
                    }
                    // What no rule matched: v2rayNG sends it through the proxy unless a last
                    // catch-all rule says otherwise.
                    if (routing.defaultAction == RouteAction.DIRECT) add(JsonObject().apply {
                        addProperty("remarks", "")
                        addProperty("outboundTag", RouteAction.DIRECT.json)
                        addProperty("port", CATCH_ALL_PORTS)
                        addProperty("enabled", true)
                        addProperty("locked", false)
                    })
                }
                RoutingExport(compact.toJson(items), pretty.toJson(items), losses)
            }
        }
    }

    /** A link to fetch the rule set from (INCY's), when [text] is one rather than the set itself. */
    fun linkOf(text: String): String? = RoutingProfile.linkOf(text)

    /** [text] as a rule set in any of the formats - JSON, base64 of it, or a Happ/INCY link - or null. */
    fun parse(text: String): ImportedRouting? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val json = when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> trimmed
            else -> decodeBase64(trimmed)?.trim()?.takeIf { it.startsWith("{") || it.startsWith("[") }
        }
        val element = json?.let { runCatching { JsonParser.parseString(it) }.getOrNull() }
        if (element != null) {
            if (element.isJsonArray) return parseV2rayNg(element.asJsonArray)
            if (element.isJsonObject && element.asJsonObject.str("format") == WIRETURN_FORMAT) {
                return parseWireTurn(element.asJsonObject)
            }
        }
        val profile = RoutingProfile.parse(trimmed) ?: return null
        return ImportedRouting(
            format = RoutingFormat.HAPP,
            name = profile.name,
            routing = RoutingSettings.fromProfile(profile),
            geoipUrl = profile.geoipUrl,
            geositeUrl = profile.geositeUrl,
            dns = profile.remoteDns,
            fakeDns = profile.fakeDns,
            unsupported = profile.unsupported
        )
    }

    private fun parseWireTurn(o: JsonObject): ImportedRouting? {
        // RoutingSettings reads the same rules; ids are new, ByeDPI's rules stay the device's.
        val routing = RoutingSettings.fromJson(o.toString())?.copy(preset = null) ?: return null
        val geo = o.get("geo")?.takeIf { it.isJsonObject }?.asJsonObject
        return ImportedRouting(
            format = RoutingFormat.WIRETURN,
            name = o.str("name"),
            routing = routing.copy(rules = routing.rules.filter { it.action != RouteAction.DPI }),
            geoipUrl = geo?.str("geoip"),
            geositeUrl = geo?.str("geosite")
        )
    }

    private fun parseV2rayNg(items: JsonArray): ImportedRouting? {
        val objects = items.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
        // Not v2rayNG's rule set: some other JSON array.
        if (objects.isEmpty() || objects.none { it.has("outboundTag") }) return null
        val unsupported = linkedSetOf<String>()
        // A last catch-all rule ("0-65535" - its 0 isn't a port RoutingEntries takes) is where the
        // rest goes, unless it blocks everything.
        var default = RouteAction.PROXY
        val last = objects.last()
        val catchAll = last.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean != false &&
                listOf("domain", "ip", "protocol").none { k -> last.get(k)?.let { it.isJsonArray && it.asJsonArray.size() > 0 } == true } &&
                last.str("port")?.replace(" ", "") in CATCH_ALL_PORT_SPECS
        val catchAllAction = when (last.str("outboundTag")?.lowercase()) {
            "proxy" -> RouteAction.PROXY
            "direct" -> RouteAction.DIRECT
            else -> null
        }
        val items = if (catchAll && catchAllAction != null) {
            default = catchAllAction
            objects.dropLast(1)
        } else objects
        val rules = items.mapNotNull { o ->
            val tag = o.str("outboundTag")
            val action = when (tag?.lowercase()) {
                "proxy" -> RouteAction.PROXY
                "direct" -> RouteAction.DIRECT
                "block" -> RouteAction.BLOCK
                else -> {
                    unsupported += "outboundTag: $tag"
                    return@mapNotNull null
                }
            }
            val rule = JsonObject().apply {
                o.str("remarks")?.let { addProperty("name", it) }
                addProperty("action", action.json)
                o.get("domain")?.let { add("domain", it) }
                o.get("ip")?.let { add("ip", it) }
                o.get("port")?.let { add("port", it) }
                o.get("network")?.let { add("network", it) }
                o.get("protocol")?.let { add("protocol", it) }
                o.get("enabled")?.let { add("enabled", it) }
            }
            // "0-65535" elsewhere: every port - 0 isn't one, so as 1-65535 (a block-all keeps its condition).
            if (o.str("port")?.replace(" ", "") in CATCH_ALL_PORT_SPECS) rule.addProperty("port", "1-65535")
            RoutingRule.parse(rule)?.takeIf { it.isValid }
        }
        return ImportedRouting(
            format = RoutingFormat.V2RAYNG,
            name = null,
            routing = RoutingSettings(rules, default),
            unsupported = unsupported.toList()
        )
    }

    private const val CATCH_ALL_PORTS = "0-65535"
    private val CATCH_ALL_PORT_SPECS = setOf("0-65535", "1-65535")

    private fun decodeBase64(value: String): String? {
        val clean = value.filterNot { it.isWhitespace() }
        return listOf(java.util.Base64.getDecoder(), java.util.Base64.getUrlDecoder()).firstNotNullOfOrNull { d ->
            runCatching { String(d.decode(clean.padEnd((clean.length + 3) / 4 * 4, '='))) }.getOrNull()
        }
    }

    private fun List<String>.toArray() = JsonArray().also { a -> forEach(a::add) }
}

private fun JsonObject.str(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

private fun geoToJson(g: GeoResourceSet, withCustomId: Boolean) = JsonObject().apply {
    if (g.name.isNotBlank()) addProperty("name", g.name)
    // Built-in ones by id too: their names are the app's own. A custom one's id only where it's
    // stored - on another device it means nothing.
    if (!g.isCustom || withCustomId) addProperty("id", g.id)
    addProperty("geoip", g.geoipUrl)
    addProperty("geosite", g.geositeUrl)
}

private fun geoFromJson(o: JsonObject): GeoResourceSet? {
    val geoip = o.str("geoip") ?: return null
    val geosite = o.str("geosite") ?: return null
    val id = o.str("id")
    GeoResourceSet.BUILT_IN.find { it.id == id }?.let { return it }
    if (id != null && id.startsWith(GeoResourceSet.CUSTOM_PREFIX)) {
        return GeoResourceSet(id = id, geoipUrl = geoip, geositeUrl = geosite, name = o.str("name").orEmpty())
    }
    return GeoResourceSet.custom(o.str("name").orEmpty(), geoip, geosite)
}
