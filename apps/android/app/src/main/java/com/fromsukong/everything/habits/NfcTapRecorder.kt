package com.fromsukong.everything.habits

import android.content.Context
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.tracking.ActivityUploader

const val HABITS_CACHE_KEY = "habits_latest"

data class NfcTapOutcome(
    val accepted: Boolean,
    val message: String,
    val habitName: String? = null,
)

/**
 * Records an explicit NFC tap into the existing tracked_events queue and triggers upload,
 * even when "Track my activity" is switched off. Never logs tag ids or habit names.
 */
object NfcTapRecorder {
    suspend fun recordTagTap(
        context: Context,
        rawTagId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): NfcTapOutcome {
        val event = buildNfcTrackedEvent(rawTagId, nowMs)
            ?: return NfcTapOutcome(accepted = false, message = "")
        val appContext = context.applicationContext
        val db = EverythingDatabase.getInstance(appContext)
        db.trackedEventDao().record(event)
        // Explicit user tap: always enqueue upload regardless of background tracking toggle.
        runCatching { ActivityUploader.enqueueNow(appContext, nowMs) }
        val habitName = lookupCachedHabitName(db, rawTagId)
        return NfcTapOutcome(
            accepted = true,
            message = formatNfcTapMessage(habitName),
            habitName = habitName,
        )
    }

    private suspend fun lookupCachedHabitName(
        db: EverythingDatabase,
        rawTagId: String,
    ): String? {
        val raw = db.outboxDao().getSnapshot(HABITS_CACHE_KEY)?.payloadJson ?: return null
        val habits = runCatching {
            EverythingJson.decodeFromString<HabitsListResponse>(raw).habits
        }.getOrNull() ?: return null
        return matchHabitForTag(habits, rawTagId)?.name
    }
}
