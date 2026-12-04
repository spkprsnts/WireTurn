package com.wireturn.app.data.kernel

import com.google.gson.annotations.SerializedName
import com.wireturn.app.ui.ValidatorUtils

// A profile without a tunnel kernel: Xray (vless-client) connects straight to the server in the
// link - vless://, trojan://, hysteria2:// or hy2://. vless-client parses the link itself, so the
// app only keeps it as is.
//
// Or, with json set, a full Xray config (XrayJsonConfig, from a JSON subscription) that
// vless-client runs as is - its own routing, DNS and mux included; link and mux are unused then.
data class XrayLinkConfig(
    @SerializedName("link") val link: String = "",
    // Mux streams, "0" - off. Same as the overlay's VlessConfig.mux.
    @SerializedName("mux") val mux: String = "0",
    @SerializedName("json") val json: String = ""
) {
    val isJson: Boolean get() = json.isNotBlank()

    fun isValid(): Boolean =
        if (isJson) XrayJsonConfig.isValid(json) else ValidatorUtils.isValidVlessLink(link)

    fun sanitize(): XrayLinkConfig {
        val safeJson =
            (json as Any?)?.toString()?.trim()?.takeIf { it.length <= XrayJsonConfig.MAX_LENGTH }
                ?: ""
        return copy(
            link = if (safeJson.isNotEmpty()) "" else (link as Any?)?.toString()?.trim()?.take(4096)
                ?: "",
            mux = (mux as Any?)?.toString()?.trim()?.takeIf { it.toIntOrNull() != null }?.take(20)
                ?: "0",
            json = safeJson
        )
    }

    companion object {
        /** [uri] as a link of its own, or null if it isn't a (valid) vless/trojan/hysteria2 link. */
        fun parse(uri: String): XrayLinkConfig? {
            val trimmed = uri.trim()
            return if (ValidatorUtils.isValidVlessLink(trimmed)) XrayLinkConfig(trimmed) else null
        }
    }
}
