package com.fromsukong.everything.reminders

import android.content.Context
import com.fromsukong.everything.data.EverythingJson
import kotlinx.serialization.encodeToString

class ReminderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadScheduled(): List<PlannedAlarm> {
        val raw = prefs.getString(KEY_SCHEDULED, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching { EverythingJson.decodeFromString<List<PlannedAlarm>>(raw) }.getOrDefault(emptyList())
    }

    fun saveScheduled(alarms: List<PlannedAlarm>) {
        prefs.edit()
            .putString(KEY_SCHEDULED, EverythingJson.encodeToString(alarms))
            .apply()
    }

    fun loadDeliveredKeys(): Set<String> =
        prefs.getStringSet(KEY_DELIVERED, emptySet()).orEmpty().toSet()

    fun markDelivered(key: String) {
        val current = loadDeliveredKeys().toMutableList()
        if (key !in current) {
            current.add(key)
        }
        val trimmed = if (current.size > MAX_DELIVERED_KEYS) {
            current.takeLast(MAX_DELIVERED_KEYS)
        } else {
            current
        }
        prefs.edit()
            .putStringSet(KEY_DELIVERED, trimmed.toSet())
            .apply()
    }

    fun hasRequestedNotificationPermission(): Boolean =
        prefs.getBoolean(KEY_ASKED_PERMISSION, false)

    fun markRequestedNotificationPermission() {
        prefs.edit().putBoolean(KEY_ASKED_PERMISSION, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "everything_reminders"
        private const val KEY_SCHEDULED = "scheduled_alarms"
        private const val KEY_DELIVERED = "delivered_keys"
        private const val KEY_ASKED_PERMISSION = "asked_notification_permission"
        private const val MAX_DELIVERED_KEYS = 500
    }
}
