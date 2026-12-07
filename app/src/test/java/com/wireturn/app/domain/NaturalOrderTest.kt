package com.wireturn.app.domain

import com.wireturn.app.data.Subscription
import com.wireturn.app.data.SubscriptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NaturalOrderTest {

    @Test
    fun numbersByValue_caseAside() {
        val sorted = listOf("server 10", "Server 2", "alpha", "Server 1", "server 02b", "Beta")
            .sortedWith(NaturalOrder)
        assertEquals(listOf("alpha", "Beta", "Server 1", "Server 2", "server 02b", "server 10"), sorted)
    }

    @Test
    fun sortOrderValues() {
        assertEquals(Subscription.SORT_PING, SubscriptionSettings.sortModeOf(" Ping "))
        assertEquals(Subscription.SORT_NAME, SubscriptionSettings.sortModeOf("name"))
        assertEquals(Subscription.SORT_SERVER, SubscriptionSettings.sortModeOf("none"))
        assertNull(SubscriptionSettings.sortModeOf("random"))
        assertNull(SubscriptionSettings.sortModeOf(null))
    }

    @Test
    fun supportEmail_onlyOneAddress() {
        assertEquals("help@example.com", SubscriptionSettings.supportEmailOf(" help@example.com "))
        assertEquals("help@example.com", SubscriptionSettings.supportEmailOf("mailto:help@example.com"))
        assertNull(SubscriptionSettings.supportEmailOf("help@example.com?subject=x"))
        assertNull(SubscriptionSettings.supportEmailOf("a@b.com, c@d.com"))
        assertNull(SubscriptionSettings.supportEmailOf("not an email"))
    }
}
