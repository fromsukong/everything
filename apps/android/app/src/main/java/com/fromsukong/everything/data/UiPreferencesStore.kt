package com.fromsukong.everything.data

import android.content.Context

data class UiPreferences(
    val selectedSpaceId: String? = null,
    val pinnedSlot1: String = DEFAULT_PINNED_SLOT_1,
    val pinnedSlot2: String = DEFAULT_PINNED_SLOT_2,
    val keyCalendarIds: Set<Long> = emptySet(),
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
        val rawCalendarIds = prefs.getStringSet(KEY_CALENDAR_IDS, emptySet()).orEmpty()
        val parsedCalendarIds = rawCalendarIds.mapNotNull { it.toLongOrNull() }.toSet()
        return UiPreferences(
            selectedSpaceId = prefs.getString(KEY_SELECTED_SPACE_ID, null)?.takeIf { it.isNotBlank() },
            pinnedSlot1 = prefs.getString(KEY_PINNED_SLOT_1, UiPreferences.DEFAULT_PINNED_SLOT_1)
                ?.takeIf { it.isNotBlank() } ?: UiPreferences.DEFAULT_PINNED_SLOT_1,
            pinnedSlot2 = prefs.getString(KEY_PINNED_SLOT_2, UiPreferences.DEFAULT_PINNED_SLOT_2)
                ?.takeIf { it.isNotBlank() } ?: UiPreferences.DEFAULT_PINNED_SLOT_2,
            keyCalendarIds = parsedCalendarIds,
            hasPromptedKeyCalendars = prefs.getBoolean(KEY_HAS_PROMPTED_CALENDARS, false),
            timeMode = prefs.getString(KEY_TIME_MODE, UiPreferences.DEFAULT_TIME_MODE)
                ?.takeIf { it == "key" || it == "all" } ?: UiPreferences.DEFAULT_TIME_MODE,
        )
    }

    fun setSelectedSpaceId(spaceId: String?) {
        val editor = prefs.edit()
        if (spaceId.isNullOrBlank()) {
            editor.remove(KEY_SELECTED_SPACE_ID)
        } else {
            editor.putString(KEY_SELECTED_SPACE_ID, spaceId)
        }
        editor.apply()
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

    fun setTimeMode(mode: String) {
        prefs.edit().putString(KEY_TIME_MODE, mode).apply()
    }

    companion object {
        private const val PREFS_NAME = "everything_ui_prefs"
        private const val KEY_SELECTED_SPACE_ID = "selected_space_id"
        private const val KEY_PINNED_SLOT_1 = "pinned_slot_1"
        private const val KEY_PINNED_SLOT_2 = "pinned_slot_2"
        private const val KEY_CALENDAR_IDS = "key_calendar_ids"
        private const val KEY_HAS_PROMPTED_CALENDARS = "has_prompted_key_calendars"
        private const val KEY_TIME_MODE = "time_mode"
    }
}
