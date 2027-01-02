package com.fromsukong.everything.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

const val MIN_LENGTH_MINUTES = 15
const val MAX_LENGTH_MINUTES = 24 * 60
const val LENGTH_STEP_MINUTES = 15

val QUICK_LENGTH_OPTIONS: List<Pair<Int, String>> = listOf(
    15 to "15 min",
    30 to "30 min",
    60 to "1 h",
    120 to "2 h",
)

private val LengthPresetValues: Set<Int> = QUICK_LENGTH_OPTIONS.mapTo(LinkedHashSet()) { it.first }
private val EndTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val EndDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

fun clampLengthMinutes(minutes: Int): Int =
    minutes.coerceIn(MIN_LENGTH_MINUTES, MAX_LENGTH_MINUTES)

fun isQuickLengthPreset(minutes: Int): Boolean = minutes in LengthPresetValues

fun sanitizeLengthDigits(raw: String): String =
    raw.filter { it.isDigit() }.take(4)

/**
 * Parses the hours and minutes text fields into a raw non-negative minute total
 * without clamping, so callers can detect out-of-range input without fighting typing.
 * Returns null if both fields are blank or if either contains a non-numeric/negative value.
 */
fun parseRawLengthMinutes(hoursText: String, minutesText: String): Int? {
    val cleanHours = hoursText.trim()
    val cleanMinutes = minutesText.trim()
    if (cleanHours.isEmpty() && cleanMinutes.isEmpty()) return null
    val hours = if (cleanHours.isEmpty()) 0 else cleanHours.toIntOrNull() ?: return null
    val minutes = if (cleanMinutes.isEmpty()) 0 else cleanMinutes.toIntOrNull() ?: return null
    if (hours < 0 || minutes < 0) return null
    return (hours.toLong() * 60L + minutes.toLong())
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
}

fun parseClampedLengthMinutes(hoursText: String, minutesText: String): Int? =
    parseRawLengthMinutes(hoursText, minutesText)?.let(::clampLengthMinutes)

fun stepLengthMinutes(currentMinutes: Int, deltaMinutes: Int): Int =
    clampLengthMinutes(clampLengthMinutes(currentMinutes) + deltaMinutes)

fun formatEndTimeHint(date: LocalDate, startTime: LocalTime, durationMinutes: Int): String {
    val end = LocalDateTime.of(date, startTime)
        .plusMinutes(clampLengthMinutes(durationMinutes).toLong())
    val timeLabel = end.toLocalTime().format(EndTimeFormatter)
    return if (end.toLocalDate() == date) {
        "Ends $timeLabel"
    } else {
        "Ends $timeLabel \u00B7 ${end.toLocalDate().format(EndDayFormatter)}"
    }
}
