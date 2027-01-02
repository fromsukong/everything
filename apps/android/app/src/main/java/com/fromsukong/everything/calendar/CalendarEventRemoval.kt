package com.fromsukong.everything.calendar

import android.provider.CalendarContract
import com.fromsukong.everything.data.BangkokZone
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class EventRemoveScope(val label: String) {
    THIS_DAY("This day"),
    EVERY_TIME("Every time"),
}

enum class EventRemoveKind {
    ONE_OFF,
    REPEATING,
    MODIFIED_OCCURRENCE,
}

data class CalendarAttendeeInfo(
    val email: String?,
    val relationship: Int,
)

data class CalendarEventMetadata(
    val eventId: Long,
    val rrule: String?,
    val originalId: Long?,
    val isOrganizer: Boolean,
    val attendees: List<CalendarAttendeeInfo>,
)

data class EventRemovalDetails(
    val kind: EventRemoveKind,
    val originalId: Long?,
    val isOrganizer: Boolean,
    val otherAttendeeCount: Int,
    val accountType: String,
)

sealed interface CalendarRemoveOp {
    data class DeleteEvent(val eventId: Long) : CalendarRemoveOp
    data class InsertCanceledException(
        val seriesEventId: Long,
        val originalInstanceTimeMs: Long,
    ) : CalendarRemoveOp
    data class CancelModifiedOccurrence(val eventId: Long) : CalendarRemoveOp
}

data class EventRemoveConfirmationCopy(
    val message: String,
    val guestWarning: String?,
    val outlookHint: String?,
    val confirmLabel: String,
)

private val EventDayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
private val EventTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

fun canRemoveCalendarEvent(
    calendar: DeviceCalendarInfo?,
    minAccessLevel: Int = CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
): Boolean = calendar != null && calendar.accessLevel >= minAccessLevel

fun eventRemoveKindOf(rrule: String?, originalId: Long?): EventRemoveKind = when {
    originalId != null && originalId > 0L -> EventRemoveKind.MODIFIED_OCCURRENCE
    !rrule.isNullOrBlank() -> EventRemoveKind.REPEATING
    else -> EventRemoveKind.ONE_OFF
}

/**
 * Counts attendees other than the organizer/self. Deduplicates non-blank emails case-insensitively.
 */
fun countOtherAttendees(
    attendees: List<CalendarAttendeeInfo>,
    ownerAccount: String?,
): Int {
    val ownerEmail = ownerAccount?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
    val seenEmails = HashSet<String>()
    var anonymousCount = 0
    for (att in attendees) {
        if (att.relationship == CalendarContract.Attendees.RELATIONSHIP_ORGANIZER) continue
        val email = att.email?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        if (ownerEmail != null && email == ownerEmail) continue
        if (email != null) {
            seenEmails.add(email)
        } else {
            anonymousCount += 1
        }
    }
    return seenEmails.size + anonymousCount
}

fun buildEventRemovalDetails(
    metadata: CalendarEventMetadata,
    calendar: DeviceCalendarInfo?,
): EventRemovalDetails {
    val validOriginalId = metadata.originalId?.takeIf { it > 0L }
    return EventRemovalDetails(
        kind = eventRemoveKindOf(metadata.rrule, validOriginalId),
        originalId = validOriginalId,
        isOrganizer = metadata.isOrganizer,
        otherAttendeeCount = countOtherAttendees(metadata.attendees, calendar?.ownerAccount),
        accountType = calendar?.accountType.orEmpty(),
    )
}

/**
 * Pure planner returning the exact CalendarContract operation for removing an event.
 * - One-off event: delete the event row.
 * - Repeating event: This day inserts a canceled exception; Every time deletes the series row.
 * - Modified occurrence (ORIGINAL_ID set): This day sets STATUS_CANCELED on that row (never
 *   deletes it, since deleting restores the original); Every time deletes ORIGINAL_ID.
 */
fun planCalendarEventRemoval(
    event: DeviceCalendarEvent,
    details: EventRemovalDetails,
    scope: EventRemoveScope,
): CalendarRemoveOp = when (details.kind) {
    EventRemoveKind.ONE_OFF -> CalendarRemoveOp.DeleteEvent(eventId = event.id)
    EventRemoveKind.REPEATING -> when (scope) {
        EventRemoveScope.THIS_DAY -> CalendarRemoveOp.InsertCanceledException(
            seriesEventId = event.id,
            originalInstanceTimeMs = event.startEpochMs,
        )
        EventRemoveScope.EVERY_TIME -> CalendarRemoveOp.DeleteEvent(eventId = event.id)
    }
    EventRemoveKind.MODIFIED_OCCURRENCE -> when (scope) {
        EventRemoveScope.THIS_DAY -> CalendarRemoveOp.CancelModifiedOccurrence(eventId = event.id)
        EventRemoveScope.EVERY_TIME -> CalendarRemoveOp.DeleteEvent(
            eventId = details.originalId ?: event.id,
        )
    }
}

fun buildEventRemoveConfirmationCopy(
    details: EventRemovalDetails,
    scope: EventRemoveScope,
): EventRemoveConfirmationCopy {
    val isSeriesDelete = details.kind != EventRemoveKind.ONE_OFF && scope == EventRemoveScope.EVERY_TIME
    val message = if (isSeriesDelete) {
        "This removes every occurrence from the calendar itself."
    } else {
        "This removes the event from the calendar itself."
    }
    val guestWarning = if (details.isOrganizer && details.otherAttendeeCount > 0) {
        val n = details.otherAttendeeCount
        if (n == 1) {
            "It also cancels for 1 guest."
        } else {
            "It also cancels for $n guests."
        }
    } else {
        null
    }
    val outlookHint = if (details.accountType.contains("outlook", ignoreCase = true)) {
        "If it comes back, remove it in Outlook."
    } else {
        null
    }
    return EventRemoveConfirmationCopy(
        message = message,
        guestWarning = guestWarning,
        outlookHint = outlookHint,
        confirmLabel = "Remove",
    )
}

fun formatEventDateTimeRange(
    event: DeviceCalendarEvent,
    zone: ZoneId = BangkokZone,
): String {
    if (event.allDay) {
        val startDate = Instant.ofEpochMilli(event.startEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
        val endDateInclusive = Instant.ofEpochMilli((event.endEpochMs - 1L).coerceAtLeast(event.startEpochMs))
            .atZone(ZoneOffset.UTC).toLocalDate()
        return if (startDate == endDateInclusive) {
            "${startDate.format(EventDayFmt)} \u00B7 All day"
        } else {
            "${startDate.format(EventDayFmt)} \u2013 ${endDateInclusive.format(EventDayFmt)} \u00B7 All day"
        }
    }
    val start = Instant.ofEpochMilli(event.startEpochMs).atZone(zone)
    val end = Instant.ofEpochMilli(event.endEpochMs).atZone(zone)
    return if (start.toLocalDate() == end.toLocalDate()) {
        "${start.format(EventDayFmt)} \u00B7 ${start.format(EventTimeFmt)}\u2013${end.format(EventTimeFmt)}"
    } else {
        "${start.format(EventDayFmt)} ${start.format(EventTimeFmt)} \u2013 ${end.format(EventDayFmt)} ${end.format(EventTimeFmt)}"
    }
}
