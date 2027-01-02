package com.fromsukong.everything.tracking

import android.content.Context

class TrackingPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getLastUsageCollectedMs(): Long? =
        if (prefs.contains(KEY_LAST_USAGE_MS)) prefs.getLong(KEY_LAST_USAGE_MS, 0L).takeIf { it > 0L } else null

    fun setLastUsageCollectedMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_USAGE_MS, ms).apply()
    }

    fun getLastSentAtMs(): Long? =
        if (prefs.contains(KEY_LAST_SENT_AT_MS)) prefs.getLong(KEY_LAST_SENT_AT_MS, 0L).takeIf { it > 0L } else null

    fun setLastSentAtMs(ms: Long) {
        prefs.edit().putLong(KEY_LAST_SENT_AT_MS, ms).apply()
    }

    fun isServerNotReady(): Boolean = prefs.getBoolean(KEY_SERVER_NOT_READY, false)

    fun setServerNotReady(notReady: Boolean) {
        prefs.edit().putBoolean(KEY_SERVER_NOT_READY, notReady).apply()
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

    companion object {
        private const val PREFS_NAME = "everything_tracking_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LAST_USAGE_MS = "last_usage_collected_ms"
        private const val KEY_LAST_SENT_AT_MS = "last_sent_at_ms"
        private const val KEY_SERVER_NOT_READY = "server_not_ready"
        private const val KEY_LAST_UPLOAD_ATTEMPT_MS = "last_upload_attempt_ms"
        private const val KEY_LAST_UPLOAD_ENQUEUED_MS = "last_upload_enqueued_ms"
        private const val KEY_REQ_LOC_FG = "requested_location_fg"
        private const val KEY_REQ_LOC_BG = "requested_location_bg"
    }
}
