package com.wireturn.app.data.kernel

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * A full Xray client config - what JSON subscriptions (Remnawave, Marzban and others, for Happ
 * and v2rayNG) serve per server: vless-client runs it as is with -xray-json, its own outbounds,
 * routing, DNS and balancers included, only the inbounds swapped for its own (see
 * external/vless-client). Here: recognizing one and reading what the app shows about it.
 */
object XrayJsonConfig {

    // Outbound protocols that reach a server - not freedom/blackhole/dns/loopback.
    private val PROXY_PROTOCOLS = setOf(
        "vless",
        "vmess",
        "trojan",
        "shadowsocks",
        "hysteria",
        "hysteria2",
        "wireguard",
        "socks",
        "http"
    )

    // A config is kept as the JSON it came as; this is its size limit in a profile.
    const val MAX_LENGTH = 512 * 1024

    private val GEO_ENTRY = Regex("\"(geosite|geoip):", RegexOption.IGNORE_CASE)

    /**
     * An object with an outbound that reaches a server, in Xray's terms ("protocol") - a
     * sing-box config has "outbounds" too, but names them by "type".
     */
    fun isConfig(element: JsonElement?): Boolean =
        element != null && element.isJsonObject &&
                (element.asJsonObject.get("outbounds") as? JsonArray)?.any { outbound ->
                    (outbound as? JsonObject)?.str("protocol")?.lowercase() in PROXY_PROTOCOLS
                } == true

    // The last parse: the same profile's config is read over and over - its list row, the
    // notification, validation before a start - and can be hundreds of KB. Read-only to callers.
    @Volatile
    private var lastParsed: Pair<String, JsonObject?>? = null

    /** [json] as a config, or null if it isn't one. Not to be modified: it may be shared. */
    fun parse(json: String): JsonObject? {
        lastParsed?.let { (text, config) -> if (text == json) return config }
        if (json.isBlank() || json.length > MAX_LENGTH) return null
        val config = try {
            JsonParser.parseString(json).takeIf(::isConfig)?.asJsonObject
        } catch (_: Exception) {
            null
        }
        lastParsed = json to config
        return config
    }

    fun isValid(json: String): Boolean = parse(json) != null

    /** A config and its text, as a profile keeps it (within [MAX_LENGTH]). */
    data class Entry(val config: JsonObject, val json: String)

    /**
     * A subscription body made of configs: one config, or an array of them (entries that aren't
     * configs, or are over [MAX_LENGTH], are left out). Null when it isn't that - no config in it.
     */
    fun parseList(content: String): List<Entry>? {
        // Every subscription body comes through here: anything else isn't parsed for nothing.
        if (!content.contains("\"outbounds\"")) return null
        val root = try {
            JsonParser.parseString(content.trim().removePrefix("\uFEFF"))
        } catch (_: Exception) {
            return null
        }
        val configs = when {
            isConfig(root) -> listOf(root.asJsonObject)
            root.isJsonArray -> root.asJsonArray.filter(::isConfig).map { it.asJsonObject }
            else -> emptyList()
        }
        return configs.mapNotNull { config ->
            config.toString().takeIf { it.length <= MAX_LENGTH }?.let { Entry(config, it) }
        }.takeIf { it.isNotEmpty() }
    }

    /** The name a config carries for its server (Happ's and v2rayNG's "remarks"). */
    fun remarks(config: JsonObject): String? =
        config.get("remarks")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            ?.takeIf { it.isNotEmpty() }

    /**
     * The outbound that reaches the server: the one tagged "proxy" (the usual name), else the
     * first one with a server protocol. The same choice vless-client's -test-configs makes.
     */
    fun proxyOutbound(config: JsonObject): JsonObject? {
        val outbounds =
            (config.get("outbounds") as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        return outbounds.firstOrNull { it.str("tag") == "proxy" }
            ?: outbounds.firstOrNull { it.str("protocol")?.lowercase() in PROXY_PROTOCOLS }
    }

    /** host:port of the server the proxy outbound connects to, as far as it can be read. */
    fun serverAddress(config: JsonObject): String? {
        val outbound = proxyOutbound(config) ?: return null
        val settings = outbound.obj("settings") ?: return null
        fun hostPort(o: JsonObject?): String? {
            val host = o?.str("address") ?: return null
            val port = o.get("port")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
            return if (host.contains(':') && !host.startsWith("[")) "[$host]:$port" else "$host:$port"
        }
        return hostPort(settings.arr("vnext")?.firstOrNull() as? JsonObject)
            ?: hostPort(settings.arr("servers")?.firstOrNull() as? JsonObject)
            ?: hostPort(settings)
            ?: (settings.arr("peers")?.firstOrNull() as? JsonObject)?.str("endpoint")
    }

    /** The proxy outbound's protocol as the app names it: "VLESS", "Trojan", "Hysteria2"... */
    fun protocolLabel(config: JsonObject): String? {
        val outbound = proxyOutbound(config) ?: return null
        return when (val p = outbound.str("protocol")?.lowercase()) {
            "vless" -> "VLESS"
            "vmess" -> "VMess"
            "trojan" -> "Trojan"
            "shadowsocks" -> "Shadowsocks"
            "hysteria", "hysteria2" -> "Hysteria2"
            "wireguard" -> "WireGuard"
            "socks" -> "SOCKS"
            "http" -> "HTTP"
            null -> null
            else -> p
        }
    }

    /** Whether the config has a "dns" section of its own - vless-client's -dns then doesn't apply. */
    fun hasDns(config: JsonObject): Boolean = config.get("dns")?.isJsonObject == true

    /** Whether it uses geosite:/geoip: entries - Xray won't start it without the geo files. */
    fun needsGeo(json: String): Boolean = GEO_ENTRY.containsMatchIn(json)

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = get(key) as? JsonArray
}

/**
 * The selected profile when it is a full Xray config: Xray's routing, fragmentation and (with
 * [hasDns]) DNS settings don't apply to it - the config has its own.
 */
data class ActiveXrayConfigProfile(
    val profileName: String,
    val hasDns: Boolean,
    val needsGeo: Boolean
)
