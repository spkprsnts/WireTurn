package com.wireturn.app.data.kernel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayJsonConfigTest {

    private val vless = """
        {"remarks": "NL", "dns": {"servers": ["1.1.1.1"]},
         "inbounds": [{"tag": "socks", "port": 10808, "protocol": "socks"}],
         "outbounds": [
           {"tag": "direct", "protocol": "freedom"},
           {"tag": "proxy", "protocol": "vless",
            "settings": {"vnext": [{"address": "nl.example.com", "port": 443, "users": [{"id": "u"}]}]}},
           {"tag": "block", "protocol": "blackhole"}],
         "routing": {"rules": [{"domain": ["geosite:category-ru"], "outboundTag": "direct"}]}}
    """.trimIndent()

    @Test
    fun readsTheProxyOutbound() {
        val config = XrayJsonConfig.parse(vless)!!
        assertEquals("NL", XrayJsonConfig.remarks(config))
        assertEquals("nl.example.com:443", XrayJsonConfig.serverAddress(config))
        assertEquals("VLESS", XrayJsonConfig.protocolLabel(config))
        assertTrue(XrayJsonConfig.hasDns(config))
        assertTrue(XrayJsonConfig.needsGeo(vless))
    }

    @Test
    fun withoutAProxyTag_theFirstServerProtocol() {
        val config = XrayJsonConfig.parse(
            """{"outbounds": [{"protocol": "freedom"},
                {"protocol": "hysteria", "settings": {"version": 2, "address": "2001:db8::1", "port": 8443}},
                {"protocol": "trojan", "settings": {"servers": [{"address": "t.example", "port": 443}]}}]}"""
        )!!
        assertEquals("Hysteria2", XrayJsonConfig.protocolLabel(config))
        assertEquals("[2001:db8::1]:8443", XrayJsonConfig.serverAddress(config))
        assertFalse(XrayJsonConfig.hasDns(config))
        assertFalse(XrayJsonConfig.needsGeo(config.toString()))
    }

    @Test
    fun parseList_takesConfigsOnly() {
        assertEquals(1, XrayJsonConfig.parseList("\uFEFF$vless")!!.size)
        assertEquals(1, XrayJsonConfig.parseList("[$vless, {\"name\": \"x\"}]")!!.size)
        // WireTurn's own profiles, or anything else, aren't configs.
        assertNull(XrayJsonConfig.parseList("""[{"name": "P", "kernelConfig": {"type": "xray"}}]"""))
        assertNull(XrayJsonConfig.parseList("""{"outbounds": []}"""))
        assertNull(XrayJsonConfig.parseList("vless://u@h:1"))
        // sing-box: outbounds by "type", no server in Xray terms.
        assertNull(XrayJsonConfig.parseList(
            """{"outbounds": [{"type": "vless", "tag": "proxy", "server": "h", "server_port": 443},
                {"type": "direct", "tag": "direct"}]}"""
        ))
        assertNull(XrayJsonConfig.parseList("""{"outbounds": [{"protocol": "freedom"}]}"""))
    }

    @Test
    fun profileConfig_isValidByItsJson() {
        val json = XrayLinkConfig(json = vless).sanitize()
        assertTrue(json.isJson)
        assertTrue(json.isValid())
        assertEquals("", json.link)
        assertFalse(XrayLinkConfig(json = "{\"outbounds\": 1}").isValid())
        assertEquals("", XrayLinkConfig(json = "x".repeat(XrayJsonConfig.MAX_LENGTH + 1)).sanitize().json)
    }
}
