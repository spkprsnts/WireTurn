package com.wireturn.app.domain

import com.wireturn.app.data.Subscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionExpiryReminderTest {
    private val now = 1_000_000_000_000L
    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    private fun sub(expiresIn: Long, notify: Boolean = true, notifiedAgo: Long? = null) = Subscription(
        id = "s",
        name = "s",
        url = "https://example.com/s",
        expiresAt = now + expiresIn,
        notifyExpiry = notify,
        expiryNotifiedAt = notifiedAgo?.let { now - it } ?: 0
    )

    private fun daysLeft(s: Subscription) = SubscriptionExpiryReminder.due(listOf(s), now).singleOrNull()?.second

    @Test
    fun dueInTheLastThreeDays_withDaysLeftRoundedUp() {
        assertEquals(3, daysLeft(sub(3 * day)))
        assertEquals(2, daysLeft(sub(2 * day - hour)))
        assertEquals(1, daysLeft(sub(hour)))
    }

    @Test
    fun notBefore_notAfter_notWithoutTheProvidersAsk() {
        assertTrue(SubscriptionExpiryReminder.due(listOf(sub(4 * day)), now).isEmpty())
        assertTrue(SubscriptionExpiryReminder.due(listOf(sub(-hour)), now).isEmpty())
        assertTrue(SubscriptionExpiryReminder.due(listOf(sub(day, notify = false)), now).isEmpty())
    }

    @Test
    fun onceADay() {
        assertTrue(SubscriptionExpiryReminder.due(listOf(sub(2 * day, notifiedAgo = 12 * hour)), now).isEmpty())
        assertEquals(2, daysLeft(sub(2 * day, notifiedAgo = day - 30 * 60 * 1000)))
    }
}
