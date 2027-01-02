package com.fromsukong.everything.data

import android.content.Context
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.decodeStoredSpace
import kotlinx.serialization.encodeToString

enum class SummaryCardKey(val storageKey: String) {
    TIME("time"),
    TASKS("tasks"),
    HABITS("habits"),
    BODY("body"),
    ;

    companion object {
        fun fromStorageKey(raw: String): SummaryCardKey? =
            entries.firstOrNull { it.storageKey == raw }
    }
}

data class UiPreferences(
    val selectedSpace: SpaceSelection = SpaceSelection.Personal,
    val calendarSpaceIds: Map<Long, String> = emptyMap(),
    val lastEventCalendarBySpace: Map<String, Long> = emptyMap(),
    val expandedSummaryCards: Set<SummaryCardKey> = emptySet(),
)

class UiPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UiPreferences {
        val rawSpace = prefs.getString(KEY_SELECTED_SPACE_ID, null)?.takeIf { it.isNotBlank() }
        val resolvedSpace = decodeStoredSpace(rawSpace)
        if (rawSpace == null) {
            prefs.edit().putString(KEY_SELECTED_SPACE_ID, SpaceSelection.STORAGE_PERSONAL).apply()
        }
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
        val parsedExpandedSummaryCards = prefs.getStringSet(KEY_EXPANDED_SUMMARY_CARDS, emptySet()).orEmpty()
            .mapNotNull { raw -> SummaryCardKey.fromStorageKey(raw) }
            .toSet()
        return UiPreferences(
            selectedSpace = resolvedSpace,
            calendarSpaceIds = parsedCalendarSpaces,
            lastEventCalendarBySpace = parsedLastEventCals,
            expandedSummaryCards = parsedExpandedSummaryCards,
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

    fun setLastEventCalendar(space: SpaceSelection, calendarId: Long) {
        val current = load().lastEventCalendarBySpace.toMutableMap()
        current[space.storageKey] = calendarId
        prefs.edit()
            .putString(KEY_LAST_EVENT_CALENDARS, EverythingJson.encodeToString(current))
            .apply()
    }

    fun setSummaryExpanded(key: SummaryCardKey, expanded: Boolean) {
        val current = load().expandedSummaryCards.toMutableSet()
        if (expanded) {
            current.add(key)
        } else {
            current.remove(key)
        }
        val encoded = current.map { it.storageKey }.toSet()
        prefs.edit().putStringSet(KEY_EXPANDED_SUMMARY_CARDS, encoded).apply()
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

    companion object {
        private const val PREFS_NAME = "everything_ui_prefs"
        private const val KEY_SELECTED_SPACE_ID = "selected_space_id"
        private const val KEY_CALENDAR_SPACES = "calendar_space_map"
        private const val KEY_LAST_EVENT_CALENDARS = "last_event_calendar_by_space"
        private const val KEY_REMOVED_EVENTS = "removed_event_copies"
        private const val KEY_EXPANDED_SUMMARY_CARDS = "expanded_summary_cards"
        private const val REMOVED_KEEP_MS = 24 * 60 * 60 * 1000L
    }
}
