package com.fromsukong.everything.data

import android.content.Context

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
    val lastEventCalendarId: Long? = null,
    val expandedSummaryCards: Set<SummaryCardKey> = emptySet(),
)

class UiPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UiPreferences {
        val lastEventCal = if (prefs.contains(KEY_LAST_EVENT_CALENDAR_ID)) {
            prefs.getLong(KEY_LAST_EVENT_CALENDAR_ID, -1L).takeIf { it >= 0L }
        } else {
            null
        }
        val parsedExpandedSummaryCards = prefs.getStringSet(KEY_EXPANDED_SUMMARY_CARDS, emptySet()).orEmpty()
            .mapNotNull { raw -> SummaryCardKey.fromStorageKey(raw) }
            .toSet()
        return UiPreferences(
            lastEventCalendarId = lastEventCal,
            expandedSummaryCards = parsedExpandedSummaryCards,
        )
    }

    fun setLastEventCalendarId(calendarId: Long) {
        prefs.edit().putLong(KEY_LAST_EVENT_CALENDAR_ID, calendarId).apply()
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
        private const val KEY_LAST_EVENT_CALENDAR_ID = "last_event_calendar_id"
        private const val KEY_REMOVED_EVENTS = "removed_event_copies"
        private const val KEY_EXPANDED_SUMMARY_CARDS = "expanded_summary_cards"
        private const val REMOVED_KEEP_MS = 24 * 60 * 60 * 1000L
    }
}
