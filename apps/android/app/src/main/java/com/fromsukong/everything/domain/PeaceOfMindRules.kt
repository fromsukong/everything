package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RelaxDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val RelaxTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

data class UpcomingRelaxBlock(
    val block: PlanBlockDto,
    val startMs: Long,
    val endMs: Long,
    val dayLabel: String,
    val timeRangeLabel: String,
)

data class PeaceOfMindSummary(
    val relaxArea: ParaItemDto?,
    val relaxedMinutesThisWeek: Long,
    val upcomingBlocks: List<UpcomingRelaxBlock>,
)

/**
 * Finds the PARA area whose slug is `"relax"`, preferring an active area when multiple exist.
 */
fun findRelaxArea(paraItems: List<ParaItemDto>): ParaItemDto? {
    val matches = paraItems.filter {
        it.type.equals("area", ignoreCase = true) && it.slug.equals("relax", ignoreCase = true)
    }
    return matches.firstOrNull { it.status.equals("active", ignoreCase = true) }
        ?: matches.firstOrNull()
}

private fun mergedRelaxMinutes(
    intervals: List<Pair<Long, Long>>,
    windowStartMs: Long,
    windowEndMs: Long,
): Long {
    if (intervals.isEmpty() || windowEndMs <= windowStartMs) return 0L
    val clamped = intervals.mapNotNull { (start, end) ->
        val s = maxOf(start, windowStartMs)
        val e = minOf(end, windowEndMs)
        if (e > s) s to e else null
    }.sortedWith(compareBy<Pair<Long, Long>> { it.first }.thenBy { it.second })
    if (clamped.isEmpty()) return 0L
    var curStart = clamped[0].first
    var curEnd = clamped[0].second
    var totalMs = 0L
    for (i in 1 until clamped.size) {
        val (s, e) = clamped[i]
        if (s <= curEnd) {
            curEnd = maxOf(curEnd, e)
        } else {
            totalMs += curEnd - curStart
            curStart = s
            curEnd = e
        }
    }
    totalMs += curEnd - curStart
    return totalMs / 60_000L
}

/**
 * Computes Peace of mind data from the `"relax"` PARA area:
 * - [PeaceOfMindSummary.relaxedMinutesThisWeek]: merged duration of blocks in that area
 *   that have already ended within the current Bangkok week (Monday 00:00 to next Monday 00:00).
 * - [PeaceOfMindSummary.upcomingBlocks]: blocks in that area whose end time is after [now].
 */
fun computePeaceOfMindSummary(
    blocks: List<PlanBlockDto>,
    paraItems: List<ParaItemDto>,
    now: Instant,
    zone: ZoneId = BangkokZone,
): PeaceOfMindSummary {
    val area = findRelaxArea(paraItems)
        ?: return PeaceOfMindSummary(null, 0L, emptyList())
    val nowMs = now.toEpochMilli()
    val today = now.atZone(zone).toLocalDate()
    val bounds = weekBounds(today, zone)

    val endedIntervals = mutableListOf<Pair<Long, Long>>()
    val upcoming = mutableListOf<UpcomingRelaxBlock>()

    for (block in blocks) {
        if (block.paraItemId != area.id) continue
        val (startMs, endMs) = blockBoundsEpochMs(block) ?: continue
        if (endMs <= nowMs) {
            if (endMs > bounds.startEpochMs && startMs < bounds.endEpochMs) {
                endedIntervals.add(startMs to endMs)
            }
        } else {
            val startZoned = Instant.ofEpochMilli(startMs).atZone(zone)
            val endZoned = Instant.ofEpochMilli(endMs).atZone(zone)
            val dayLabel = when (startZoned.toLocalDate()) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> startZoned.toLocalDate().format(RelaxDayFormatter)
            }
            val rangeLabel = "${startZoned.format(RelaxTimeFormatter)}–${endZoned.format(RelaxTimeFormatter)}"
            upcoming.add(
                UpcomingRelaxBlock(
                    block = block,
                    startMs = startMs,
                    endMs = endMs,
                    dayLabel = dayLabel,
                    timeRangeLabel = rangeLabel,
                ),
            )
        }
    }

    upcoming.sortWith(compareBy<UpcomingRelaxBlock> { it.startMs }.thenBy { it.endMs }.thenBy { it.block.title })
    val relaxedMinutes = mergedRelaxMinutes(
        intervals = endedIntervals,
        windowStartMs = bounds.startEpochMs,
        windowEndMs = minOf(bounds.endEpochMs, nowMs),
    )
    return PeaceOfMindSummary(
        relaxArea = area,
        relaxedMinutesThisWeek = relaxedMinutes,
        upcomingBlocks = upcoming,
    )
}

fun formatRelaxDuration(totalMinutes: Long): String {
    val safe = totalMinutes.coerceAtLeast(0L)
    val hours = safe / 60L
    val mins = safe % 60L
    return when {
        hours == 0L -> "${mins}m"
        mins == 0L -> "${hours}h"
        else -> "${hours}h ${mins}m"
    }
}
