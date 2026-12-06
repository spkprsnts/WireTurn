package com.wireturn.app.data.kernel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoDnsTest {

    @Test
    fun presets_areNotCustom() {
        assertEquals("doh-google", GoDns.preset("DoH-Google"))
        assertNull(GoDns.custom("operator"))
        assertNull(GoDns.custom(" "))
    }

    @Test
    fun custom_showsTheServersWithoutThePrefix() {
        assertEquals("1.1.1.1, 9.9.9.9:53", GoDns.custom("custom:1.1.1.1, 9.9.9.9:53"))
        assertEquals("https://dns.example/dns-query", GoDns.custom("doh:https://dns.example/dns-query"))
        assertEquals("8.8.4.4", GoDns.custom("8.8.4.4"))
    }

    @Test
    fun fromCustom_picksTheKindByWhatWasTyped() {
        assertEquals("custom:1.1.1.1,[2606:4700::1111]:53", GoDns.fromCustom(" 1.1.1.1 , [2606:4700::1111]:53 "))
        // The core gives port 53 only to a server without a colon.
        assertEquals("custom:[2a02:6b8::feed:ff]:53", GoDns.fromCustom("2a02:6b8::feed:ff"))
        assertEquals("doh:https://a.example/q,https://1.1.1.1", GoDns.fromCustom("https://a.example/q, https://1.1.1.1"))
    }

    @Test
    fun isValidCustom_takesAddressesOrLinks_notBoth() {
        assertTrue(GoDns.isValidCustom("1.1.1.1"))
        assertTrue(GoDns.isValidCustom("77.88.8.8:5353, 2a02:6b8::feed:0ff"))
        assertTrue(GoDns.isValidCustom("https://dns.example"))
        assertFalse(GoDns.isValidCustom(""))
        assertFalse(GoDns.isValidCustom("dns.example"))
        assertFalse(GoDns.isValidCustom("http://dns.example"))
        assertFalse(GoDns.isValidCustom("1.1.1.1:70000"))
        assertFalse(GoDns.isValidCustom("1.1.1.1, https://dns.example"))
    }
}
