package com.fromsukong.everything.calendar

import com.fromsukong.everything.data.BangkokZone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CalendarAgendaDay(
    val date: LocalDate,
    val label: String,
    val events: List<DeviceCalendarEvent>,
)

private val DayHeaderFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.US)
private val TimeLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val MonthLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.US)

fun formatMonthHeading(date: LocalDate): String = date.format(MonthLabelFormatter)

fun formatDayGroupLabel(date: LocalDate, today: LocalDate): String =
    if (date == today) "TODAY" else date.format(DayHeaderFormatter).uppercase(Locale.US)

fun formatAllDayHeaderLabel(date: LocalDate): String =
    date.format(DayHeaderFormatter).uppercase(Locale.US)

fun formatEventTimeLabel(event: DeviceCalendarEvent, zone: ZoneId = BangkokZone): String =
    if (event.allDay) {
        "all"
    } else {
        Instant.ofEpochMilli(event.startEpochMs).atZone(zone).format(TimeLabelFormatter)
    }

fun eventOverlapsDay(
    event: DeviceCalendarEvent,
    day: LocalDate,
    zone: ZoneId = BangkokZone,
): Boolean {
    if (event.endEpochMs <= event.startEpochMs) return false
    return if (event.allDay) {
        val startDate = Instant.ofEpochMilli(event.startEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
        val endDateInclusive = Instant.ofEpochMilli(event.endEpochMs - 1L).atZone(ZoneOffset.UTC).toLocalDate()
        !day.isBefore(startDate) && !day.isAfter(endDateInclusive)
    } else {
        val dayStartMs = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        event.startEpochMs < dayEndMs && event.endEpochMs > dayStartMs
    }
}

private fun eventDayComparator(): Comparator<DeviceCalendarEvent> =
    compareBy<DeviceCalendarEvent> { !it.allDay }
        .thenBy { it.startEpochMs }
        .thenBy { it.title.lowercase(Locale.US) }

/**
 * Builds the Key agenda for the next 28 days (today inclusive), containing only events from
 * selected key calendars and skipping empty days. Declined events are always omitted.
 */
fun buildKeyAgendaDays(
    events: List<DeviceCalendarEvent>,
    keyCalendarIds: Set<Long>,
    today: LocalDate,
    days: Int = 28,
    zone: ZoneId = BangkokZone,
): List<CalendarAgendaDay> {
    if (keyCalendarIds.isEmpty()) return emptyList()
    val filtered = events.filter { !it.isDeclined && it.calendarId in keyCalendarIds }
    return (0 until days.coerceAtLeast(1)).mapNotNull { offset ->
        val day = today.plusDays(offset.toLong())
        val dayEvents = filtered
            .filter { eventOverlapsDay(it, day, zone) }
            .sortedWith(eventDayComparator())
        if (dayEvents.isEmpty()) {
            null
        } else {
            CalendarAgendaDay(
                date = day,
                label = formatDayGroupLabel(day, today),
                events = dayEvents,
            )
        }
    }
}

/**
 * Builds the All view covering today and the next 6 days (7 days total).
 * Declined events are omitted.
 */
fun buildAllWeekDays(
    events: List<DeviceCalendarEvent>,
    today: LocalDate,
    days: Int = 7,
    zone: ZoneId = BangkokZone,
): List<CalendarAgendaDay> {
    val active = events.filter { !it.isDeclined }
    return (0 until days.coerceAtLeast(1)).map { offset ->
        val day = today.plusDays(offset.toLong())
        val dayEvents = active
            .filter { eventOverlapsDay(it, day, zone) }
            .sortedWith(eventDayComparator())
        CalendarAgendaDay(
            date = day,
            label = formatAllDayHeaderLabel(day),
            events = dayEvents,
        )
    }
}
