package com.wireturn.app.ui.screens

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// How panels write a date in their own text: day first with dots, slashes or dashes, or ISO.
private val DATE_FORMATS = listOf(
    "dd.MM.yyyy", "d.M.yyyy", "dd.MM.yy",
    "dd/MM/yyyy", "d/M/yyyy", "dd-MM-yyyy",
    "yyyy-MM-dd"
).map(DateTimeFormatter::ofPattern)

/**
 * Whether [text] already gives the day of [millis] - in the panel's numeric formats, on that day
 * either in UTC or here (a panel writes it in its own zone, the timestamp is the same instant).
 */
internal fun mentionsDate(text: String, millis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (text.isBlank() || millis <= 0) return false
    val instant = Instant.ofEpochMilli(millis)
    val days = setOf(instant.atZone(ZoneOffset.UTC).toLocalDate(), instant.atZone(zone).toLocalDate())
    return days.any { day ->
        DATE_FORMATS.any { format ->
            // Not inside a longer number: "4.01.2027" isn't in "14.01.2027".
            Regex("(?<![0-9])" + Regex.escape(day.format(format)) + "(?![0-9])").containsMatchIn(text)
        }
    }
}
