package com.wireturn.app.data.kernel

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * OpenFlux's cookie store (external/openflux transport/cookiestore.go): one JSON file per carrier
 * type, {"<key>": {"<name>": "<value>"}}, keyed by the --url as given (main.go's sessionCookieKey).
 * The core reads it at start, before the carrier's first request, and writes back what it is
 * offered over --ipc-socket. Without --cookie-store it is main.go's defaultCookieStorePath in its
 * working directory - filesDir (CoreService.runBinary).
 */
object OpenFluxCookieStore {
    private val gson = Gson()
    private val storeType = object : TypeToken<Map<String, Map<String, String>>>() {}.type

    /** The core's default store for [transport] (cookies-<transport>.json). */
    fun file(filesDir: File, transport: String) = File(filesDir, "cookies-$transport.json")

    /** A WebView Cookie header ("a=1; b=2") as a jar, the way the core's store holds one. */
    fun parseHeader(header: String?): Map<String, String> =
        header.orEmpty().split(';').mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim()
            if (name.isEmpty() || '\r' in name + value || '\n' in name + value) null else name to value
        }.toMap()

    /** Adds [jar] to what [store] holds under [key]; its cookies win over those already there. */
    fun merge(store: File, key: String, jar: Map<String, String>) {
        val current = runCatching {
            gson.fromJson<Map<String, Map<String, String>>>(store.readText(), storeType)
        }.getOrNull().orEmpty()
        writeAtomically(store, gson.toJson(current + (key to current[key].orEmpty() + jar)))
    }

    fun writeAtomically(file: File, text: String) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
