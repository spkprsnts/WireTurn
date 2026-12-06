package com.wireturn.app.data.kernel

import android.net.Uri
import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.JsonAdapter
import com.google.gson.annotations.SerializedName
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

// OpenFlux (external/openflux, upstream https://github.com/p1neappleXpress/OpenFlux) - a plain
// TCP tunnel with pluggable transports. Client mode only here (the app never runs --exit-node);
// its own embedded SOCKS5 server binds cfg.socksAddr directly (see CoreService.buildCommandArgs),
// so like olcRTC/WebDAV/qWDTT it's socks5-native and speaks no auth flags of its own.
@JsonAdapter(OpenFluxConfigAdapter::class)
data class OpenFluxConfig(
    // "yandex" (Yandex.Docs cursor-message transport, needs `url`), "vyandex" (Yandex.Docs
    // "Volga" realtime-collab transport - same `url`, a rewritten disguise/backend on Yandex's
    // side), "oneme" (MAX WebRTC DataChannel transport, needs maxToken/maxUid), "cupsonline"
    // (cups.online live-coding-room transport - same `url` slot, but it holds the base64 room
    // list the exit node prints at startup, not a document link) or "avito" (code.avito.ru
    // ShareDB rooms - the same room-list `url` as cupsonline) or "mailru" (Mail.ru Docs
    // cursor-message transport, same idea as classic yandex but riding a public cloud.mail.ru
    // document instead - `url` holds that document's weblink) or "boards" (Yandex Boards
    // whiteboard transport, `url` holds the board link with its ?hash=) or "telemost" (Yandex
    // Telemost conference, the tunnel striped over several participants' video, `url` holds the
    // conference link; experimental, exit nodes need node-v1.3.0+) - the exact values
    // OpenFlux's own `-transport` flag accepts (the CLI arg is literally "oneme", not "max").
    // Or one of [SCRIPT_TRANSPORTS] - "mtslink", "bitrix": whiteboards the core has
    // only as signed JS packages (OpenFluxScripts), run as `--transport script` with `url` the
    // board link.
    @SerializedName("transport") val transport: String = "yandex",
    // Yandex.Docs/Mail.ru document URL for yandex/vyandex/mailru; base64 room list for cupsonline/avito.
    @SerializedName("url") val url: String = "",
    // Client's own MAX account auth token, passed to LoginByToken - required for "oneme".
    @SerializedName("max_token") val maxToken: String = "",
    // MAX user id of the exit-node's account being called - required for "oneme".
    @SerializedName("max_uid") val maxUid: String = "",
    // Optional AES-256-GCM shared secret (>=16 chars) layered on top of whichever transport
    // above - both peers must set the same value. Blank disables it entirely (the binary's own
    // default, unencrypted-at-this-layer behavior); works with all three transports.
    @SerializedName("encryption_key") val encryptionKey: String = "",
    // Forces `--codec=legacy` (old per-packet LZ4, no batching) instead of the binary's own
    // default `batched` (zstd + coalescing, added alongside mailru upstream). The two ends must
    // use the *same* codec - it's not negotiated - so this exists purely for talking to an
    // exit-node that hasn't been updated past that point yet. False keeps the new default.
    @SerializedName("legacy_codec") val legacyCodec: Boolean = false,
    // Explicit encryption context (--session-context), the salt the keys are derived from along
    // with the secret. Blank = the core's own rule, see [derivedContext]. Explicit contexts from
    // links and migrated profiles must reach the core unchanged, even when they equal that rule.
    @SerializedName("session_context") val sessionContext: String = "",
    // The mode without a server (`--mode=stream`, share.ModeStream): the exit is a PHP node on
    // ordinary web hosting (deploy/phpbox), reached over one cups.online room or Mail.ru document,
    // and the core speaks its stream mux instead of IP packets. TCP only, no key or codec of its
    // own - encryptionKey/legacyCodec/sessionContext are kept but don't apply while it's on.
    @SerializedName("stream_mode") val streamMode: Boolean = false,
    // Missing in pre-0.17 WireTurn JSON. The adapter pins its old implicit context on read;
    // new profiles and subsequent saves use version 1 and the core's own rule.
    @SerializedName("context_version") val contextVersion: Int = 1
) {
    /** Stream mode as it actually runs: only the carriers a PHP exit has (see [STREAM_TRANSPORTS]). */
    val isStream: Boolean get() = streamMode && transport in STREAM_TRANSPORTS

    val platformDisplayName: String
        get() = when (transport) {
            "oneme" -> "MAX (oneme)"
            "vyandex" -> "Volga Y.Docs"
            "cupsonline" -> "Cups.online"
            "avito" -> "Avito"
            "mailru" -> "Mail.ru Docs"
            "boards" -> "Y.Boards"
            "telemost" -> "Telemost"
            "mtslink" -> "MTS Link"
            "bitrix" -> "Bitrix24"
            else -> "Y.Docs"
        }

    /** A JS transport (see [SCRIPT_TRANSPORTS]): runs only as a Session, so only with a key. */
    val isScript: Boolean get() = transport in SCRIPT_TRANSPORTS

    /** A script transport without the key it can't run without (see [isScript]). */
    val lacksScriptKey: Boolean get() = isScript && encryptionKey.trim().length < MIN_KEY_LENGTH

    fun isValid(): Boolean = when (transport) {
        "oneme" -> maxToken.isNotBlank() && maxUid.isNotBlank()
        // boards.go's Start() reads the board id from the link's own ?hash= and fails right away
        // without it ("boards: no hash in URL").
        "boards" -> url.contains("hash=")
        // The scripts take the board page itself (each one's info().params: one "url").
        in SCRIPT_TRANSPORTS -> url.startsWith("https://", ignoreCase = true) && !lacksScriptKey
        else -> url.isNotBlank()
    }

    fun sanitize(): OpenFluxConfig = copy(
        transport = (transport as Any?)?.toString()?.takeIf { it in PLATFORMS } ?: "yandex",
        url = (url as Any?)?.toString()?.trim()?.take(2000) ?: "",
        maxToken = (maxToken as Any?)?.toString()?.trim()?.take(4096) ?: "",
        maxUid = (maxUid as Any?)?.toString()?.trim()?.filter(Char::isDigit)?.take(32) ?: "",
        encryptionKey = (encryptionKey as Any?)?.toString()?.trim()?.take(4096) ?: "",
        sessionContext = (sessionContext as Any?)?.toString()?.trim()?.take(2000) ?: "",
        streamMode = (streamMode as Any?) == true
    )

    /** The context the core derives on its own for this profile - see [defaultContext]. */
    val derivedContext: String get() = defaultContext(transport, url)

    /** Explicit values are never elided: the same context is used for launch and sharing. */
    val effectiveSessionContext: String?
        get() = sessionContext.takeIf { it.isNotBlank() }

    fun fillDefaults(): OpenFluxConfig = sanitize()

    // Upstream's own share link (external/openflux share/share.go, what an exit's --share prints):
    // openflux://v1/<base64url(raw deflate(JSON))>, JSON keys in Go's field order. It has no
    // place for MAX - an exit's token belongs to its own account - so oneme still goes out in
    // the legacy format below, the only one that can carry it.
    // The core's link has no place for a script transport either (share.go's knownTypes): the
    // official apps don't share one at all, here it goes out in the legacy format too.
    fun toUri(profileName: String? = null): String {
        if (transport == "oneme" || isScript) return toLegacyUri(profileName)
        val json = JsonObject().apply {
            if (!profileName.isNullOrBlank()) addProperty("name", profileName)
            if (isStream) {
                // share.validateStream: a stream link carries no secret, session or codec.
                addProperty("mode", MODE_STREAM)
            } else {
                if (legacyCodec) addProperty("codec", "legacy")
                if (encryptionKey.isNotBlank()) {
                    addProperty("secret", encryptionKey)
                    // As the core's own share.Make does, an encrypted link always names its context.
                    addProperty("context", effectiveSessionContext ?: derivedContext)
                }
            }
            add("transports", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("type", transport)
                    addProperty("url", url)
                })
            })
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        val packed = ByteArrayOutputStream().use { out ->
            deflater.setInput(json.toString().toByteArray())
            deflater.finish()
            val buf = ByteArray(1024)
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
            deflater.end()
            out.toByteArray()
        }
        return V1_PREFIX + Base64.encodeToString(
            packed,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }

    // This app's own earlier openflux://config?... format - still read by parse().
    private fun toLegacyUri(profileName: String?): String {
        val builder = Uri.Builder().scheme("openflux").authority("config")
            .appendQueryParameter("transport", transport)
        if (transport == "oneme") {
            builder.appendQueryParameter("token", maxToken)
                .appendQueryParameter("uid", maxUid)
        } else {
            builder.appendQueryParameter("url", url)
        }
        if (encryptionKey.isNotBlank()) {
            builder.appendQueryParameter("enc", encryptionKey)
            effectiveSessionContext?.let { builder.appendQueryParameter("context", it) }
        }
        if (legacyCodec) builder.appendQueryParameter("codec", "legacy")
        if (!profileName.isNullOrBlank()) builder.appendQueryParameter("name", profileName)
        return builder.build().toString()
    }

    companion object {
        const val V1_PREFIX = "openflux://v1/"

        /** Transports the core runs only as signed JS packages, bundled here (OpenFluxScripts). */
        val SCRIPT_TRANSPORTS = setOf("mtslink", "bitrix")

        // The shortest key the core takes (utils.MinSecretChars); the key field checks the same.
        const val MIN_KEY_LENGTH = 16

        // The core's --url default, and the context of a channel with nothing to name it.
        const val CONTEXT_PLACEHOLDER = "http://#"

        /**
         * The context the core derives for a single-transport client with no explicit one
         * (external/openflux transport/kdfcontext.go, KDFContexts, OpenFluxTeam 0.18): the
         * document URL, except where it can't name the channel - a cupsonline or avito room list
         * (its exit creates the rooms, so it can't know it beforehand) and MAX, with none. The
         * p1neappleXpress 0.17 line pinned the placeholder instead; each side tries the other's
         * as an alternate, so the two still meet, only after a few seconds.
         */
        fun defaultContext(transport: String, url: String): String = when {
            transport == "cupsonline" || transport == "avito" || transport == "oneme" -> CONTEXT_PLACEHOLDER
            url.isBlank() -> CONTEXT_PLACEHOLDER
            else -> url
        }

        /**
         * The pre-0.17 encryption context, used only for old JSON and legacy link formats:
         * the document URL, except
         * where there's none to name the channel - a cupsonline room list (its exit creates the
         * rooms, so it can't know it beforehand) and MAX. An avito room list is created the same
         * way, but the core's contextURL doesn't make that exception for it - it names the channel.
         */
        fun legacyContext(transport: String, url: String): String = when {
            transport == "cupsonline" || transport == "oneme" -> CONTEXT_PLACEHOLDER
            url.isBlank() -> CONTEXT_PLACEHOLDER
            else -> url
        }

        // share.go's maxPayload: bounds the inflated JSON against a crafted link.
        private const val V1_MAX_PAYLOAD = 16 shl 10

        private const val IMPORT_AUTHORITY = "import"
        private const val IMPORT_MAX_DATA = 32 shl 10

        // wlruscfd/openflux-app's transport names (its Profile.kt transportName) for the carriers
        // this core has on one document; a blank one is its Yandex.Docs default. MAX needs its
        // token, "yandex_multistream" several documents, and the rest aren't in this core.
        private val IMPORT_TRANSPORTS = mapOf(
            "" to "yandex", "yandex" to "yandex", "volga" to "vyandex",
            "boards" to "boards", "mailru" to "mailru", "telemost" to "telemost"
        )

        private val V1_TRANSPORTS =
            setOf("yandex", "vyandex", "boards", "mailru", "cupsonline", "avito", "telemost")

        /**
         * Every transport the platform picker offers, in its order. A new profile starts on the
         * first; the class default stays "yandex", the one links and JSON without a transport
         * have always meant (see sanitize/parseNative).
         */
        val PLATFORMS = listOf(
            "mailru",
            "telemost",
            "boards",
            "mtslink",
            "bitrix",
            "avito",
            "cupsonline",
            "oneme",
            "yandex",
            "vyandex"
        )

        /** A new profile's config: the picker's first platform. */
        fun newProfile() = OpenFluxConfig(transport = PLATFORMS.first())

        // share.ModeStream and the carriers a stream-mode exit speaks (share.go's streamTypes).
        const val MODE_STREAM = "stream"
        val STREAM_TRANSPORTS = setOf("cupsonline", "mailru")

        fun parse(url: String, current: OpenFluxConfig = OpenFluxConfig()): OpenFluxConfig? {
            val trimmed = url.trim()
            if (!trimmed.startsWith("openflux://", ignoreCase = true)) return null
            return try {
                if (trimmed.startsWith(V1_PREFIX, ignoreCase = true)) return parseV1(
                    trimmed,
                    current
                )
                val uri = Uri.parse(trimmed)
                if (uri.authority == IMPORT_AUTHORITY) return parseImport(trimmed, current)
                // The legacy toUri() always hardcodes the host to "config" (see above); OlConnect's
                // dialect below uses "yandex"/"mailru" or leaves it blank, so that's a safe way to tell them
                // apart without a dedicated marker param.
                if (uri.authority != "config") return parseOlConnectDialect(uri, current)
                parseNative(uri, current)
            } catch (_: Exception) {
                null
            }
        }

        /** The JSON inside an upstream openflux://v1/ link, or null if [url] isn't one. */
        fun decodeV1(url: String): JsonObject? {
            val trimmed = url.trim()
            if (!trimmed.startsWith(V1_PREFIX, ignoreCase = true)) return null
            return try {
                // As tolerant as the core's share.Read: padding, the standard alphabet,
                // whitespace and line breaks (links wrapped by messengers) are all accepted.
                val payload = trimmed.substring(V1_PREFIX.length)
                    .filterNot(Char::isWhitespace)
                    .replace('+', '-').replace('/', '_')
                    .trimEnd('=')
                val packed = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING)
                val out = ByteArrayOutputStream()
                InflaterInputStream(ByteArrayInputStream(packed), Inflater(true)).use { input ->
                    val buf = ByteArray(1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > V1_MAX_PAYLOAD) return null
                    }
                }
                JsonParser.parseString(out.toString(Charsets.UTF_8.name())).asJsonObject
            } catch (_: Exception) {
                null
            }
        }

        /**
         * The JSON inside a wlruscfd/openflux-app profile link (openflux://import?data=<base64url
         * JSON>, its ProfileDeepLink.kt - what wlruscfd/openflux-server's panel hands out for a
         * key), or null if [url] isn't one.
         */
        fun decodeImport(url: String): JsonObject? = try {
            val uri = Uri.parse(url.trim())
            if (!uri.scheme.equals("openflux", ignoreCase = true) || uri.authority != IMPORT_AUTHORITY) {
                null
            } else {
                val data = uri.getQueryParameter("data").orEmpty()
                    .filterNot(Char::isWhitespace)
                    .replace('+', '-').replace('/', '_')
                    .trimEnd('=')
                if (data.isEmpty() || data.length > IMPORT_MAX_DATA) null
                else JsonParser.parseString(
                    String(Base64.decode(data, Base64.URL_SAFE or Base64.NO_PADDING), Charsets.UTF_8)
                ).asJsonObject
            }
        } catch (_: Exception) {
            null
        }

        /**
         * A wlruscfd/openflux-app link (see [decodeImport]) as a plain carrier on its document: a
         * key's panel puts the document in the link, so the app needn't ask it (/v1/resolve, on a
         * bare IP) and neither does this one - the key token isn't kept. Only carriers that run on
         * one document link here go; "e2e_encryption" is that fork's own encryption with the token
         * (its transport/tokenkey.go), which this core doesn't have - its app applies it to the
         * Yandex carriers alone, so only there does it turn a link away.
         */
        private fun parseImport(url: String, current: OpenFluxConfig): OpenFluxConfig? {
            val json = decodeImport(url) ?: return null
            fun string(key: String) =
                json.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
            val transport = IMPORT_TRANSPORTS[string("transport")] ?: return null
            val e2e = json.get("e2e_encryption")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            if (e2e && (transport == "yandex" || transport == "vyandex")) return null
            val docUrl = string("doc_url")
            if (!docUrl.startsWith("https://", ignoreCase = true)) return null
            return current.copy(
                transport = transport,
                url = docUrl,
                streamMode = false,
                encryptionKey = "",
                legacyCodec = false,
                sessionContext = ""
            )
        }

        // A link's highest-priority carrier this client runs - see parseV1All.
        private fun parseV1(url: String, current: OpenFluxConfig): OpenFluxConfig? =
            parseV1All(url, current).firstOrNull()

        /**
         * Every carrier of an openflux://v1/ link this client runs, one config each, highest
         * priority first. A node's link from the official wizard (provision.ShareLinkContext)
         * always comes negotiated, with every document of its channel plus "direct" to its own
         * port - the official client runs them all as one session, failing over by priority. This
         * app runs one carrier per profile: a node's Session also serves a client on a single one
         * of its carriers (the core runs a keyed single carrier as a Session, falling back to
         * classic), with the channel's key and context, which the link holds for all of them.
         * "direct" (no such platform here), MAX and anything unknown are left out.
         */
        fun parseV1All(
            url: String,
            current: OpenFluxConfig = OpenFluxConfig()
        ): List<OpenFluxConfig> {
            val json = decodeV1(url) ?: return emptyList()
            val transports = json.getAsJsonArray("transports") ?: return emptyList()
            val carriers = transports.mapNotNull { element ->
                val t = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val type =
                    t.get("type")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val docUrl = t.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (type !in V1_TRANSPORTS || docUrl.isBlank()) return@mapNotNull null
                val priority = t.get("priority")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                Triple(type, docUrl, priority)
            }.sortedByDescending { it.third }
            if (carriers.isEmpty()) return emptyList()
            // A link without a mode is the classic tunnel. Anything else this app doesn't know
            // is rejected rather than run as the classic tunnel against an exit that isn't one.
            when (json.get("mode")?.asString.orEmpty()) {
                "" -> Unit
                MODE_STREAM -> {
                    // share.validateStream: exactly one carrier, no session, no secret.
                    val (type, docUrl) = carriers.singleOrNull() ?: return emptyList()
                    if (type !in STREAM_TRANSPORTS || json.get("secret")?.asString.orEmpty()
                            .isNotEmpty()
                    ) return emptyList()
                    return listOf(
                        current.copy(
                            transport = type, url = docUrl, streamMode = true,
                            encryptionKey = "", legacyCodec = false, sessionContext = ""
                        )
                    )
                }

                else -> return emptyList()
            }
            val legacyCodec = when (json.get("codec")?.asString) {
                null, "", "batched" -> false
                "legacy" -> true
                else -> return emptyList()
            }
            val secret = json.get("secret")?.asString.orEmpty()
            // A negotiated session needs its secret on both ends (share.Validate checks it too).
            if (json.get("negotiate")?.asBoolean == true && secret.isBlank()) return emptyList()
            // Older exits put their document URL here. Preserve it explicitly instead of
            // relying on the new core's legacy context fallback.
            val context = json.get("context")?.asString.orEmpty()
            return carriers.map { (type, docUrl) ->
                current.copy(
                    transport = type,
                    url = docUrl,
                    streamMode = false,
                    encryptionKey = secret,
                    legacyCodec = legacyCodec,
                    sessionContext = context
                )
            }
        }

        private fun parseNative(uri: Uri, current: OpenFluxConfig): OpenFluxConfig? {
            val transport = uri.getQueryParameter("transport")?.takeIf { it in PLATFORMS } ?: "yandex"
            val encryptionKey = uri.getQueryParameter("enc") ?: current.encryptionKey
            val legacyCodec = when (uri.getQueryParameter("codec")) {
                "legacy" -> true
                "batched" -> false
                else -> current.legacyCodec
            }
            val explicitContext = uri.getQueryParameter("context").orEmpty()
            return if (transport == "oneme") {
                val token = uri.getQueryParameter("token") ?: current.maxToken
                val uid = uri.getQueryParameter("uid") ?: current.maxUid
                if (token.isBlank() || uid.isBlank()) return null
                OpenFluxConfig(
                    transport = "oneme", url = current.url, maxToken = token, maxUid = uid,
                    encryptionKey = encryptionKey, legacyCodec = legacyCodec,
                    sessionContext = explicitContext.ifBlank { if (encryptionKey.isNotBlank()) CONTEXT_PLACEHOLDER else "" }
                )
            } else {
                val docUrl = uri.getQueryParameter("url") ?: current.url
                if (docUrl.isBlank()) return null
                OpenFluxConfig(
                    transport = transport,
                    url = docUrl,
                    maxToken = current.maxToken,
                    maxUid = current.maxUid,
                    encryptionKey = encryptionKey,
                    legacyCodec = legacyCodec,
                    sessionContext = explicitContext.ifBlank {
                        if (encryptionKey.isNotBlank()) legacyContext(
                            transport,
                            docUrl
                        ) else ""
                    }
                )
            }
        }

        // github.com/Oleglog/OlConnect's own openflux:// dialect (unrelated to this project's
        // scheme), as its app (profile/openflux/OpenFluxUri.kt) and its OlConnect_manager panel
        // write it: openflux://<yandex|mailru>?url=<doc_url>&t=<transport>&c=<codec>&d=<dns>
        // &k=<encryption_key>#<ProfileName>, with "u"/"transport"/"codec"/"dns"/"key" accepted as
        // aliases. Only document transports exist there: "auto"/"yandex"/"vyandex"/"mailru" -
        // "auto" (or none, or anything unrecognized) goes by the host/link instead, Mail.ru if
        // either says so, else plain yandex. "d"/"dns" has no matching field on our side
        // (OpenFlux's binary has no --dns flag at all), so it's dropped on import. The profile
        // name (if any) travels in the fragment, not a query param - see
        // OpenFluxKernel.displayNameFromUri.
        private fun parseOlConnectDialect(uri: Uri, current: OpenFluxConfig): OpenFluxConfig? {
            val docUrl = uri.getQueryParameter("url") ?: uri.getQueryParameter("u") ?: return null
            if (docUrl.isBlank()) return null
            val transport =
                when ((uri.getQueryParameter("t") ?: uri.getQueryParameter("transport"))?.trim()
                    ?.lowercase()) {
                    "vyandex" -> "vyandex"
                    "yandex" -> "yandex"
                    "mailru" -> "mailru"
                    else -> if (uri.host == "mailru" || docUrl.contains("mail.ru")) "mailru" else "yandex"
                }
            val encryptionKey =
                uri.getQueryParameter("k") ?: uri.getQueryParameter("key") ?: current.encryptionKey
            val legacyCodec =
                when ((uri.getQueryParameter("c") ?: uri.getQueryParameter("codec"))?.trim()
                    ?.lowercase()) {
                    "legacy" -> true
                    "batched" -> false
                    else -> current.legacyCodec
                }
            return current.copy(
                transport = transport,
                url = docUrl,
                streamMode = false,
                encryptionKey = encryptionKey,
                legacyCodec = legacyCodec,
                sessionContext = if (encryptionKey.isNotBlank()) legacyContext(
                    transport,
                    docUrl
                ) else ""
            )
        }
    }
}
