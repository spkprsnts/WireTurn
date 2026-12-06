package com.wireturn.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceHwidTest {

    @Test
    fun hwidIsAnUppercaseUuidPanelsAccept() {
        val hwid = DeviceHwid.fromDeviceId("some-device")
        assertTrue(hwid, Regex("^[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}$").matches(hwid))
        // Remnawave ignores an x-hwid outside this.
        assertTrue(Regex("^[a-zA-Z0-9=-]{10,64}$").matches(hwid))
    }

    @Test
    fun sameDeviceSameHwid() {
        assertEquals(DeviceHwid.fromDeviceId("a"), DeviceHwid.fromDeviceId("a"))
        assertNotEquals(DeviceHwid.fromDeviceId("a"), DeviceHwid.fromDeviceId("b"))
    }

    @Test
    fun brokenAndroidIdsAreNotUsed() {
        assertTrue(DeviceHwid.isUsable("3f2a9c0d1e4b5a67"))
        assertFalse(DeviceHwid.isUsable(null))
        assertFalse(DeviceHwid.isUsable(""))
        assertFalse(DeviceHwid.isUsable("0000000000000000"))
        assertFalse(DeviceHwid.isUsable("9774d56d682e549c"))
    }
}
