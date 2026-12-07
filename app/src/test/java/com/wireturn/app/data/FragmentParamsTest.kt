package com.wireturn.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FragmentParamsTest {

    @Test
    fun packets_clientHelloOrNumbersFromOne() {
        assertTrue(FragmentParams.isValidPackets("TLSHello"))
        assertTrue(FragmentParams.isValidPackets("1-3"))
        assertTrue(FragmentParams.isValidPackets("2"))
        assertFalse(FragmentParams.isValidPackets("0-3"))
        assertFalse(FragmentParams.isValidPackets("all"))
        assertFalse(FragmentParams.isValidPackets("tlshello,1-3"))
    }

    @Test
    fun ranges_ascending_withinBounds() {
        assertTrue(FragmentParams.isValidLength("100-200"))
        assertFalse(FragmentParams.isValidLength("200-100"))
        assertFalse(FragmentParams.isValidLength("0"))
        assertTrue(FragmentParams.isValidDelay("0"))
        assertFalse(FragmentParams.isValidDelay("10-20000"))
        assertFalse(FragmentParams.isValidDelay("1 - 2"))
    }

    @Test
    fun arg_fallsBackPartByPart() {
        assertEquals("tlshello,100-200,10-20", XraySettings().fragmentArg)
        assertEquals("1-3,100-200,5", FragmentParams.arg(" 1-3 ", "x", "5"))
    }
}
