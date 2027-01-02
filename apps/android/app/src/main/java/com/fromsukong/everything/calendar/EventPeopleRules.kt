package com.fromsukong.everything.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

private val BKK_OFFSET: ZoneOffset = ZoneOffset.ofHours(7)
private val RFC3339_SECS: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

@Serializable
data class EventPeopleKey(
    val calendarKey: String,
    val eventId: Long,
    val startIso: String,
)

@Serializable
data class PutEventPeopleRequest(
    val calendarKey: String,
    val eventId: Long,
    val startIso: String,
    val contactIds: List<String>,
)

/** Matches server SQL `device_id || ':' || calendar_id`. */
fun formatCalendarKey(deviceId: String, calendarId: Long): String =
    "${deviceId.trim()}:$calendarId"

/**
 * Matches server `format_event_times` in `device_events_validate.rs`:
 * - All-day events: UTC date of `begin` formatted as `YYYY-MM-DDT00:00:00+07:00`.
 * - Timed events: `begin` in `+07:00` truncated to whole seconds as RFC3339.
 */
fun formatEventStartIso(startEpochMs: Long, allDay: Boolean): String {
    val startInstant = Instant.ofEpochMilli(startEpochMs)
    return if (allDay) {
        val date = startInstant.atOffset(ZoneOffset.UTC).toLocalDate()
        "${date}T00:00:00+07:00"
    } else {
        startInstant.atOffset(BKK_OFFSET)
            .truncatedTo(ChronoUnit.SECONDS)
            .format(RFC3339_SECS)
    }
}

fun eventPeopleKeyFor(deviceId: String, event: DeviceCalendarEvent): EventPeopleKey =
    EventPeopleKey(
        calendarKey = formatCalendarKey(deviceId, event.calendarId),
        eventId = event.id,
        startIso = formatEventStartIso(event.startEpochMs, event.allDay),
    )

fun buildEventPeopleMap(
    events: List<DeviceCalendarEventDto>,
): Map<EventPeopleKey, List<EventPersonDto>> =
    buildMap {
        for (ev in events) {
            val key = EventPeopleKey(
                calendarKey = ev.calendarKey,
                eventId = ev.eventId,
                startIso = ev.startIso,
            )
            put(key, ev.people)
        }
    }

fun matchPeopleForEvent(
    deviceId: String,
    event: DeviceCalendarEvent,
    peopleByEvent: Map<EventPeopleKey, List<EventPersonDto>>,
): List<EventPersonDto> {
    if (deviceId.isBlank()) return emptyList()
    return peopleByEvent[eventPeopleKeyFor(deviceId, event)].orEmpty()
}

fun eventPeopleWindow(today: LocalDate): Pair<String, String> {
    val (from, to) = calendarSyncWindow(today)
    return from.toString() to to.toString()
}
