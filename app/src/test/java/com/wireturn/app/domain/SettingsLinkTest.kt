package com.wireturn.app.domain

import com.wireturn.app.data.SubscriptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLinkTest {

    @Test
    fun readsTheSubscriptionKeys() {
        val s = SettingsLink.parse(
            "wireturn://settings?fragmentation-enable=1&per-app-proxy-mode=bypass" +
                    "&per-app-proxy-list=org.telegram.messenger%2Ccom.vk&watchdog-max-interval=10&unknown=1"
        )!!
        assertEquals(true, s.fragment)
        assertEquals(SubscriptionSettings.PerAppMode.BYPASS, s.perAppMode)
        assertEquals(setOf("org.telegram.messenger", "com.vk"), s.perAppList)
        assertEquals(10, s.watchdogMaxInterval)
        assertEquals(
            listOf(SubscriptionSettings.Key.PER_APP, SubscriptionSettings.Key.FRAGMENT, SubscriptionSettings.Key.WATCHDOG),
            s.keys
        )
    }

    @Test
    fun keepsPlusSigns_andTakesWtAndCase() {
        val s = SettingsLink.parse("WT://Settings/?dpi-bypass-args=-d1+s%20-r1&IPV6-ENABLE=0")!!
        assertEquals("-d1+s -r1", s.dpiBypassArgs)
        assertEquals(false, s.ipv6)
    }

    @Test
    fun otherLinksAreNotSettings() {
        assertNull(SettingsLink.parse("wireturn://eJxLzs8tKEotLlbIzc8rSc0rAQAvkQXS"))
        assertNull(SettingsLink.parse("https://example.com/settings?ipv6-enable=1"))
        assertTrue(SettingsLink.parse("wireturn://settings")!!.isEmpty)
        assertTrue(previewDeepLink("wireturn://settings?nothing=1") is DeepLinkPreview.Invalid)
        assertTrue(previewDeepLink("wt://settings?ipv6-enable=1") is DeepLinkPreview.Settings)
    }
}
