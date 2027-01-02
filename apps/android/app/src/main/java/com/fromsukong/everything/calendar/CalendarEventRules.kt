package com.fromsukong.everything.calendar

import android.provider.CalendarContract
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class EventRepeat(val wireValue: String?, val label: String) {
    ONCE(null, "Once"),
    DAILY("daily", "Daily"),
    WEEKDAYS("weekdays", "Weekdays"),
    WEEKLY("weekly", "Weekly"),
    ;

    companion object {
        fun fromWireValue(raw: String?): EventRepeat =
            entries.firstOrNull { it.wireValue == raw?.trim()?.lowercase() } ?: ONCE
    }
}

data class NewCalendarEventDraft(
    val title: String,
    val date: LocalDate,
    val startTime: LocalTime,
    val durationMinutes: Int = 60,
    val repeat: EventRepeat = EventRepeat.ONCE,
    val calendarId: Long,
)

data class CalendarEventValues(
    val calendarId: Long,
    val title: String,
    val dtStartMs: Long,
    val dtEndMs: Long?,
    val duration: String?,
    val rrule: String?,
    val eventTimezone: String,
)

fun rruleForEventRepeat(repeat: EventRepeat): String? = when (repeat) {
    EventRepeat.ONCE -> null
    EventRepeat.DAILY -> "FREQ=DAILY"
    EventRepeat.WEEKDAYS -> "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
    EventRepeat.WEEKLY -> "FREQ=WEEKLY"
}

fun rfc5545DurationForMinutes(minutes: Int): String {
    val safe = minutes.coerceIn(15, 24 * 60)
    return "PT${safe}M"
}

/**
 * Pure builder for CalendarContract.Events values:
 * - Always uses `Asia/Bangkok` (or the provided [zone]) as `EVENT_TIMEZONE`.
 * - One-off events set `DTEND` and leave `DURATION`/`RRULE` null.
 * - Repeating events set `DURATION` and `RRULE` and leave `DTEND` null.
 */
fun buildCalendarEventValues(
    draft: NewCalendarEventDraft,
    zone: ZoneId = BangkokZone,
): CalendarEventValues? {
    val cleanTitle = draft.title.trim()
    if (cleanTitle.isEmpty()) return null
    val safeDuration = draft.durationMinutes.coerceIn(15, 24 * 60)
    val startMs = ZonedDateTime.of(draft.date, draft.startTime, zone).toInstant().toEpochMilli()
    val rrule = rruleForEventRepeat(draft.repeat)
    return if (rrule == null) {
        CalendarEventValues(
            calendarId = draft.calendarId,
            title = cleanTitle,
            dtStartMs = startMs,
            dtEndMs = startMs + safeDuration * 60_000L,
            duration = null,
            rrule = null,
            eventTimezone = zone.id,
        )
    } else {
        CalendarEventValues(
            calendarId = draft.calendarId,
            title = cleanTitle,
            dtStartMs = startMs,
            dtEndMs = null,
            duration = rfc5545DurationForMinutes(safeDuration),
            rrule = rrule,
            eventTimezone = zone.id,
        )
    }
}

/**
 * Returns visible writable calendars (`accessLevel >= CONTRIBUTOR`) scoped to [space]:
 * - Project space -> calendars assigned to that active project.
 * - Personal -> calendars assigned to no active project.
 * - All -> all visible writable calendars.
 */
fun writableCalendarsForSpace(
    calendars: List<DeviceCalendarInfo>,
    space: SpaceSelection,
    calendarSpaceMap: Map<Long, String>,
    activeProjectIds: Set<String>,
    minAccessLevel: Int = CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
): List<DeviceCalendarInfo> {
    val writable = calendars.filter { it.visible && it.accessLevel >= minAccessLevel }
    return filterCalendarsForSpace(writable, space, calendarSpaceMap, activeProjectIds)
}

fun defaultEventCalendarId(
    writableCalendars: List<DeviceCalendarInfo>,
    rememberedCalendarId: Long?,
): Long? =
    rememberedCalendarId?.takeIf { remembered -> writableCalendars.any { it.id == remembered } }
        ?: writableCalendars.firstOrNull()?.id
