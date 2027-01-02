package com.fromsukong.everything.calendar

import android.content.Context
import kotlinx.serialization.Serializable

@Serializable
data class DeviceCalendarSyncItem(
    val calendarId: Long,
    val name: String,
    val color: String,
    val accessLevel: Int,
    val ownerAccount: String,
    val accountType: String,
    val spaceId: String? = null,
    val isKey: Boolean,
)

@Serializable
data class DeviceCalendarSyncEventItem(
    val calendarId: Long,
    val eventId: Long,
    val begin: Long,
    val end: Long,
    val title: String,
    val allDay: Boolean,
)

@Serializable
data class DeviceCalendarSyncRequest(
    val deviceId: String,
    val from: String,
    val to: String,
    val calendars: List<DeviceCalendarSyncItem>,
    val events: List<DeviceCalendarSyncEventItem>,
)

@Serializable
data class DeviceCalendarDto(
    val key: String,
    val name: String,
    val color: String,
    val accessLevel: Int = 0,
    val spaceId: String? = null,
    val isKey: Boolean = false,
    val ownerKey: String = "",
)

@Serializable
data class EventPersonDto(
    val contactId: String,
    val name: String,
) {
    override fun toString(): String = "EventPersonDto(contactId=$contactId, name=<redacted>)"
}

@Serializable
data class DeviceCalendarEventDto(
    val calendarKey: String,
    val eventId: Long,
    val title: String,
    val startIso: String,
    val endIso: String,
    val allDay: Boolean = false,
    val startDate: String? = null,
    val endDate: String? = null,
    val people: List<EventPersonDto> = emptyList(),
)

@Serializable
data class DeviceCalendarEventsResponse(
    val calendars: List<DeviceCalendarDto> = emptyList(),
    val events: List<DeviceCalendarEventDto> = emptyList(),
)

data class CalendarSyncState(
    val lastPayloadHash: String? = null,
    val lastSentAtMs: Long? = null,
    val lastError: String? = null,
    val deferUntilMs: Long? = null,
)

class CalendarSyncStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): CalendarSyncState {
        val hash = prefs.getString(KEY_LAST_HASH, null)?.takeIf { it.isNotBlank() }
        val sentAt = if (prefs.contains(KEY_LAST_SENT_AT_MS)) prefs.getLong(KEY_LAST_SENT_AT_MS, 0L) else null
        val err = prefs.getString(KEY_LAST_ERROR, null)?.takeIf { it.isNotBlank() }
        val deferUntil = if (prefs.contains(KEY_DEFER_UNTIL_MS)) prefs.getLong(KEY_DEFER_UNTIL_MS, 0L) else null
        return CalendarSyncState(
            lastPayloadHash = hash,
            lastSentAtMs = sentAt?.takeIf { it > 0L },
            lastError = err,
            deferUntilMs = deferUntil?.takeIf { it > 0L },
        )
    }

    fun recordSuccess(payloadHash: String, nowMs: Long) {
        prefs.edit()
            .putString(KEY_LAST_HASH, payloadHash)
            .putLong(KEY_LAST_SENT_AT_MS, nowMs)
            .remove(KEY_LAST_ERROR)
            .remove(KEY_DEFER_UNTIL_MS)
            .apply()
    }

    fun recordMissingWriteScope(nowMs: Long) {
        prefs.edit()
            .putString(KEY_LAST_ERROR, MISSING_WRITE_CALENDAR_MESSAGE)
            .putLong(KEY_DEFER_UNTIL_MS, nowMs + DEFER_MS)
            .apply()
    }

    fun recordMissingApi(nowMs: Long) {
        prefs.edit()
            .remove(KEY_LAST_ERROR)
            .putLong(KEY_DEFER_UNTIL_MS, nowMs + DEFER_MS)
            .apply()
    }

    fun clearBackoff() {
        prefs.edit()
            .remove(KEY_LAST_ERROR)
            .remove(KEY_DEFER_UNTIL_MS)
            .apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val MISSING_WRITE_CALENDAR_MESSAGE = "Server token lacks write:calendar"
        const val DEFER_MS = 6L * 60L * 60L * 1000L
        private const val PREFS_NAME = "everything_calendar_sync"
        private const val KEY_LAST_HASH = "last_payload_hash"
        private const val KEY_LAST_SENT_AT_MS = "last_sent_at_ms"
        private const val KEY_LAST_ERROR = "last_error"
        private const val KEY_DEFER_UNTIL_MS = "defer_until_ms"
    }
}
