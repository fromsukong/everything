package com.fromsukong.everything.calendar

import java.util.Locale

private data class EventDedupeKey(
    val ownerAccount: String,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val allDay: Boolean,
)

/**
 * Collapses duplicate events that share owner account, title, begin, end, and all-day flag.
 * Must be called AFTER space and Key filtering so a selected copy is never dropped in favour
 * of a filtered-out copy. Prefers the copy from the calendar with the higher access level.
 * Events whose calendar is missing or has a blank owner account are never collapsed.
 */
fun dedupeCalendarEvents(
    events: List<DeviceCalendarEvent>,
    calendars: List<DeviceCalendarInfo>,
): List<DeviceCalendarEvent> {
    if (events.size <= 1 || calendars.isEmpty()) return events
    val calById = calendars.associateBy { it.id }
    val result = ArrayList<DeviceCalendarEvent>(events.size)
    val indexByKey = HashMap<EventDedupeKey, Int>(events.size)
    val accessByKey = HashMap<EventDedupeKey, Int>(events.size)

    for (event in events) {
        val cal = calById[event.calendarId]
        val owner = cal?.ownerAccount?.trim()?.lowercase(Locale.US).orEmpty()
        if (owner.isEmpty()) {
            result.add(event)
            continue
        }
        val key = EventDedupeKey(
            ownerAccount = owner,
            title = event.title.trim(),
            startEpochMs = event.startEpochMs,
            endEpochMs = event.endEpochMs,
            allDay = event.allDay,
        )
        val access = cal?.accessLevel ?: 0
        val existingIdx = indexByKey[key]
        if (existingIdx == null) {
            indexByKey[key] = result.size
            accessByKey[key] = access
            result.add(event)
        } else {
            val prevAccess = accessByKey[key] ?: 0
            if (access > prevAccess) {
                result[existingIdx] = event
                accessByKey[key] = access
            }
        }
    }
    return result
}

/** Identity shared by every copy of one event; null when the calendar has no owner account. */
fun eventCopyKey(event: DeviceCalendarEvent, calendars: List<DeviceCalendarInfo>): String? {
    val owner = calendars.firstOrNull { it.id == event.calendarId }
        ?.ownerAccount?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        ?: return null
    return listOf(owner, event.title.trim(), event.startEpochMs, event.endEpochMs, event.allDay)
        .joinToString("\u001f")
}

/**
 * Hides the remaining copies of events removed in the app. A copy under a second account stays
 * on the phone until that account syncs, which would look as if Remove had not worked.
 */
fun hideRemovedCopies(
    events: List<DeviceCalendarEvent>,
    calendars: List<DeviceCalendarInfo>,
    removedKeys: Set<String>,
): List<DeviceCalendarEvent> =
    if (removedKeys.isEmpty()) events else events.filterNot { eventCopyKey(it, calendars) in removedKeys }
