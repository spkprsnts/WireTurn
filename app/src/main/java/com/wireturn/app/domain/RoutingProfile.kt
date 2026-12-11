package com.wireturn.app.domain

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * A routing profile in the format Happ introduced and INCY took over: what goes direct, what is
 * blocked, the DNS server and the geo files, as a JSON object - shared as
 * "happ://routing/onadd/<base64 JSON>" (or incy://, or a bare "://routing/..."), as base64, or as
 * the JSON itself. Imported as routing rules (RoutingSettings.fromProfile); see [unsupported] for
 * what doesn't carry over.
 */
data class RoutingProfile(
    val name: String?,
    val directSites: List<String>,
    val directIp: List<String>,
    val blockSites: List<String>,
    val blockIp: List<String>,
    val proxySites: List<String>,
    val proxyIp: List<String>,
    // false: only the proxied lists through the tunnel, the rest direct. Null: not set (true).
    val globalProxy: Boolean?,
    // DNS through the tunnel - the "Remote" resolver: its DoH URL, or else its address.
    val remoteDns: String?,
    val fakeDns: Boolean?,
    // Both or neither - one file alone can't make a geo source.
    val geoipUrl: String?,
    val geositeUrl: String?,
    // The profile's fields WireTurn has no counterpart for, as named in the profile.
    val unsupported: List<String>
) {
    /** Each list comma-separated, domains first. */
    val routeDirect: String get() = (directSites + directIp).joinToString(",")
    val routeBlock: String get() = (blockSites + blockIp).joinToString(",")
    val routeProxy: String get() = (proxySites + proxyIp).joinToString(",")

    companion object {
        // "<scheme>://routing/onadd/<payload>", ".../routing/add/...", "://routing/<payload>",
        // "://onadd/<payload>", the autorouting forms - the scheme is the app's (happ, incy) or none.
        private val LINK = Regex(
            """^[a-z0-9+.-]*://(?:auto)?(?:routing/(?:on)?add/|routing/|(?:on)?add/|onadd/)(.+)$""",
            RegexOption.IGNORE_CASE
        )

        /** [text] as a routing profile, or null when it isn't one (or points to a URL - [linkOf]). */
        fun parse(text: String): RoutingProfile? {
            val payload = payloadOf(text) ?: return null
            // A link to the profile rather than the profile - fetching it is up to the caller.
            if (payload.startsWith("http://", true) || payload.startsWith(
                    "https://",
                    true
                )
            ) return null
            val json =
                if (payload.startsWith("{")) payload else decodeBase64(payload) ?: return null
            val obj = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            return fromJson(obj)
        }

        /**
         * The address in [text] when it's a link to a profile rather than one (INCY sends its
         * routing so, bare or inside its routing link) - HTTPS only, as it's fetched without asking.
         */
        fun linkOf(text: String): String? {
            val payload = payloadOf(text) ?: return null
            if (!payload.startsWith("https://", true) || payload.any { it.isWhitespace() }) return null
            return payload.takeIf { runCatching { java.net.URI(it).host }.getOrNull() != null }
        }

        // What [text] carries: a routing link's payload, or the text itself.
        private fun payloadOf(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            return LINK.find(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
        }

        private fun fromJson(obj: JsonObject): RoutingProfile? {
            // Keys as Happ writes them ("DirectSites", "Geoipurl"), matched regardless of case.
            val fields = obj.entrySet().associate { (k, v) -> k.lowercase() to v }
            fun string(key: String): String? = fields[key.lowercase()]?.asStringOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() }

            fun bool(key: String): Boolean? = when (string(key)?.lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }

            fun list(key: String): List<String> {
                val v = fields[key.lowercase()] ?: return emptyList()
                val items = when {
                    v.isJsonArray -> v.asJsonArray.mapNotNull { it.asStringOrNull() }
                    else -> v.asStringOrNull()?.split(',').orEmpty()
                }
                return items.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            }

            fun url(key: String): String? = string(key)?.takeIf {
                it.startsWith("https://", true) || it.startsWith("http://", true)
            }

            val known = listOf(
                "Name", "DirectSites", "DirectIp", "BlockSites", "BlockIp", "ProxySites", "ProxyIp",
                "GlobalProxy", "RemoteDNSIP", "RemoteDns", "Geoipurl", "Geositeurl", "FakeDNS"
            )
            // Not a routing profile at all (some other JSON) - nothing of the format in it.
            if (known.none { fields.containsKey(it.lowercase()) }) return null

            // A DoH resolver goes to Xray as its URL, in place of the plain one's address.
            val doh = string("RemoteDNSDomain")
                ?.takeIf { string("RemoteDNSType").equals("DoH", ignoreCase = true) }
                ?.takeIf { it.startsWith("https://", ignoreCase = true) && it.none(Char::isWhitespace) }
            val unsupported = buildList {
                if (string("DomesticDNSIP") != null || string("DomesticDns") != null ||
                    string("DomesticDNSDomain") != null
                ) add("DomesticDNS")
                if (fields["dnshosts"]?.let { it.isJsonObject && it.asJsonObject.size() > 0 } == true) {
                    add("DnsHosts")
                }
                // IPIfNonMatch is what vless-client sets itself once a rule has addresses (and
                // without one it changes nothing) - only IPOnDemand and the like are left out.
                string("DomainStrategy")?.takeIf {
                    !it.equals("AsIs", ignoreCase = true) && !it.equals("IPIfNonMatch", ignoreCase = true)
                }?.let { add("DomainStrategy: $it") }
            }

            val geoipUrl = url("Geoipurl")
            val geositeUrl = url("Geositeurl")
            val hasGeo = geoipUrl != null && geositeUrl != null
            return RoutingProfile(
                name = string("Name"),
                directSites = list("DirectSites"),
                directIp = list("DirectIp"),
                blockSites = list("BlockSites"),
                blockIp = list("BlockIp"),
                proxySites = list("ProxySites"),
                proxyIp = list("ProxyIp"),
                globalProxy = bool("GlobalProxy"),
                remoteDns = doh ?: (string("RemoteDNSIP") ?: string("RemoteDns"))
                    ?.takeIf { it.none(Char::isWhitespace) },
                fakeDns = bool("FakeDNS"),
                geoipUrl = geoipUrl.takeIf { hasGeo },
                geositeUrl = geositeUrl.takeIf { hasGeo },
                unsupported = unsupported
            )
        }

        private fun JsonElement.asStringOrNull(): String? =
            if (isJsonPrimitive) asJsonPrimitive.asString else null

        private fun decodeBase64(value: String): String? = runCatching {
            val cleaned = value.replace(Regex("\\s"), "").replace('-', '+').replace('_', '/')
                .trimEnd('=')
            String(
                java.util.Base64.getDecoder()
                    .decode(cleaned.padEnd((cleaned.length + 3) / 4 * 4, '=')), Charsets.UTF_8
            )
        }.getOrNull()
    }
}
