package com.fromsukong.everything.calendar

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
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
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<CalendarAgendaDay> {
    if (keyCalendarIds.isEmpty()) return emptyList()
    val filtered = dedupeCalendarEvents(
        events = events.filter { !it.isDeclined && it.calendarId in keyCalendarIds },
        calendars = calendars,
    )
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
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<CalendarAgendaDay> {
    val active = dedupeCalendarEvents(
        events = events.filter { !it.isDeclined },
        calendars = calendars,
    )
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

/**
 * Resolves the space that owns a device calendar.
 * Unassigned calendars and assignments to projects that are no longer active fall back to [SpaceSelection.Personal].
 */
fun resolveCalendarSpace(
    calendarId: Long,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
): SpaceSelection {
    val assignedProjectId = calendarSpaceMap[calendarId]?.trim()?.takeIf { it.isNotEmpty() }
        ?: return SpaceSelection.Personal
    return if (assignedProjectId in activeProjectIds) {
        SpaceSelection.Project(assignedProjectId)
    } else {
        SpaceSelection.Personal
    }
}

fun filterCalendarsForSpace(
    calendars: List<DeviceCalendarInfo>,
    space: SpaceSelection,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
): List<DeviceCalendarInfo> = when (space) {
    SpaceSelection.All -> calendars
    SpaceSelection.Personal -> calendars.filter {
        resolveCalendarSpace(it.id, calendarSpaceMap, activeProjectIds) == SpaceSelection.Personal
    }
    is SpaceSelection.Project -> calendars.filter {
        resolveCalendarSpace(it.id, calendarSpaceMap, activeProjectIds) == space
    }
}

fun filterEventsForSpace(
    events: List<DeviceCalendarEvent>,
    space: SpaceSelection,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
): List<DeviceCalendarEvent> = when (space) {
    SpaceSelection.All -> events
    SpaceSelection.Personal -> events.filter {
        resolveCalendarSpace(it.calendarId, calendarSpaceMap, activeProjectIds) == SpaceSelection.Personal
    }
    is SpaceSelection.Project -> events.filter {
        resolveCalendarSpace(it.calendarId, calendarSpaceMap, activeProjectIds) == space
    }
}

/**
 * Resolves the events visible in the current space under the Key/All rule:
 * - If calendar permission is off, returns empty.
 * - Project spaces show all events from their assigned calendars (Key/All toggle does not apply).
 * - Personal shows Personal calendar events, filtered by [keyCalendarIds] when [useKeyMode] is true.
 * - All shows all calendar events, filtered by [keyCalendarIds] when [useKeyMode] is true.
 */
fun scopeEventsForSpace(
    events: List<DeviceCalendarEvent>,
    space: SpaceSelection,
    useKeyMode: Boolean,
    keyCalendarIds: Set<Long>,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
    calendarPermissionGranted: Boolean,
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<DeviceCalendarEvent> {
    if (!calendarPermissionGranted) return emptyList()
    val spaceEvents = filterEventsForSpace(events, space, calendarSpaceMap, activeProjectIds)
    val filtered = if (space is SpaceSelection.Project || !useKeyMode) {
        spaceEvents
    } else if (keyCalendarIds.isEmpty()) {
        emptyList()
    } else {
        spaceEvents.filter { it.calendarId in keyCalendarIds }
    }
    return dedupeCalendarEvents(filtered, calendars)
}

/**
 * Returns the key calendar ids that belong to the given [space].
 * Used to decide whether to show the "choose key calendars" prompt inside Personal/All.
 */
fun keyCalendarIdsInSpace(
    calendars: List<DeviceCalendarInfo>,
    space: SpaceSelection,
    keyCalendarIds: Set<Long>,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
): Set<Long> {
    if (keyCalendarIds.isEmpty()) return emptySet()
    if (calendars.isEmpty()) return keyCalendarIds
    return filterCalendarsForSpace(calendars, space, calendarSpaceMap, activeProjectIds)
        .mapTo(LinkedHashSet()) { it.id }
        .intersect(keyCalendarIds)
}
