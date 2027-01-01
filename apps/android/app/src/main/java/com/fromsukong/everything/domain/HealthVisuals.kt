package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.data.formatDurationMinutes
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class SleepPill(
    val date: LocalDate,
    val durationMinutes: Int?,
    val napMinutes: Int,
    val heightFraction: Float,
    val isFull: Boolean,
) {
    val isMissing: Boolean get() = durationMinutes == null || durationMinutes <= 0
}

/**
 * Returns the visual height fraction [0f..1f] where `targetMinutes` (default 480m) is full.
 * Missing or non-positive durations return 0f.
 */
fun sleepPillHeightFraction(durationMinutes: Int?, targetMinutes: Int = 480): Float {
    val mins = durationMinutes ?: return 0f
    if (mins <= 0) return 0f
    val safeTarget = if (targetMinutes > 0) targetMinutes else 480
    return (mins.toFloat() / safeTarget.toFloat()).coerceIn(0f, 1f)
}

/**
 * Builds exactly 7 sleep pills ordered oldest -> newest ending on `today` (Asia/Bangkok).
 * Missing nights have `durationMinutes = null` and `heightFraction = 0f`.
 */
fun buildSevenNightPills(
    nights: List<SleepNightDto>,
    today: LocalDate,
    targetMinutes: Int = 480,
): List<SleepPill> {
    val safeTarget = if (targetMinutes > 0) targetMinutes else 480
    val byDate = mutableMapOf<LocalDate, SleepNightDto>()
    nights.forEach { night ->
        val date = parseSleepDate(night) ?: return@forEach
        val existing = byDate[date]
        if (existing == null || night.durationMinutes > existing.durationMinutes) {
            byDate[date] = night
        }
    }
    return (6 downTo 0).map { daysAgo ->
        val date = today.minusDays(daysAgo.toLong())
        val night = byDate[date]
        val mins = night?.durationMinutes?.takeIf { it > 0 }
        SleepPill(
            date = date,
            durationMinutes = mins,
            napMinutes = night?.napMinutes?.coerceAtLeast(0) ?: 0,
            heightFraction = sleepPillHeightFraction(mins, safeTarget),
            isFull = mins != null && mins >= safeTarget,
        )
    }
}

private fun parseSleepDate(night: SleepNightDto): LocalDate? {
    val raw = night.sleepDate.trim()
    if (raw.length >= 10) {
        runCatching { LocalDate.parse(raw.substring(0, 10)) }.getOrNull()?.let { return it }
    }
    val endIso = night.endIso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    runCatching { Instant.parse(endIso).atZone(BangkokZone).toLocalDate() }.getOrNull()?.let { return it }
    return runCatching { OffsetDateTime.parse(endIso).atZoneSameInstant(BangkokZone).toLocalDate() }.getOrNull()
}

fun formatNapBadge(napMinutes: Int): String? {
    if (napMinutes <= 0) return null
    return "+${formatDurationMinutes(napMinutes)} nap"
}

/**
 * Computes the 7-day weight change relative to the latest entry's Asia/Bangkok local day.
 * Selects the prior reading closest to 7 days before `latest` (strictly earlier than `latest`,
 * within 14 days prior). Returns null if no eligible baseline exists.
 */
fun weightSevenDayDelta(
    latest: WeightEntryDto?,
    history: List<WeightEntryDto>,
    zone: ZoneId = BangkokZone,
): Double? {
    val current = latest ?: history.firstOrNull() ?: return null
    val currentDay = parseWeightLocalDay(current, zone) ?: return null
    val targetDay = currentDay.minusDays(7)

    val baseline = history
        .filter { candidate ->
            val sameId = current.id != null && candidate.id != null && current.id == candidate.id
            val sameTime = current.measuredAt.isNotEmpty() && candidate.measuredAt == current.measuredAt
            if (sameId || (current.id == null && sameTime)) {
                false
            } else {
                val day = parseWeightLocalDay(candidate, zone) ?: return@filter false
                val daysBefore = ChronoUnit.DAYS.between(day, currentDay)
                daysBefore in 1..14
            }
        }
        .minByOrNull { candidate ->
            val day = parseWeightLocalDay(candidate, zone) ?: return@minByOrNull Long.MAX_VALUE
            abs(ChronoUnit.DAYS.between(targetDay, day))
        } ?: return null

    return current.valueNum - baseline.valueNum
}

fun parseWeightLocalDay(entry: WeightEntryDto, zone: ZoneId = BangkokZone): LocalDate? {
    val localRaw = entry.localDay?.trim()?.takeIf { it.length >= 10 }
    if (localRaw != null) {
        runCatching { LocalDate.parse(localRaw.substring(0, 10)) }.getOrNull()?.let { return it }
    }
    val measured = entry.measuredAt.trim()
    if (measured.isEmpty()) return null
    runCatching { Instant.parse(measured).atZone(zone).toLocalDate() }.getOrNull()?.let { return it }
    return runCatching { OffsetDateTime.parse(measured).atZoneSameInstant(zone).toLocalDate() }.getOrNull()
}
