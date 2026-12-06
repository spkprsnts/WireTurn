package com.wireturn.app.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SubscriptionDatesTest {

    private val moscow = ZoneId.of("Europe/Moscow")

    // 4 Jan 2027, 01:00 in Moscow - still 3 Jan in UTC.
    private val expires = ZonedDateTime.of(2027, 1, 4, 1, 0, 0, 0, moscow).toInstant().toEpochMilli()

    @Test
    fun findsThePanelsOwnDate() {
        assertTrue(mentionsDate("Подписка до 04.01.2027 · 0.0 GB (Безлимит)", expires, moscow))
        assertTrue(mentionsDate("Expires 2027-01-04", expires, moscow))
        assertTrue(mentionsDate("до 4/1/2027", expires, moscow))
    }

    @Test
    fun takesTheDayInUtcToo() {
        assertTrue(mentionsDate("Active until 03.01.2027", expires, moscow))
    }

    @Test
    fun ignoresOtherDatesAndNumbers() {
        assertFalse(mentionsDate("Подписка до 05.01.2027", expires, moscow))
        assertFalse(mentionsDate("до 14.1.2027", expires, moscow))
        assertFalse(mentionsDate("", expires, moscow))
        assertFalse(mentionsDate("04.01.2027", 0, moscow))
    }
}
