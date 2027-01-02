package com.fromsukong.everything.tracking

import android.content.Context
import com.fromsukong.everything.data.EverythingJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Where one source has got to. [startMs] is fixed by the first collection, [markerMs] is how far the
 * source has been read and never moves back, and [recent] holds the ids already taken from the
 * stretch before the marker. That stretch is read again to catch rows that were written late.
 */
@Serializable
data class SourceCursor(
    val startMs: Long,
    val markerMs: Long,
    val recent: Map<String, Long> = emptyMap(),
) {
    /** Nothing timed before this is read: the first look-back, and the last switch back on. */
    fun floorMs(resumedAtMs: Long): Long = maxOf(startMs, resumedAtMs)

    fun fromMs(resumedAtMs: Long, overlapMs: Long): Long = maxOf(floorMs(resumedAtMs), markerMs - overlapMs)

    fun advance(toMs: Long, taken: Map<String, Long>, overlapMs: Long): SourceCursor {
        val marker = maxOf(markerMs, toMs)
        return copy(markerMs = marker, recent = (recent + taken).filterValues { it >= marker - overlapMs })
    }
}

class SourceCursorStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The saved cursor, or a new one that looks back seven days. It is saved before anything is read. */
    fun loadOrStart(source: String, nowMs: Long): SourceCursor {
        load(source)?.let { return it }
        val start = nowMs - TrackingRules.USAGE_LOOKBACK_MS
        return SourceCursor(startMs = start, markerMs = start).also { save(source, it) }
    }

    fun load(source: String): SourceCursor? =
        prefs.getString(source, null)?.let { stored ->
            runCatching { EverythingJson.decodeFromString<SourceCursor>(stored) }.getOrNull()
        }

    fun save(source: String, cursor: SourceCursor) {
        prefs.edit().putString(source, EverythingJson.encodeToString(cursor)).apply()
    }

    /** True for an hour after Health Connect failed, for example on its read limit. */
    fun isHealthBackingOff(nowMs: Long): Boolean {
        val since = prefs.getLong(KEY_HEALTH_FAILED_AT, 0L)
        return since > 0L && nowMs - since in 0L until HEALTH_BACKOFF_MS
    }

    fun setHealthFailed(nowMs: Long) {
        prefs.edit().putLong(KEY_HEALTH_FAILED_AT, nowMs).apply()
    }

    companion object {
        private const val PREFS_NAME = "everything_source_cursors"
        private const val KEY_HEALTH_FAILED_AT = "health_failed_at_ms"
        const val HEALTH_BACKOFF_MS = 60L * 60L * 1_000L
    }
}
