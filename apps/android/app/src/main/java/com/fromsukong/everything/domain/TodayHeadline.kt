package com.fromsukong.everything.domain

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.eventOverlapsDay
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.formatDurationMinutes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TodayHeadline(
    val title: String,
    val subtitle: String? = null,
)

private val HeadlineTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/**
 * Computes the single headline sentence for Today from today's timed, non-declined events.
 * All-day and declined events are ignored.
 */
fun computeTodayHeadline(
    events: List<DeviceCalendarEvent>,
    now: Instant,
    zone: ZoneId = BangkokZone,
): TodayHeadline {
    val today = now.atZone(zone).toLocalDate()
    val nowMs = now.toEpochMilli()
    val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val timedToday = events.filter { event ->
        !event.allDay &&
            !event.isDeclined &&
            event.endEpochMs > event.startEpochMs &&
            eventOverlapsDay(event, today, zone)
    }

    val active = timedToday
        .filter { it.startEpochMs <= nowMs && nowMs < it.endEpochMs }
        .minWithOrNull(compareBy<DeviceCalendarEvent> { it.endEpochMs }.thenBy { it.startEpochMs }.thenBy { it.title })

    if (active != null) {
        val until = Instant.ofEpochMilli(active.endEpochMs).atZone(zone).format(HeadlineTimeFormatter)
        return TodayHeadline(title = "In ${active.title} until $until")
    }

    val next = timedToday
        .filter { it.startEpochMs > nowMs && it.startEpochMs < dayEndMs }
        .minWithOrNull(compareBy<DeviceCalendarEvent> { it.startEpochMs }.thenBy { it.endEpochMs }.thenBy { it.title })

    if (next != null) {
        val until = Instant.ofEpochMilli(next.startEpochMs).atZone(zone).format(HeadlineTimeFormatter)
        val remainingMinutes = Duration.between(now, Instant.ofEpochMilli(next.startEpochMs))
            .toMinutes()
            .coerceAtLeast(0L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val gapLabel = if (remainingMinutes == 0) "<1m" else formatDurationMinutes(remainingMinutes)
        return TodayHeadline(
            title = "Free until $until",
            subtitle = "$gapLabel · then ${next.title}",
        )
    }

    return TodayHeadline(title = "Free for the rest of today")
}

/**
 * Returns today's remaining non-declined events (overlapping today and ending after `now`).
 */
fun remainingTodayEvents(
    events: List<DeviceCalendarEvent>,
    now: Instant,
    zone: ZoneId = BangkokZone,
): List<DeviceCalendarEvent> {
    val today = now.atZone(zone).toLocalDate()
    val nowMs = now.toEpochMilli()
    return events
        .filter { event ->
            !event.isDeclined &&
                event.endEpochMs > event.startEpochMs &&
                eventOverlapsDay(event, today, zone) &&
                (event.allDay || event.endEpochMs > nowMs)
        }
        .sortedWith(
            compareBy<DeviceCalendarEvent> { !it.allDay }
                .thenBy { it.startEpochMs }
                .thenBy { it.title.lowercase(Locale.US) },
        )
}
