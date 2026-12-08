package com.wireturn.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseAndResolveTest {

    @Test
    fun noise_validItemsPassCompact() {
        assertEquals("""[{"rand":"10-20","delay":"10-16"}]""", NoiseParams.normalize(NoiseParams.DEFAULT))
        assertEquals(
            """[{"type":"str","packet":"hello","delay":5}]""",
            NoiseParams.normalize("""[ {"type":"str", "packet":"hello", "delay":5} ]""")
        )
        assertEquals("""[{"packet":[1,2,255]}]""", NoiseParams.normalize("""[{"packet":[1,2,255]}]"""))
        // The old Freedom spelling, rewritten as Xray's.
        assertEquals("""[{"rand":"10-20"}]""", NoiseParams.normalize("""[{"type":"rand","packet":"10-20"}]"""))
    }

    @Test
    fun noise_whatVlessClientWouldRefuse_isNull() {
        assertNull(NoiseParams.normalize("not json"))
        assertNull(NoiseParams.normalize("[]"))
        assertNull(NoiseParams.normalize("""{"rand":"1"}"""))
        assertNull(NoiseParams.normalize("""[{"rand":"10-20","typo":1}]"""))
        assertNull(NoiseParams.normalize("""[{"rand":"10-20","packet":"x","type":"str"}]"""))
        assertNull(NoiseParams.normalize("""[{"type":"hex","packet":"abc"}]"""))
        assertNull(NoiseParams.normalize("""[{"type":"base64","packet":"%%%"}]"""))
        assertNull(NoiseParams.normalize("""[{"packet":[256]}]"""))
        assertNull(NoiseParams.normalize("""[{"rand":"20-10"}]"""))
        assertNull(NoiseParams.normalize("""[{"rand":"1","randRange":"0-300"}]"""))
        assertNull(NoiseParams.normalize("""[{"type":"exp","packet":"<r 10>"}]"""))
    }

    @Test
    fun noise_fromProviderKeys() {
        // INCY: rand with the range as its packet.
        assertEquals(
            """[{"rand":"10-20","delay":"5-10"}]""",
            NoiseParams.fromProvider("rand", "10-20", "5-10", null, null)
        )
        // Happ: the default array type, comma-separated bytes.
        assertEquals("""[{"packet":[1,2,3]}]""", NoiseParams.fromProvider(null, "1, 2,3", null, null, null))
        assertEquals("""[{"type":"hex","packet":"0d0a"}]""", NoiseParams.fromProvider("hex", "0d0a", null, null, null))
        // Happ's rand over a packet.
        assertEquals(
            """[{"rand":"1-1024","randRange":"0-255"}]""",
            NoiseParams.fromProvider("str", "ignored", null, "1-1024", "0-255")
        )
        assertNull(NoiseParams.fromProvider("str", null, "5", null, null))
        assertNull(NoiseParams.fromProvider("weird", "x", null, null, null))
    }

    @Test
    fun serverResolve_values() {
        assertTrue(ServerResolveParams.isValidDoh(ServerResolveParams.DEFAULT_DOH))
        assertFalse(ServerResolveParams.isValidDoh("http://dns.example/dns-query"))
        assertFalse(ServerResolveParams.isValidDoh("https:// bad"))
        assertTrue(ServerResolveParams.isValidIp(""))
        assertTrue(ServerResolveParams.isValidIp("2a02:6b8::feed:0ff"))
        assertFalse(ServerResolveParams.isValidIp("dns.example"))
    }

    @Test
    fun providerKeys_overTheUsers_andTheArgsThatFollow() {
        val sub = SubscriptionSettings.from(
            mapOf(
                "server-address-resolve-enable" to "1",
                "server-address-resolve-dns-domain" to "https://dns.example/dns-query",
                "server-address-resolve-dns-ip" to "not an ip",
                "noises-enable" to "true",
                "noises-type" to "rand",
                "noises-packet" to "10-20",
                "noises-delay" to "10-16"
            )
        )
        assertEquals(listOf(SubscriptionSettings.Key.SERVER_RESOLVE, SubscriptionSettings.Key.NOISE), sub.keys)
        // The invalid IP stays the user's.
        val args = sub.applyTo(XraySettings(serverResolveIp = "9.9.9.9")).serverConnectionArgs()
        assertEquals(
            listOf(
                "-server-resolve-doh", "https://dns.example/dns-query",
                "-server-resolve-ip", "9.9.9.9",
                "-noise", """[{"rand":"10-20","delay":"10-16"}]"""
            ),
            args
        )
    }

    @Test
    fun args_offByDefault_badNoiseLeftOut() {
        assertTrue(XraySettings().serverConnectionArgs().isEmpty())
        assertTrue(XraySettings(noise = true, noisePackets = "[oops").serverConnectionArgs().isEmpty())
        assertEquals(
            listOf("-server-resolve-doh", ServerResolveParams.DEFAULT_DOH),
            XraySettings(serverResolve = true, serverResolveIp = "").serverConnectionArgs()
        )
    }
}
