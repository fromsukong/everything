package com.fromsukong.everything.calendar

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TimeLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val MonthLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.US)

fun formatMonthHeading(date: LocalDate): String = date.format(MonthLabelFormatter)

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
 * Resolves the events visible in the current space:
 * - If calendar permission is off, returns empty.
 * - Shows every event belonging to the calendars in [space] (no key-calendar filtering).
 */
fun scopeEventsForSpace(
    events: List<DeviceCalendarEvent>,
    space: SpaceSelection,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
    calendarPermissionGranted: Boolean,
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<DeviceCalendarEvent> {
    if (!calendarPermissionGranted) return emptyList()
    val spaceEvents = filterEventsForSpace(events, space, calendarSpaceMap, activeProjectIds)
    return dedupeCalendarEvents(spaceEvents, calendars)
}
