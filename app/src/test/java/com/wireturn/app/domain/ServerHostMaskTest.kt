package com.wireturn.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerHostMaskTest {

    @Test
    fun hostsFromTheFlags() {
        val hosts = ServerHostMask.hostsOf(
            listOf(
                "libxray.so", "-listen", "127.0.0.1:1080",
                "-link", "hysteria2://pass@vpn.example.com:443,20000-30000?obfs=salamander#Name",
                "-direct-address", "203.0.113.7:8443",
                "-wg-endpoint", "[2001:db8::1]:51820",
                "-local-address", "127.0.0.1:9000"
            )
        )
        assertEquals(setOf("vpn.example.com", "203.0.113.7", "2001:db8::1"), hosts)
    }

    @Test
    fun hostsFromAConfigsOutbounds() {
        val json = """{"outbounds":[
            {"protocol":"vless","settings":{"vnext":[{"address":"a.example.net","port":443}]}},
            {"protocol":"trojan","settings":{"servers":[{"address":"198.51.100.2"}]}},
            {"protocol":"freedom"}]}"""
        assertEquals(setOf("a.example.net", "198.51.100.2"), ServerHostMask.hostsOf(emptyList(), json))
    }

    @Test
    fun masksWholeNamesOnly() {
        val hosts = setOf("vpn.example.com")
        assertEquals(
            "[Error] app/dns: failed to retrieve response for <server>. > Post",
            ServerHostMask.mask("[Error] app/dns: failed to retrieve response for VPN.example.com. > Post", hosts)
        )
        assertEquals(
            "tcp:<server>:443 and data.vpn.example.com.evil stays",
            ServerHostMask.mask("tcp:vpn.example.com:443 and data.vpn.example.com.evil stays", hosts)
        )
        assertEquals("nothing here", ServerHostMask.mask("nothing here", emptySet()))
    }
}
