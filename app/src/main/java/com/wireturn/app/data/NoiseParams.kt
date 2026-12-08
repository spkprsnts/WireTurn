package com.wireturn.app.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Junk UDP packets sent before the first one to the server (XraySettings.noise): vless-client's
 * -noise, a JSON array of Xray's finalmask noise items - {"rand": "10-20"} for random bytes,
 * {"type": "str"|"hex"|"base64", "packet": ...} or {"packet": [bytes]} for fixed ones, each with
 * an optional "delay" range in ms. vless-client refuses to start on a value Xray wouldn't take,
 * so only what passes [normalize] is ever passed on.
 */
object NoiseParams {
    const val DEFAULT = """[{"rand":"10-20","delay":"10-16"}]"""

    private val KEYS = setOf("type", "packet", "rand", "randRange", "delay")
    private val RANGE = Regex("""^(\d{1,6})(?:-(\d{1,6}))?$""")
    private val HEX = Regex("""^(?:[0-9a-fA-F]{2})+$""")
    private const val MAX_ITEMS = 16

    /** [json] as passed on, compact - or null when vless-client wouldn't take it. */
    fun normalize(json: String): String? {
        val array = runCatching { JsonParser.parseString(json.trim()) }.getOrNull()
            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        if (array.isEmpty || array.size() > MAX_ITEMS) return null
        val out = JsonArray()
        for (element in array) out.add(item(element) ?: return null)
        return out.toString()
    }

    /**
     * One item from a provider's keys - Happ's and INCY's: the packet's [type] (array, str, hex,
     * base64; INCY's rand for random bytes, the range as its [packet]), [delay], Happ's [rand]
     * and [randRange]. Null when they don't make one.
     */
    fun fromProvider(type: String?, packet: String?, delay: String?, rand: String?, randRange: String?): String? {
        val kind = type?.trim()?.lowercase()
        val item = JsonObject()
        val randomBytes = rand ?: packet?.takeIf { kind == "rand" }
        if (randomBytes != null) {
            item.addProperty("rand", randomBytes.trim())
            randRange?.let { item.addProperty("randRange", it.trim()) }
        } else {
            val bytes = packet?.trim() ?: return null
            when (kind) {
                // Happ's default: the bytes as numbers, comma-separated.
                null, "", "array" -> item.add("packet", JsonArray().apply {
                    bytes.removePrefix("[").removeSuffix("]").split(',').forEach {
                        add(it.trim().toIntOrNull() ?: return null)
                    }
                })
                "str", "hex", "base64" -> {
                    item.addProperty("type", kind)
                    item.addProperty("packet", bytes)
                }
                else -> return null
            }
        }
        delay?.let { item.addProperty("delay", it.trim()) }
        return normalize(JsonArray().apply { add(item) }.toString())
    }

    private fun item(element: JsonElement): JsonObject? {
        if (!element.isJsonObject) return null
        val obj = element.asJsonObject.deepCopy()
        // Xray drops a key it doesn't know without a word - vless-client refuses it instead.
        if (obj.keySet().any { it !in KEYS }) return null
        val type = obj.get("type")?.let { if (it.isJsonPrimitive) it.asString.lowercase() else return null }
        // The old Freedom spelling ("type": "rand", the range as the packet) - Xray's is "rand".
        if (type == "rand") {
            val range = obj.remove("packet") ?: return null
            obj.remove("type")
            obj.add("rand", range)
        }
        if (!isRange(obj.get("rand"), 1) || !isRange(obj.get("delay"), 0) || !isRange(obj.get("randRange"), 0, 255)) return null
        val packet = obj.get("packet")
        if (obj.has("rand") == (packet != null)) return null
        if (obj.has("rand")) {
            // Random bytes have no packet to read a type from - Xray reads an empty one and fails.
            obj.remove("type")
        } else if (!isPacket(obj.get("type")?.asString?.lowercase().orEmpty(), packet!!)) {
            return null
        }
        return obj
    }

    // Absent, a number, or "N" / "N-M" - from [min], at most [max].
    private fun isRange(value: JsonElement?, min: Int, max: Int = 999_999): Boolean {
        if (value == null) return true
        if (!value.isJsonPrimitive) return false
        val primitive = value.asJsonPrimitive
        if (primitive.isNumber) return primitive.asString.toIntOrNull()?.let { it in min..max } == true
        val match = RANGE.matchEntire(primitive.asString.trim()) ?: return false
        val from = match.groupValues[1].toInt()
        val to = match.groupValues[2].ifEmpty { null }?.toInt() ?: from
        return from in min..max && to in from..max
    }

    private fun isPacket(type: String, packet: JsonElement): Boolean = when (type) {
        "", "array" -> packet.isJsonArray && !packet.asJsonArray.isEmpty && packet.asJsonArray.all {
            it.isJsonPrimitive && it.asJsonPrimitive.isNumber && it.asString.toIntOrNull() in 0..255
        }
        "str" -> packet.isJsonPrimitive && packet.asString.isNotEmpty()
        "hex" -> packet.isJsonPrimitive && HEX.matches(packet.asString)
        "base64" -> packet.isJsonPrimitive &&
                runCatching { java.util.Base64.getDecoder().decode(packet.asString) }.getOrNull()?.isNotEmpty() == true
        else -> false
    }
}
