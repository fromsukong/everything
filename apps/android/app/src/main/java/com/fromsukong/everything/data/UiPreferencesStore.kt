package com.fromsukong.everything.data

import android.content.Context
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.decodeStoredSpace
import kotlinx.serialization.encodeToString

data class UiPreferences(
    val selectedSpace: SpaceSelection = SpaceSelection.Personal,
    val pinnedSlot1: String = DEFAULT_PINNED_SLOT_1,
    val pinnedSlot2: String = DEFAULT_PINNED_SLOT_2,
    val keyCalendarIds: Set<Long> = emptySet(),
    val calendarSpaceIds: Map<Long, String> = emptyMap(),
    val lastEventCalendarBySpace: Map<String, Long> = emptyMap(),
    val hasPromptedKeyCalendars: Boolean = false,
    val timeMode: String = DEFAULT_TIME_MODE,
) {
    companion object {
        const val DEFAULT_PINNED_SLOT_1 = "tasks"
        const val DEFAULT_PINNED_SLOT_2 = "time"
        const val DEFAULT_TIME_MODE = "key"
    }
}

class UiPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UiPreferences {
        val rawSpace = prefs.getString(KEY_SELECTED_SPACE_ID, null)?.takeIf { it.isNotBlank() }
        val resolvedSpace = decodeStoredSpace(rawSpace)
        if (rawSpace == null) {
            prefs.edit().putString(KEY_SELECTED_SPACE_ID, SpaceSelection.STORAGE_PERSONAL).apply()
        }
        val rawCalendarIds = prefs.getStringSet(KEY_CALENDAR_IDS, emptySet()).orEmpty()
        val parsedCalendarIds = rawCalendarIds.mapNotNull { it.toLongOrNull() }.toSet()
        val rawCalendarSpaces = prefs.getString(KEY_CALENDAR_SPACES, null)
        val parsedCalendarSpaces = rawCalendarSpaces
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                runCatching { EverythingJson.decodeFromString<Map<String, String>>(raw) }
                    .getOrNull()
                    ?.entries
                    ?.mapNotNull { (k, v) ->
                        val calId = k.toLongOrNull() ?: return@mapNotNull null
                        val projId = v.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        calId to projId
                    }
                    ?.toMap()
            }
            .orEmpty()
        val rawLastEventCals = prefs.getString(KEY_LAST_EVENT_CALENDARS, null)
        val parsedLastEventCals = rawLastEventCals
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                runCatching { EverythingJson.decodeFromString<Map<String, Long>>(raw) }.getOrNull()
            }
            .orEmpty()
        return UiPreferences(
            selectedSpace = resolvedSpace,
            pinnedSlot1 = prefs.getString(KEY_PINNED_SLOT_1, UiPreferences.DEFAULT_PINNED_SLOT_1)
                ?.takeIf { it.isNotBlank() } ?: UiPreferences.DEFAULT_PINNED_SLOT_1,
            pinnedSlot2 = prefs.getString(KEY_PINNED_SLOT_2, UiPreferences.DEFAULT_PINNED_SLOT_2)
                ?.takeIf { it.isNotBlank() } ?: UiPreferences.DEFAULT_PINNED_SLOT_2,
            keyCalendarIds = parsedCalendarIds,
            calendarSpaceIds = parsedCalendarSpaces,
            lastEventCalendarBySpace = parsedLastEventCals,
            hasPromptedKeyCalendars = prefs.getBoolean(KEY_HAS_PROMPTED_CALENDARS, false),
            timeMode = prefs.getString(KEY_TIME_MODE, UiPreferences.DEFAULT_TIME_MODE)
                ?.takeIf { it == "key" || it == "all" } ?: UiPreferences.DEFAULT_TIME_MODE,
        )
    }

    fun setSelectedSpace(space: SpaceSelection) {
        prefs.edit().putString(KEY_SELECTED_SPACE_ID, space.storageKey).apply()
    }

    fun setCalendarSpaceIds(assignments: Map<Long, String>) {
        val cleaned = assignments
            .mapNotNull { (calId, projId) ->
                val trimmed = projId.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                calId.toString() to trimmed
            }
            .toMap()
        prefs.edit()
            .putString(KEY_CALENDAR_SPACES, EverythingJson.encodeToString(cleaned))
            .apply()
    }

    fun setPinnedSlots(slot1: String, slot2: String) {
        prefs.edit()
            .putString(KEY_PINNED_SLOT_1, slot1)
            .putString(KEY_PINNED_SLOT_2, slot2)
            .apply()
    }

    fun setKeyCalendarIds(ids: Set<Long>) {
        prefs.edit()
            .putStringSet(KEY_CALENDAR_IDS, ids.map { it.toString() }.toSet())
            .putBoolean(KEY_HAS_PROMPTED_CALENDARS, true)
            .apply()
    }

    fun markKeyCalendarsPrompted() {
        prefs.edit().putBoolean(KEY_HAS_PROMPTED_CALENDARS, true).apply()
    }

    fun setLastEventCalendar(space: SpaceSelection, calendarId: Long) {
        val current = load().lastEventCalendarBySpace.toMutableMap()
        current[space.storageKey] = calendarId
        prefs.edit()
            .putString(KEY_LAST_EVENT_CALENDARS, EverythingJson.encodeToString(current))
            .apply()
    }

    /** Removed events whose end is not more than a day past; see `hideRemovedCopies`. */
    fun removedEventCopies(nowMs: Long): Set<String> =
        prefs.getStringSet(KEY_REMOVED_EVENTS, emptySet()).orEmpty()
            .mapNotNull { row ->
                val endMs = row.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
                row.substringAfter('|').takeIf { endMs > nowMs - REMOVED_KEEP_MS }
            }
            .toSet()

    fun addRemovedEventCopy(key: String, endEpochMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val kept = prefs.getStringSet(KEY_REMOVED_EVENTS, emptySet()).orEmpty()
            .filter { (it.substringBefore('|').toLongOrNull() ?: 0L) > nowMs - REMOVED_KEEP_MS }
        prefs.edit().putStringSet(KEY_REMOVED_EVENTS, (kept + "$endEpochMs|$key").toSet()).apply()
    }

    fun setTimeMode(mode: String) {
        prefs.edit().putString(KEY_TIME_MODE, mode).apply()
    }

    companion object {
        private const val PREFS_NAME = "everything_ui_prefs"
        private const val KEY_SELECTED_SPACE_ID = "selected_space_id"
        private const val KEY_PINNED_SLOT_1 = "pinned_slot_1"
        private const val KEY_PINNED_SLOT_2 = "pinned_slot_2"
        private const val KEY_CALENDAR_IDS = "key_calendar_ids"
        private const val KEY_CALENDAR_SPACES = "calendar_space_map"
        private const val KEY_LAST_EVENT_CALENDARS = "last_event_calendar_by_space"
        private const val KEY_HAS_PROMPTED_CALENDARS = "has_prompted_key_calendars"
        private const val KEY_TIME_MODE = "time_mode"
        private const val KEY_REMOVED_EVENTS = "removed_event_copies"
        private const val REMOVED_KEEP_MS = 24 * 60 * 60 * 1000L
    }
}
