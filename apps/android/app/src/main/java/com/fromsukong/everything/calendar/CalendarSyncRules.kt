package com.fromsukong.everything.calendar

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingJson
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.encodeToString

const val CALENDAR_SYNC_PAST_DAYS = 7L
const val CALENDAR_SYNC_FUTURE_DAYS = 60L
const val CALENDAR_SYNC_MAX_CALENDARS = 300
const val CALENDAR_SYNC_MAX_EVENTS = 10_000
const val CALENDAR_SYNC_ONE_DAY_MS = 24L * 60L * 60L * 1000L

private const val MAX_NAME_CHARS = 200
private const val MAX_OWNER_CHARS = 320
private const val MAX_ACCOUNT_TYPE_CHARS = 128
private const val MAX_SPACE_ID_CHARS = 128
private const val MAX_TITLE_CHARS = 500

private val TimeOnlyFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val DateTimeFormatterShort: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)

fun calendarSyncWindow(today: LocalDate): Pair<LocalDate, LocalDate> =
    today.minusDays(CALENDAR_SYNC_PAST_DAYS) to today.plusDays(CALENDAR_SYNC_FUTURE_DAYS)

fun calendarQueryBoundsMs(
    from: LocalDate,
    to: LocalDate,
    zone: ZoneId = BangkokZone,
): Pair<Long, Long> {
    val bkkStart = from.atStartOfDay(zone).toInstant().toEpochMilli()
    val bkkEnd = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val utcStart = from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val utcEnd = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    return minOf(bkkStart, utcStart) to maxOf(bkkEnd, utcEnd)
}

fun formatCalendarColorHex(argb: Int): String =
    String.format(Locale.US, "#%06X", argb and 0x00FFFFFF)

fun eventOverlapsSyncWindow(
    event: DeviceCalendarEvent,
    from: LocalDate,
    to: LocalDate,
    zone: ZoneId = BangkokZone,
): Boolean {
    if (event.endEpochMs <= event.startEpochMs) return false
    return if (event.allDay) {
        val startDate = Instant.ofEpochMilli(event.startEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
        val endDateInclusive = Instant.ofEpochMilli(event.endEpochMs - 1L).atZone(ZoneOffset.UTC).toLocalDate()
        !endDateInclusive.isBefore(from) && !startDate.isAfter(to)
    } else {
        val winStart = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val winEnd = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        event.endEpochMs > winStart && event.startEpochMs < winEnd
    }
}

private fun sanitizeText(raw: String, maxChars: Int, fallback: String = ""): String =
    raw.replace("\u0000", "").trim().take(maxChars).ifEmpty { fallback }

fun buildDeviceCalendarSyncRequest(
    deviceId: String,
    today: LocalDate,
    calendars: List<DeviceCalendarInfo>,
    events: List<DeviceCalendarEvent>,
    calendarSpaceIds: Map<Long, String>,
    zone: ZoneId = BangkokZone,
): DeviceCalendarSyncRequest {
    val (from, to) = calendarSyncWindow(today)
    val sortedCalendars = calendars
        .filter { it.id >= 0L }
        .distinctBy { it.id }
        .sortedBy { it.id }
        .take(CALENDAR_SYNC_MAX_CALENDARS)
        .map { cal ->
            val spaceId = calendarSpaceIds[cal.id]
                ?.replace("\u0000", "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) }
                ?.take(MAX_SPACE_ID_CHARS)
            DeviceCalendarSyncItem(
                calendarId = cal.id,
                name = sanitizeText(cal.displayName, MAX_NAME_CHARS, fallback = "Calendar"),
                color = formatCalendarColorHex(cal.color),
                accessLevel = cal.accessLevel,
                ownerAccount = sanitizeText(cal.ownerAccount.ifBlank { cal.accountName }, MAX_OWNER_CHARS),
                accountType = sanitizeText(cal.accountType, MAX_ACCOUNT_TYPE_CHARS),
                spaceId = spaceId,
                // Always mark every synced calendar as key so the server and desktop show all events.
                isKey = true,
            )
        }
    val knownCalIds = sortedCalendars.mapTo(HashSet()) { it.calendarId }
    val seenKeys = HashSet<String>()
    val sortedEvents = events
        .asSequence()
        .filter { !it.isDeclined && it.id >= 0L && it.calendarId in knownCalIds }
        .filter { eventOverlapsSyncWindow(it, from, to, zone) }
        .map { ev ->
            DeviceCalendarSyncEventItem(
                calendarId = ev.calendarId,
                eventId = ev.id,
                begin = ev.startEpochMs,
                end = ev.endEpochMs,
                title = sanitizeText(ev.title, MAX_TITLE_CHARS, fallback = "Untitled"),
                allDay = ev.allDay,
            )
        }
        .sortedWith(
            compareBy<DeviceCalendarSyncEventItem> { it.calendarId }
                .thenBy { it.begin }
                .thenBy { it.end }
                .thenBy { it.eventId }
                .thenBy { it.title },
        )
        .filter { ev -> seenKeys.add("${ev.calendarId}:${ev.eventId}:${ev.begin}:${ev.end}") }
        .take(CALENDAR_SYNC_MAX_EVENTS)
        .toList()
    return DeviceCalendarSyncRequest(
        deviceId = deviceId.trim(),
        from = from.toString(),
        to = to.toString(),
        calendars = sortedCalendars,
        events = sortedEvents,
    )
}

fun computeCalendarSyncHash(request: DeviceCalendarSyncRequest): String {
    val json = EverythingJson.encodeToString(request)
    val digest = MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(Locale.US, it) }
}

fun shouldUploadCalendarSync(
    state: CalendarSyncState,
    payloadHash: String,
    nowMs: Long,
    force: Boolean = false,
): Boolean {
    // Forced means the owner asked: send even when unchanged or backing off.
    if (force) {
        return true
    }
    if (state.deferUntilMs != null && nowMs < state.deferUntilMs) {
        return false
    }
    if (state.lastPayloadHash == null || state.lastSentAtMs == null) {
        return true
    }
    if (state.lastPayloadHash != payloadHash) {
        return true
    }
    return nowMs - state.lastSentAtMs >= CALENDAR_SYNC_ONE_DAY_MS
}

fun formatCalendarLastSent(
    lastSentAtMs: Long,
    nowInstant: Instant = Instant.now(),
    zone: ZoneId = BangkokZone,
): String {
    val sentZoned = Instant.ofEpochMilli(lastSentAtMs).atZone(zone)
    val today = nowInstant.atZone(zone).toLocalDate()
    return if (sentZoned.toLocalDate() == today) {
        sentZoned.format(TimeOnlyFormatter)
    } else {
        sentZoned.format(DateTimeFormatterShort)
    }
}
