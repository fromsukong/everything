package com.fromsukong.everything.data

import android.content.Context
import java.util.UUID

data class ServerConfig(
    val baseUrl: String,
    val bearerToken: String,
    val deviceId: String,
) {
    val isConfigured: Boolean
        get() = isAllowedServerUrl(baseUrl) && bearerToken.isNotBlank()
}

/**
 * Persists server connection config in app-private SharedPreferences.
 *
 * Security note: `android:allowBackup="false"` and `data_extraction_rules.xml` exclude
 * preferences from cloud backups and device transfers. For hardened production builds,
 * wrap the bearer token with an Android Keystore AES-GCM key or migrate to a
 * Keystore-backed DataStore wrapper.
 */
class ServerConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): ServerConfig {
        val deviceId = getOrCreateDeviceId()
        return ServerConfig(
            baseUrl = normalizeBaseUrl(prefs.getString(KEY_BASE_URL, "").orEmpty()),
            bearerToken = prefs.getString(KEY_BEARER_TOKEN, "").orEmpty().trim(),
            deviceId = deviceId,
        )
    }

    fun save(baseUrl: String, bearerToken: String, deviceId: String? = null) {
        val oldUrl = normalizeBaseUrl(prefs.getString(KEY_BASE_URL, "").orEmpty())
        val oldDeviceId = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val cleanToken = bearerToken.trim()
        val finalDeviceId = deviceId?.trim()?.takeIf { it.isNotEmpty() } ?: getOrCreateDeviceId()
        val targetChanged = cleanUrl != oldUrl || (oldDeviceId != null && finalDeviceId != oldDeviceId)
        val editor = prefs.edit()
            .putString(KEY_BASE_URL, cleanUrl)
            .putString(KEY_BEARER_TOKEN, cleanToken)
            .putString(KEY_DEVICE_ID, finalDeviceId)
        if (targetChanged) {
            editor.remove(KEY_HEALTH_CHANGES_TOKEN)
            editor.remove(KEY_HEALTH_SLEEP_CHANGES_TOKEN)
            editor.remove(KEY_HEALTH_WEIGHT_CHANGES_TOKEN)
        }
        editor.apply()
    }

    fun clearCredentials() {
        prefs.edit()
            .remove(KEY_BASE_URL)
            .remove(KEY_BEARER_TOKEN)
            .remove(KEY_HEALTH_CHANGES_TOKEN)
            .remove(KEY_HEALTH_SLEEP_CHANGES_TOKEN)
            .remove(KEY_HEALTH_WEIGHT_CHANGES_TOKEN)
            .apply()
    }

    fun getHealthSleepChangesToken(): String? =
        prefs.getString(KEY_HEALTH_SLEEP_CHANGES_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun setHealthSleepChangesToken(token: String?) {
        updateToken(KEY_HEALTH_SLEEP_CHANGES_TOKEN, token)
    }

    fun getHealthWeightChangesToken(): String? =
        prefs.getString(KEY_HEALTH_WEIGHT_CHANGES_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun setHealthWeightChangesToken(token: String?) {
        updateToken(KEY_HEALTH_WEIGHT_CHANGES_TOKEN, token)
    }

    fun clearHealthChangesTokens() {
        prefs.edit()
            .remove(KEY_HEALTH_CHANGES_TOKEN)
            .remove(KEY_HEALTH_SLEEP_CHANGES_TOKEN)
            .remove(KEY_HEALTH_WEIGHT_CHANGES_TOKEN)
            .apply()
    }

    private fun updateToken(key: String, token: String?) {
        val editor = prefs.edit()
        if (token.isNullOrBlank()) {
            editor.remove(key)
        } else {
            editor.putString(key, token)
        }
        editor.apply()
    }

    private fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val generated = "android-${UUID.randomUUID().toString().take(8)}"
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    companion object {
        private const val PREFS_NAME = "everything_server_config"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_BEARER_TOKEN = "bearer_token"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_HEALTH_CHANGES_TOKEN = "health_changes_token"
        private const val KEY_HEALTH_SLEEP_CHANGES_TOKEN = "health_sleep_changes_token"
        private const val KEY_HEALTH_WEIGHT_CHANGES_TOKEN = "health_weight_changes_token"
    }
}
