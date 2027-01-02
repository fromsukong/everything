package com.fromsukong.everything.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DisplayDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/** Formats a [LocalDate] as `"31 Mar 2027"`. */
fun formatDisplayDate(date: LocalDate): String =
    date.format(DisplayDateFormatter)

/** Parses an ISO date string (`YYYY-MM-DD`) and formats it as `"31 Mar 2027"`, or null if blank/invalid. */
fun formatDisplayDateOrNull(isoDate: String?): String? {
    val clean = isoDate?.trim()?.take(10)?.takeIf { it.isNotEmpty() } ?: return null
    val parsed = runCatching { LocalDate.parse(clean) }.getOrNull() ?: return null
    return formatDisplayDate(parsed)
}

/** Parses an ISO date prefix (`YYYY-MM-DD`) to [LocalDate], or null if blank/invalid. */
fun parseIsoDateOrNull(isoDate: String?): LocalDate? {
    val clean = isoDate?.trim()?.take(10)?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { LocalDate.parse(clean) }.getOrNull()
}

/**
 * Converts a [LocalDate] to UTC midnight epoch milliseconds for Material3 `DatePicker`.
 * Never uses the device's default timezone, preventing off-by-one day shifts.
 */
fun localDateToUtcMidnightMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/**
 * Converts UTC midnight epoch milliseconds from Material3 `DatePicker` back to a [LocalDate].
 * Never uses the device's default timezone, preventing off-by-one day shifts.
 */
fun utcMidnightMillisToLocalDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
