package com.wireturn.app.domain

import com.google.gson.JsonElement
import com.google.gson.JsonParser

/**
 * Hides the VPN server's own address in vless-client's output before it reaches the app's log,
 * which the user may share for support: Xray names it on its own in some errors (a DoH lookup
 * that failed, a dial that didn't go through). Only the server's - the sites' addresses in the
 * debug lines are what makes the log useful.
 */
object ServerHostMask {
    const val MASK = "<server>"

    // Flags naming the server: the link, the direct route's address, WireGuard's endpoint.
    private val HOST_FLAGS = setOf("-link", "-direct-address", "-wg-endpoint")

    // A link's authority: what's after the user info, up to the port or the path.
    private val LINK_HOST = Regex("""^[a-z0-9+.-]+://(?:[^@/?#]*@)?(\[[^\]]+]|[^:/?#,]+)""", RegexOption.IGNORE_CASE)

    /** The server's hosts in vless-client's [cmdArgs], and in [xrayJson]'s outbounds when it runs one. */
    fun hostsOf(cmdArgs: List<String>, xrayJson: String? = null): Set<String> {
        val hosts = mutableSetOf<String>()
        cmdArgs.zipWithNext().forEach { (flag, value) ->
            if (flag !in HOST_FLAGS) return@forEach
            val host = if (flag == "-link") LINK_HOST.find(value.trim())?.groupValues?.get(1) else hostOfAddress(value)
            host?.let { hosts.add(it.removePrefix("[").removeSuffix("]")) }
        }
        xrayJson?.let { json ->
            val outbounds = runCatching { JsonParser.parseString(json) }.getOrNull()
                ?.takeIf { it.isJsonObject }?.asJsonObject?.get("outbounds")
            outbounds?.let { collectAddresses(it, hosts) }
        }
        return hosts.filter(::worthMasking).toSet()
    }

    /** [line] with each of [hosts] as [MASK]. */
    fun mask(line: String, hosts: Set<String>): String {
        if (hosts.isEmpty()) return line
        var out = line
        hosts.forEach { host ->
            if (!out.contains(host, ignoreCase = true)) return@forEach
            // Whole names only: "a.example.com" mustn't take a bite out of "data.example.com".
            out = Regex("""(?<![A-Za-z0-9.-])${Regex.escape(host)}(?![A-Za-z0-9-])""", RegexOption.IGNORE_CASE)
                .replace(out, MASK)
        }
        return out
    }

    // "host:port", "[v6]:port", a bare host.
    private fun hostOfAddress(value: String): String? {
        val v = value.trim()
        if (v.isEmpty()) return null
        if (v.startsWith("[")) return v.substringAfter('[').substringBefore(']')
        return if (v.count { it == ':' } == 1) v.substringBefore(':') else v
    }

    // Every "address" under the outbounds - vnext, servers, WireGuard's peers' endpoints alike.
    private fun collectAddresses(element: JsonElement, into: MutableSet<String>) {
        when {
            element.isJsonArray -> element.asJsonArray.forEach { collectAddresses(it, into) }
            element.isJsonObject -> element.asJsonObject.entrySet().forEach { (key, value) ->
                if ((key == "address" || key == "endpoint") && value.isJsonPrimitive) {
                    hostOfAddress(value.asString)?.let(into::add)
                } else {
                    collectAddresses(value, into)
                }
            }
        }
    }

    // Loopback and the like aren't the server; a name too short could mask half the log.
    private fun worthMasking(host: String): Boolean {
        val h = host.lowercase()
        return h.length >= 4 && h != "localhost" && !h.startsWith("127.") && h != "::1" && h != "0.0.0.0"
    }
}
