package com.fromsukong.everything.domain

import java.util.Locale
import kotlin.math.abs

const val TIME_WHEEL_MINUTE_STEP = 5

/**
 * Builds sorted integer wheel values from [range], inserting [current] if non-null and missing
 * so existing off-step values are preserved and shown verbatim instead of rounded.
 */
fun buildIntWheelItems(range: IntProgression, current: Int?): List<Int> {
    val values = LinkedHashSet<Int>()
    for (v in range) values.add(v)
    if (current != null && current >= 0) values.add(current)
    return values.sorted()
}

/**
 * Builds minute options `00..55` in [step]-minute increments, keeping an off-step [current]
 * value in `0..59` in sorted order.
 */
fun buildMinuteWheelItems(
    current: Int?,
    step: Int = TIME_WHEEL_MINUTE_STEP,
): List<Int> {
    val safeStep = step.coerceIn(1, 30)
    val safeCurrent = current?.takeIf { it in 0..59 }
    return buildIntWheelItems(0..55 step safeStep, safeCurrent)
}

/**
 * Builds workout minimum-minute options (`5..180` step `5`, then coarser steps up to `480`),
 * keeping any existing off-step [current] (e.g. `37`, `200`, `1200`) in sorted order.
 */
fun buildWorkoutMinuteWheelItems(current: Int?): List<Int> {
    val values = LinkedHashSet<Int>()
    for (m in 5..180 step 5) values.add(m)
    listOf(210, 240, 270, 300, 360, 420, 480, 600, 720, 960, 1200, 1440).forEach { values.add(it) }
    if (current != null && current in 1..1440) values.add(current)
    return values.sorted()
}

/**
 * Builds sleep minimum-hour options (`0.5..24.0` in `0.5` steps), preserving any existing
 * off-step [current] (e.g. `7.25` or `7.3`) in sorted order without rounding.
 */
fun buildSleepHourWheelItems(current: Double?): List<Double> {
    val values = mutableListOf<Double>()
    for (half in 1..48) {
        values.add(half * 0.5)
    }
    if (current != null && current.isFinite() && current > 0.0 && current <= 24.0) {
        val alreadyPresent = values.any { abs(it - current) < 1e-6 }
        if (!alreadyPresent) values.add(current)
    }
    return values.sorted()
}

/** Finds the index matching [value] in a double wheel list (within floating-point epsilon). */
fun indexOfDoubleWheelItem(items: List<Double>, value: Double): Int {
    val idx = items.indexOfFirst { abs(it - value) < 1e-6 }
    return if (idx >= 0) idx else 0
}

fun formatTwoDigitWheelValue(value: Int): String =
    String.format(Locale.US, "%02d", value)

fun formatSleepHourWheelValue(hours: Double): String =
    when {
        abs(hours % 1.0) < 1e-6 -> "${hours.toInt()} h"
        abs((hours * 10.0) % 1.0) < 1e-6 -> String.format(Locale.US, "%.1f h", hours)
        else -> String.format(Locale.US, "%.2f h", hours).replace("0 h", " h")
    }

/**
 * Adjusts block duration hours/minutes when the user spins either wheel so values stay within
 * `[MIN_LENGTH_MINUTES, MAX_LENGTH_MINUTES]` when changing actively, while keeping an
 * existing unchanged duration intact.
 */
fun clampDurationWheelSelection(
    hours: Int,
    minutes: Int,
    existingMinutes: Int? = null,
): Pair<Int, Int> {
    val total = hours * 60 + minutes
    if (existingMinutes != null && total == existingMinutes && total > 0) {
        return hours to minutes
    }
    val clamped = clampLengthMinutes(total)
    return (clamped / 60) to (clamped % 60)
}
