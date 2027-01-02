package com.fromsukong.everything.tracking

import android.content.Context

class TrackingPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val wasEnabled = isEnabled()
        val editor = prefs.edit().putBoolean(KEY_ENABLED, enabled)
        if (wasEnabled && !enabled) {
            editor.putBoolean(KEY_TURNED_OFF, true)
        }
        // Off means off: switching on again starts from now. Only the first switch-on looks back.
        if (!wasEnabled && enabled &&
            (prefs.getBoolean(KEY_TURNED_OFF, false) || prefs.contains(KEY_LAST_USAGE_MS))
        ) {
            editor.putLong(KEY_LAST_USAGE_MS, nowMs)
            editor.putLong(KEY_RESUMED_AT_MS, nowMs)
        }
        editor.apply()
    }

    /** When tracking was last switched back on; 0 until it has been switched off and on again. */
    fun getResumedAtMs(): Long = prefs.getLong(KEY_RESUMED_AT_MS, 0L)

    fun getLastUsageCollectedMs(): Long? =
        if (prefs.contains(KEY_LAST_USAGE_MS)) prefs.getLong(KEY_LAST_USAGE_MS, 0L).takeIf { it > 0L } else null

    /** Only moves forward, so a collection that was already running cannot reopen an off period. */
    fun setLastUsageCollectedMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_USAGE_MS, maxOf(ms, getLastUsageCollectedMs() ?: 0L)).apply()
    }

    fun getLastSentAtMs(): Long? =
        if (prefs.contains(KEY_LAST_SENT_AT_MS)) prefs.getLong(KEY_LAST_SENT_AT_MS, 0L).takeIf { it > 0L } else null

    fun setLastSentAtMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_SENT_AT_MS, ms).apply()
    }

    fun isServerNotReady(): Boolean = prefs.getBoolean(KEY_SERVER_NOT_READY, false)

    fun setServerNotReady(notReady: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val editor = prefs.edit().putBoolean(KEY_SERVER_NOT_READY, notReady)
        if (notReady) editor.putLong(KEY_NOT_READY_AT_MS, nowMs) else editor.remove(KEY_NOT_READY_AT_MS)
        editor.apply()
    }

    /** True for an hour after the server answered 403/404. A clock set back ends it early. */
    fun isUploadBackingOff(nowMs: Long): Boolean {
        val since = prefs.getLong(KEY_NOT_READY_AT_MS, 0L)
        return since > 0L && nowMs - since in 0L until TrackingRules.NOT_READY_BACKOFF_MS
    }

    fun getLastUploadAttemptMs(): Long = prefs.getLong(KEY_LAST_UPLOAD_ATTEMPT_MS, 0L)

    fun setLastUploadAttemptMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_UPLOAD_ATTEMPT_MS, ms).apply()
    }

    fun getLastUploadEnqueuedMs(): Long = prefs.getLong(KEY_LAST_UPLOAD_ENQUEUED_MS, 0L)

    fun setLastUploadEnqueuedMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_UPLOAD_ENQUEUED_MS, ms).apply()
    }

    fun hasRequestedLocationForeground(): Boolean = prefs.getBoolean(KEY_REQ_LOC_FG, false)

    fun markRequestedLocationForeground() {
        prefs.edit().putBoolean(KEY_REQ_LOC_FG, true).apply()
    }

    fun hasRequestedLocationBackground(): Boolean = prefs.getBoolean(KEY_REQ_LOC_BG, false)

    fun markRequestedLocationBackground() {
        prefs.edit().putBoolean(KEY_REQ_LOC_BG, true).apply()
    }

    fun hasRequestedSource(source: PhoneSource): Boolean = prefs.getBoolean(KEY_REQ_SOURCE + source.name, false)

    fun markRequestedSource(source: PhoneSource) {
        prefs.edit().putBoolean(KEY_REQ_SOURCE + source.name, true).apply()
    }

    /** Android stops showing the Health Connect request after the second refusal. */
    fun getHealthActivityRequestCount(): Int = prefs.getInt(KEY_REQ_HEALTH_COUNT, 0)

    fun countHealthActivityRequest() {
        prefs.edit().putInt(KEY_REQ_HEALTH_COUNT, getHealthActivityRequestCount() + 1).apply()
    }

    companion object {
        private const val KEY_REQ_SOURCE = "requested_source_"
        private const val KEY_REQ_HEALTH_COUNT = "requested_health_activity_count"
        private const val PREFS_NAME = "everything_tracking_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LAST_USAGE_MS = "last_usage_collected_ms"
        private const val KEY_LAST_SENT_AT_MS = "last_sent_at_ms"
        private const val KEY_SERVER_NOT_READY = "server_not_ready"
        private const val KEY_NOT_READY_AT_MS = "server_not_ready_at_ms"
        private const val KEY_TURNED_OFF = "turned_off_before"
        private const val KEY_RESUMED_AT_MS = "resumed_at_ms"
        private const val KEY_LAST_UPLOAD_ATTEMPT_MS = "last_upload_attempt_ms"
        private const val KEY_LAST_UPLOAD_ENQUEUED_MS = "last_upload_enqueued_ms"
        private const val KEY_REQ_LOC_FG = "requested_location_fg"
        private const val KEY_REQ_LOC_BG = "requested_location_bg"
    }
}
