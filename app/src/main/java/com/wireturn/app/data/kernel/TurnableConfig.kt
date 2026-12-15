package com.wireturn.app.data.kernel

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

/**
 * A Turnable (0.10+) client config - external/turnable/docs/client/CONFIG.md: servers, each reached
 * through one or more platforms, and the routes the session carries. Kept in the app as these
 * classes, written for the binary as its own JSON (toJson) and shared as its turnable:// link
 * (toUri), the binary encoding in pkg/config/binary.go.
 *
 * Profiles saved before 0.10 (a call link, proto/transport/encryption fields) can't be converted -
 * the new link holds the server's new key and platforms - see [isLegacy].
 */
data class TurnableConfig(
    @SerializedName("type") val type: String = TYPE_RELAY,
    // user_uuid: the field's name before 0.10.
    @SerializedName(value = "uuid", alternate = ["user_uuid"]) val uuid: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("servers") val servers: List<TurnableServer> = emptyList(),
    @SerializedName("routes") val routes: List<TurnableRoute> = emptyList(),
    // The app's own settings, not part of the link: the one route the run carries (the binary
    // listens on one address per route, the app has one), and the platform to stay on -
    // "<server id>/<entry id>", blank to let Turnable pick by priority.
    @SerializedName("selected_route_id") val selectedRouteId: String = "",
    @SerializedName("platform_choice") val platformChoice: String = "",
    // Only in a profile saved before 0.10 - see isLegacy.
    @SerializedName("call_id") val legacyCallId: String? = null,
    @SerializedName("platform_id") val legacyPlatformId: String? = null
) {
    /** Gson leaves what the JSON lacks null, whatever the types say - and caps what a link may carry. */
    @Suppress("USELESS_CAST", "SENSELESS_COMPARISON")
    fun sanitize(): TurnableConfig {
        val routes = ((routes as List<TurnableRoute?>?) ?: emptyList()).filterNotNull()
            .map { it.sanitize() }.filter { it.id.isNotBlank() }
        val servers = ((servers as List<TurnableServer?>?) ?: emptyList()).filterNotNull()
            .map { it.sanitize() }
        return copy(
            type = text(type, 20).ifBlank { TYPE_RELAY },
            uuid = text(uuid, 200).trim(),
            name = text(name, 200),
            servers = servers,
            routes = routes,
            selectedRouteId = text(selectedRouteId, 100),
            platformChoice = text(platformChoice, 300)
        )
    }

    /** Saved before Turnable 0.10: its call link and settings mean nothing to the new binary. */
    val isLegacy: Boolean
        get() = servers.isEmpty() && (legacyCallId != null || legacyPlatformId != null)

    fun isValid(): Boolean = uuid.isNotBlank() && routes.isNotEmpty() &&
            servers.isNotEmpty() && servers.all { s ->
        s.gateway.isNotBlank() && dataPlatforms(s).isNotEmpty() &&
                if (s.pubKey.isBlank()) type == TYPE_DIRECT else s.hasValidKey
    }

    /** The route the run carries: the chosen one, or the first if it's gone. */
    val selectedRoute: TurnableRoute?
        get() = routes.find { it.id == selectedRouteId } ?: routes.firstOrNull()

    /** Every server and platform that can carry the session, in the config's order. */
    val choices: List<TurnableChoice>
        get() = servers.flatMap { s -> dataPlatforms(s).map { TurnableChoice(s, it) } }

    /** The platform the profile stays on, or null to let Turnable pick (or if it's gone). */
    val chosen: TurnableChoice?
        get() = choices.find { it.key == platformChoice }

    /** What a run may connect through: the chosen platform, else all of them. */
    val candidates: List<TurnableChoice>
        get() = chosen?.let(::listOf) ?: choices

    /**
     * With no platform chosen, Turnable's --platform spec that puts VK Teams first - a guest, no
     * account needed - and then the rest by priority ("<server>/<entry>,...,@", CONFIG.md);
     * null when there's nothing to put ahead of the rest.
     */
    val autoPlatformSpec: String?
        get() {
            if (chosen != null) return null
            val teams = choices.filter { it.platform.platform == PLATFORM_VKTEAMS }
            if (teams.isEmpty() || teams.size == choices.size) return null
            return (teams.sortedByDescending { it.platform.priority }.map { it.key } + "@").joinToString(",")
        }

    /** Whether a run needs the VK account: every platform it may use is VK's. */
    val needsVkAccount: Boolean
        get() = candidates.isNotEmpty() && candidates.all { it.platform.isVk }

    /** Whether a run may use the VK account, where it has one. */
    val mayUseVkAccount: Boolean
        get() = candidates.any { it.platform.isVk }

    /** Without its VK platforms (a run with no VK account), and the servers left with nothing else. */
    fun withoutVk(): TurnableConfig {
        val kept = servers.map { s -> s.copy(platforms = s.platforms.filterNot { it.isVk }) }
            .filter { dataPlatforms(it).isNotEmpty() }
        return copy(servers = kept).withValidChoice()
    }

    /** Without a platformChoice that no longer names one of its platforms. */
    fun withValidChoice(): TurnableConfig =
        copy(platformChoice = platformChoice.takeIf { key -> choices.any { it.key == key } }.orEmpty())

    /** This config with what's set on this device (route, platform) taken from [old], where it still applies. */
    fun withLocalSettingsOf(old: TurnableConfig): TurnableConfig = copy(
        selectedRouteId = old.selectedRouteId.takeIf { id -> routes.any { it.id == id } } ?: selectedRouteId,
        platformChoice = old.platformChoice
    ).withValidChoice()

    /**
     * The config as the binary reads it (its JSON), with [onlyRoute] the only route if given -
     * the app runs one listener. The app's own fields stay out: the binary refuses unknown keys.
     */
    fun toJson(onlyRoute: String? = null): String {
        val o = JsonObject()
        if (type != TYPE_RELAY) o.addProperty("type", type)
        val serversJson = JsonObject()
        for (s in servers) serversJson.add(s.id, s.toJson())
        o.add("servers", serversJson)
        o.addProperty("uuid", uuid)
        val routesJson = JsonObject()
        for (r in routes) if (onlyRoute == null || r.id == onlyRoute) routesJson.add(r.id, r.toJson())
        o.add("routes", routesJson)
        if (name.isNotBlank()) o.addProperty("name", name)
        return GSON.toJson(o)
    }

    /** The turnable:// link of this config - see pkg/config/binary.go's marshalBinary. */
    fun toUri(): String = URL_PREFIX + Base64.getUrlEncoder().withoutPadding()
        .encodeToString(TurnableLinkCodec.encode(this))

    companion object {
        const val TYPE_RELAY = "relay"
        const val TYPE_DIRECT = "direct"
        const val PLATFORM_VK = "vk"
        const val PLATFORM_VKTEAMS = "vkteams"
        const val URL_PREFIX = "turnable://"

        val PLATFORMS = listOf(PLATFORM_VKTEAMS, PLATFORM_VK)
        val CLOAKS = listOf("srtp", "mask", "none")

        private val GSON = GsonBuilder().disableHtmlEscaping().create()

        /** [server]'s platforms that can carry the session (not signaling-only). */
        fun dataPlatforms(server: TurnableServer): List<TurnablePlatform> =
            server.platforms.filterNot { it.signalingOnly }

        fun platformDisplayName(platform: String): String = when (platform) {
            PLATFORM_VK -> "VK"
            PLATFORM_VKTEAMS -> "VK Teams"
            else -> platform
        }

        /**
         * A config from a turnable:// link or Turnable's JSON, or null if [text] is neither - an
         * old (pre-0.10) link included, which carries none of what the new binary needs.
         */
        fun parse(text: String): TurnableConfig? {
            val trimmed = text.trim()
            return try {
                when {
                    trimmed.startsWith(URL_PREFIX, ignoreCase = true) -> {
                        val blob = trimmed.substring(URL_PREFIX.length)
                            .filterNot(Char::isWhitespace).trimEnd('=')
                        TurnableLinkCodec.decode(Base64.getUrlDecoder().decode(blob))
                    }

                    trimmed.startsWith("{") -> fromJson(JsonParser.parseString(trimmed).asJsonObject)
                    else -> null
                }?.let { it.copy(selectedRouteId = it.routes.firstOrNull()?.id.orEmpty()).sanitize() }
                    ?.takeIf { it.routes.isNotEmpty() && it.servers.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        }

        private fun fromJson(o: JsonObject) = TurnableConfig(
            type = o.str("type").ifBlank { TYPE_RELAY },
            uuid = o.str("uuid"),
            name = o.str("name"),
            servers = o.obj("servers")?.entrySet().orEmpty().map { (id, v) ->
                TurnableServer.fromJson(id, v.asJsonObject)
            }.sortedBy { it.id },
            routes = o.obj("routes")?.entrySet().orEmpty().map { (id, v) ->
                val r = v.asJsonObject
                TurnableRoute(id, r.str("socket"), r.int("port_hint"), r.str("name"))
            }.sortedBy { it.id }
        )
    }
}

private fun JsonObject.str(key: String): String =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

private fun JsonObject.int(key: String): Int =
    get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0

private fun JsonObject.bool(key: String): Boolean =
    get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false

private fun JsonObject.obj(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

/** [value] (which Gson may leave null) cut to [max] chars. */
@Suppress("USELESS_CAST")
private fun text(value: String?, max: Int): String =
    ((value as Any?)?.toString() ?: "").take(max)

/** One way of reaching a server: [server] through [platform]. */
data class TurnableChoice(val server: TurnableServer, val platform: TurnablePlatform) {
    /** As TurnableConfig.platformChoice stores it. */
    val key: String get() = "${server.id}/${platform.id}"
}

/** A tunnel route: a local listener whose traffic the server forwards to the route's target. */
data class TurnableRoute(
    @SerializedName("id") val id: String = "",
    @SerializedName("socket") val socket: String = SOCKET_UDP,
    @SerializedName("port_hint") val portHint: Int = 0,
    @SerializedName("name") val name: String = ""
) {
    val displayName: String get() = name.ifBlank { id }

    fun sanitize(): TurnableRoute = TurnableRoute(
        id = text(id, 100).trim(),
        socket = text(socket, 10).lowercase().ifBlank { SOCKET_UDP },
        portHint = portHint.coerceIn(0, 65535),
        name = text(name, 100)
    )

    internal fun toJson(): JsonObject = JsonObject().apply {
        addProperty("socket", socket)
        if (portHint != 0) addProperty("port_hint", portHint)
        if (name.isNotBlank()) addProperty("name", name)
    }

    companion object {
        const val SOCKET_TCP = "tcp"
        const val SOCKET_UDP = "udp"
    }
}

/** A Turnable server: its gateway and key, and the platforms it can be reached through. */
data class TurnableServer(
    @SerializedName("id") val id: String = "",
    @SerializedName("gateway") val gateway: String = "",
    @SerializedName("pub_key") val pubKey: String = "",
    @SerializedName("cloak") val cloak: String = "",
    // fallback.retries: failed attempts on one platform before the next, -1 forever.
    @SerializedName("retries") val retries: Int = 0,
    @SerializedName("randomize_order") val randomizeOrder: Boolean = false,
    @SerializedName("platforms") val platforms: List<TurnablePlatform> = emptyList()
) {
    /** The cloak in effect: none when blank. */
    val cloakName: String get() = cloak.ifBlank { "none" }

    /** Whether pubKey is an ML-KEM-768 public key, as the link and the binary need it. */
    val hasValidKey: Boolean
        get() = runCatching { Base64.getDecoder().decode(pubKey).size == PUB_KEY_SIZE }.getOrDefault(false)

    @Suppress("USELESS_CAST")
    fun sanitize(): TurnableServer = copy(
        id = text(id, 100).trim(),
        gateway = text(gateway, 300).trim(),
        pubKey = text(pubKey, 4096).trim(),
        cloak = text(cloak, 20).trim().takeIf { it != "none" }.orEmpty(),
        retries = retries.coerceAtLeast(-1),
        platforms = ((platforms as List<TurnablePlatform?>?) ?: emptyList()).filterNotNull()
            .map { it.sanitize() }.filter { it.id.isNotBlank() }
    )

    internal fun toJson(): JsonObject = JsonObject().apply {
        val entries = JsonObject()
        for (p in platforms) entries.add(p.id, p.toJson())
        add("platforms", entries)
        if (pubKey.isNotBlank()) addProperty("pub_key", pubKey)
        addProperty("gateway", gateway)
        if (cloak.isNotBlank()) addProperty("cloak", cloak)
        add("fallback", JsonObject().apply {
            if (retries != 0) addProperty("retries", retries)
            if (randomizeOrder) addProperty("randomize_order", true)
        })
    }

    companion object {
        const val PUB_KEY_SIZE = 1184

        internal fun fromJson(id: String, o: JsonObject): TurnableServer {
            val fallback = o.obj("fallback")
            return TurnableServer(
                id = id,
                gateway = o.str("gateway"),
                pubKey = o.str("pub_key"),
                cloak = o.str("cloak"),
                retries = fallback?.int("retries") ?: 0,
                randomizeOrder = fallback?.bool("randomize_order") ?: false,
                platforms = o.obj("platforms")?.entrySet().orEmpty().map { (entryId, v) ->
                    TurnablePlatform.fromJson(entryId, v.asJsonObject)
                }
            )
        }
    }
}

/**
 * A platform entry: how a server is reached (VK, VK Teams), with its options - every key besides
 * the entry's own fields is a section kept as raw JSON: the platform's own ("vk": {"type": "turn"})
 * and "turn" (peers).
 */
data class TurnablePlatform(
    @SerializedName("id") val id: String = "",
    @SerializedName("platform") val platform: String = TurnableConfig.PLATFORM_VKTEAMS,
    @SerializedName("name") val name: String = "",
    @SerializedName("priority") val priority: Int = 0,
    @SerializedName("public") val public: Boolean = false,
    @SerializedName("signaling_only") val signalingOnly: Boolean = false,
    @SerializedName("sections") val sections: Map<String, String> = emptyMap()
) {
    val isVk: Boolean get() = platform == TurnableConfig.PLATFORM_VK

    val displayName: String
        get() = name.ifBlank { TurnableConfig.platformDisplayName(platform) }

    /** turn.peers - peer connections per session, 0 when unset (the binary takes 1). */
    val peers: Int
        get() = runCatching {
            sections[SECTION_TURN]?.let { JsonParser.parseString(it).asJsonObject.get("peers")?.asInt }
        }.getOrNull() ?: 0

    /** With turn.peers set to [n], the turn section's other keys kept. */
    fun withPeers(n: Int): TurnablePlatform {
        val turn = runCatching {
            sections[SECTION_TURN]?.let { JsonParser.parseString(it).asJsonObject }
        }.getOrNull() ?: JsonObject()
        turn.addProperty("peers", n)
        return copy(sections = sections + (SECTION_TURN to turn.toString()))
    }

    /**
     * As [platform] [to]: its own section swapped for the new platform's (VK's names the TURN
     * mode), turn and anything else kept.
     */
    fun withPlatform(to: String): TurnablePlatform {
        val kept = sections - platform
        val own = if (to == TurnableConfig.PLATFORM_VK) mapOf(to to """{"type":"turn"}""") else emptyMap()
        return copy(platform = to, sections = kept + own)
    }

    @Suppress("USELESS_CAST")
    fun sanitize(): TurnablePlatform = copy(
        id = text(id, 100).trim(),
        platform = text(platform, 50).trim(),
        name = text(name, 100),
        sections = ((sections as Map<String, String>?) ?: emptyMap())
            .filter { (k, v) -> (k as String?) != null && (v as String?) != null }
    )

    internal fun toJson(): JsonObject = JsonObject().apply {
        addProperty("platform", platform)
        if (public) addProperty("public", true)
        if (signalingOnly) addProperty("signaling_only", true)
        if (name.isNotBlank()) addProperty("name", name)
        if (priority != 0) addProperty("priority", priority)
        for ((ns, raw) in sections.toSortedMap()) {
            runCatching { JsonParser.parseString(raw) }.getOrNull()?.let { add(ns, it) }
        }
    }

    companion object {
        const val SECTION_TURN = "turn"
        private val ENTRY_KEYS = setOf("platform", "public", "signaling_only", "name", "priority")

        internal fun fromJson(id: String, o: JsonObject) =
            TurnablePlatform(
                id = id,
                platform = o.str("platform"),
                name = o.str("name"),
                priority = o.int("priority"),
                public = o.bool("public"),
                signalingOnly = o.bool("signaling_only"),
                sections = o.entrySet().filter { it.key !in ENTRY_KEYS }
                    .associate { (k, v: JsonElement) -> k to v.toString() }
            )
    }
}

/**
 * The binary form of a turnable:// link (pkg/config/binary.go): a version byte, the config
 * deflated, then the servers' raw ML-KEM-768 keys. Numbers are Go's (u)varints.
 */
internal object TurnableLinkCodec {
    private const val VERSION = 1
    private const val FLAG_PUBLIC = 1
    private const val FLAG_SIGNALING_ONLY = 2
    private const val UUID_TEXT = 0
    private const val UUID_RAW = 1
    private const val MAX_BODY = 1 shl 20

    fun encode(c: TurnableConfig): ByteArray {
        val w = Writer()
        w.str(c.type)
        val raw = runCatching { UUID.fromString(c.uuid) }.getOrNull()?.takeIf { it.toString() == c.uuid }
        if (raw != null) {
            w.byte(UUID_RAW)
            w.long(raw.mostSignificantBits)
            w.long(raw.leastSignificantBits)
        } else {
            w.byte(UUID_TEXT)
            w.str(c.uuid)
        }
        w.str(c.name)

        val routes = c.routes.sortedBy { it.id }
        w.uvarint(routes.size.toLong())
        for (r in routes) {
            w.str(r.id)
            w.str(r.socket)
            w.varint(r.portHint.toLong())
            w.str(r.name)
        }

        val keys = ByteArrayOutputStream()
        val servers = c.servers.sortedBy { it.id }
        w.uvarint(servers.size.toLong())
        for (s in servers) {
            val key = if (s.pubKey.isBlank()) ByteArray(0) else Base64.getDecoder().decode(s.pubKey)
            require(key.isEmpty() || key.size == TurnableServer.PUB_KEY_SIZE) { "server ${s.id}: invalid public key size" }
            w.str(s.id)
            w.byte(if (key.isEmpty()) 0 else 1)
            keys.write(key)
            w.str(s.gateway)
            w.str(s.cloak)
            w.varint(s.retries.toLong())
            w.byte(if (s.randomizeOrder) 1 else 0)
            w.uvarint(s.platforms.size.toLong())
            for (p in s.platforms) {
                w.str(p.id)
                w.str(p.platform)
                w.byte((if (p.public) FLAG_PUBLIC else 0) or (if (p.signalingOnly) FLAG_SIGNALING_ONLY else 0))
                w.str(p.name)
                w.varint(p.priority.toLong())
                val sections = p.sections.toSortedMap()
                w.uvarint(sections.size.toLong())
                for ((ns, json) in sections) {
                    w.str(ns)
                    // Compact, as the binary keeps them.
                    w.blob(JsonParser.parseString(json).toString().toByteArray())
                }
            }
        }

        val body = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            DeflaterOutputStream(body, deflater).use { it.write(w.bytes()) }
        } finally {
            deflater.end()
        }

        val out = Writer()
        out.byte(VERSION)
        out.blob(body.toByteArray())
        out.raw(keys.toByteArray())
        return out.bytes()
    }

    fun decode(data: ByteArray): TurnableConfig {
        require(data.isNotEmpty() && data[0].toInt() == VERSION) { "unsupported config format" }
        val outer = Reader(data, 1)
        val compressed = outer.blob()
        // The servers' keys follow, in order.
        val keys = outer

        val inflater = Inflater(true)
        inflater.setInput(compressed)
        val bodyOut = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            bodyOut.write(buf, 0, n)
            require(bodyOut.size() <= MAX_BODY) { "config too large" }
        }
        inflater.end()

        val r = Reader(bodyOut.toByteArray(), 0)
        val type = r.str()
        val uuid = if (r.byte() == UUID_TEXT) r.str() else uuidOf(r.bytes(16))
        val name = r.str()

        val routes = List(r.count()) {
            TurnableRoute(id = r.str(), socket = r.str(), portHint = r.varint().toInt(), name = r.str())
        }

        val servers = List(r.count()) {
            val id = r.str()
            var pubKey = ""
            if (r.byte() != 0) {
                pubKey = Base64.getEncoder().encodeToString(keys.bytes(TurnableServer.PUB_KEY_SIZE))
            }
            val gateway = r.str()
            val cloak = r.str()
            val retries = r.varint().toInt()
            val randomize = r.byte() != 0
            val platforms = List(r.count()) {
                val entryId = r.str()
                val platform = r.str()
                val flags = r.byte()
                val entryName = r.str()
                val priority = r.varint().toInt()
                val sections = buildMap {
                    repeat(r.count()) { put(r.str(), String(r.blob())) }
                }
                TurnablePlatform(
                    id = entryId,
                    platform = platform,
                    name = entryName,
                    priority = priority,
                    public = flags and FLAG_PUBLIC != 0,
                    signalingOnly = flags and FLAG_SIGNALING_ONLY != 0,
                    sections = sections
                )
            }
            TurnableServer(id, gateway, pubKey, cloak, retries, randomize, platforms)
        }
        require(r.atEnd && keys.atEnd) { "unexpected trailing data" }
        return TurnableConfig(type = type, uuid = uuid, name = name, servers = servers, routes = routes)
    }

    private fun uuidOf(b: ByteArray): String =
        ByteBuffer.wrap(b).let { UUID(it.long, it.long) }.toString()

    private class Writer {
        private val out = ByteArrayOutputStream()
        fun byte(b: Int) = out.write(b)
        fun raw(b: ByteArray) = out.write(b)
        fun long(v: Long) {
            for (i in 7 downTo 0) out.write((v ushr (i * 8)).toInt() and 0xff)
        }

        fun uvarint(v: Long) {
            var x = v
            while (x and 0x7fL.inv() != 0L) {
                out.write(((x and 0x7f) or 0x80).toInt())
                x = x ushr 7
            }
            out.write(x.toInt())
        }

        fun varint(v: Long) = uvarint((v shl 1) xor (v shr 63))
        fun blob(b: ByteArray) {
            uvarint(b.size.toLong())
            out.write(b)
        }

        fun str(s: String) = blob(s.toByteArray())
        fun bytes(): ByteArray = out.toByteArray()
    }

    private class Reader(val data: ByteArray, var pos: Int) {
        val atEnd: Boolean get() = pos == data.size

        fun byte(): Int {
            require(pos < data.size) { "unexpected end of data" }
            return data[pos++].toInt() and 0xff
        }

        fun uvarint(): Long {
            var x = 0L
            var shift = 0
            while (true) {
                val b = byte()
                require(shift < 64) { "malformed number" }
                x = x or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return x
                shift += 7
            }
        }

        fun varint(): Long {
            val ux = uvarint()
            val x = (ux ushr 1) xor -(ux and 1)
            require(x in Int.MIN_VALUE..Int.MAX_VALUE) { "malformed number" }
            return x
        }

        // An element count: every element takes at least a byte.
        fun count(): Int {
            val n = uvarint()
            require(n >= 0 && n <= data.size - pos) { "count exceeds remaining data" }
            return n.toInt()
        }

        fun bytes(n: Int): ByteArray {
            require(n <= data.size - pos) { "unexpected end of data" }
            return data.copyOfRange(pos, pos + n).also { pos += n }
        }

        fun blob(): ByteArray = bytes(count())
        fun str(): String = String(blob())
    }
}
