package com.fromsukong.everything.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.data.normalizeBaseUrl
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.sync.SyncWorker
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

data class MainUiState(
    val config: ServerConfig = ServerConfig(baseUrl = "", bearerToken = "", deviceId = ""),
    val today: TodayResponse? = null,
    val snapshotFetchedAtMs: Long? = null,
    val optimisticallyCompletedIds: Set<String> = emptySet(),
    val pendingOutboxCount: Int = 0,
    val isSyncing: Boolean = false,
    val isOnline: Boolean = false,
    val lastSyncError: String? = null,
    val statusMessage: String? = null,
    val healthAvailability: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val healthPermissionsGranted: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestStatus: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val configStore = ServerConfigStore(appContext)
    private val dao = EverythingDatabase.getInstance(appContext).outboxDao()
    private val api = EverythingApi()
    private val healthReader = HealthConnectReader(appContext)

    private val _uiState = MutableStateFlow(
        MainUiState(
            config = configStore.load(),
            healthAvailability = healthReader.availability(),
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeLocalState()
        refreshHealthStatus()
        if (_uiState.value.config.isConfigured) {
            SyncWorker.schedulePeriodic(appContext)
            syncNow()
        }
    }

    private fun observeLocalState() {
        viewModelScope.launch {
            dao.observePendingCount().collect { count ->
                _uiState.update { it.copy(pendingOutboxCount = count) }
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(EverythingDatabase.SNAPSHOT_TODAY_KEY).collect { snapshot ->
                val decoded = snapshot?.let {
                    runCatching {
                        EverythingJson.decodeFromString<TodayResponse>(it.payloadJson)
                    }.getOrNull()
                }
                _uiState.update {
                    it.copy(
                        today = decoded,
                        snapshotFetchedAtMs = snapshot?.fetchedAtMs,
                    )
                }
            }
        }
    }

    fun refreshHealthStatus() {
        viewModelScope.launch {
            val availability = healthReader.availability()
            val granted = if (availability == HealthAvailability.AVAILABLE) {
                healthReader.hasAllPermissions()
            } else {
                false
            }
            _uiState.update {
                it.copy(
                    healthAvailability = availability,
                    healthPermissionsGranted = granted,
                )
            }
        }
    }

    fun onHealthPermissionsResult() {
        refreshHealthStatus()
        if (_uiState.value.config.isConfigured) {
            syncNow()
        }
    }

    fun openSettings() {
        _uiState.update {
            it.copy(
                showSettingsDialog = true,
                connectionTestStatus = null,
            )
        }
    }

    fun closeSettings() {
        _uiState.update {
            it.copy(
                showSettingsDialog = false,
                connectionTestStatus = null,
            )
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun testConnection(rawBaseUrl: String) {
        val cleaned = normalizeBaseUrl(rawBaseUrl)
        if (!isAllowedServerUrl(cleaned)) {
            _uiState.update {
                it.copy(
                    connectionTestStatus = "Use https:// (or http:// only for localhost / 100.64.0.0/10).",
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestStatus = null) }
            val result = api.checkHealth(cleaned)
            val status = result.fold(
                onSuccess = { if (it.ok) "Connected (/health ok)" else "Server responded ok=false" },
                onFailure = { "Failed: ${it.message ?: "unreachable"}" },
            )
            _uiState.update { it.copy(isTestingConnection = false, connectionTestStatus = status) }
        }
    }

    fun saveSettings(rawBaseUrl: String, rawToken: String, rawDeviceId: String): String? {
        val cleanedUrl = normalizeBaseUrl(rawBaseUrl)
        val cleanedToken = rawToken.trim()
        if (!isAllowedServerUrl(cleanedUrl)) {
            return "Server URL must use https:// (or http:// only for localhost / Tailscale 100.64.0.0/10)."
        }
        if (cleanedToken.isEmpty()) {
            return "Scoped bearer token is required."
        }
        configStore.save(cleanedUrl, cleanedToken, rawDeviceId)
        val updated = configStore.load()
        _uiState.update {
            it.copy(
                config = updated,
                showSettingsDialog = false,
                connectionTestStatus = null,
                lastSyncError = null,
                statusMessage = "Server settings saved",
            )
        }
        SyncWorker.schedulePeriodic(appContext)
        syncNow()
        return null
    }

    fun clearCredentials() {
        configStore.clearCredentials()
        _uiState.update {
            it.copy(
                config = configStore.load(),
                showSettingsDialog = false,
                isOnline = false,
                lastSyncError = null,
                statusMessage = "Credentials cleared",
            )
        }
    }

    fun syncNow() {
        if (!_uiState.value.config.isConfigured || _uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            val outcome = SyncWorker.syncNow(appContext, api)
            _uiState.update { state ->
                state.copy(
                    isSyncing = false,
                    isOnline = outcome.refreshedToday,
                    lastSyncError = outcome.errorMessage,
                    optimisticallyCompletedIds = if (outcome.refreshedToday) {
                        emptySet()
                    } else {
                        state.optimisticallyCompletedIds
                    },
                )
            }
        }
    }

    fun captureTask(rawTitle: String): Boolean {
        val title = rawTitle.trim()
        if (title.isEmpty()) return false
        val clipped = title.take(300)
        viewModelScope.launch {
            val payload = CreateTaskRequest(
                title = clipped,
                priority = 3,
                status = "inbox",
            )
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "task:create:${UUID.randomUUID()}",
                    kind = OutboxKind.CREATE_TASK,
                    payloadJson = EverythingJson.encodeToString(payload),
                    createdAtMs = System.currentTimeMillis(),
                ),
            )
            _uiState.update { it.copy(statusMessage = "Task queued") }
            if (_uiState.value.config.isConfigured) {
                SyncWorker.enqueueOneTime(appContext)
                syncNow()
            }
        }
        return true
    }

    fun completeTask(task: TaskDto) {
        _uiState.update { state ->
            state.copy(optimisticallyCompletedIds = state.optimisticallyCompletedIds + task.id)
        }
        viewModelScope.launch {
            val payload = CompleteTaskOutboxPayload(
                taskId = task.id,
                expectedRev = task.rev,
            )
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "task:complete:${task.id}:${task.rev}",
                    kind = OutboxKind.COMPLETE_TASK,
                    payloadJson = EverythingJson.encodeToString(payload),
                    createdAtMs = System.currentTimeMillis(),
                ),
            )
            if (_uiState.value.config.isConfigured) {
                SyncWorker.enqueueOneTime(appContext)
                syncNow()
            }
        }
    }

    fun logManualWeight(rawWeight: String): Boolean {
        val value = rawWeight.trim().replace(',', '.').toDoubleOrNull()
        if (value == null || !value.isFinite() || value !in 20.0..400.0) {
            _uiState.update { it.copy(statusMessage = "Enter weight between 20 and 400 kg") }
            return false
        }
        viewModelScope.launch {
            val config = _uiState.value.config
            val nowIso = Instant.now().toString()
            val payload = WeightLogRequest(
                deviceId = config.deviceId.ifBlank { "android-local" },
                valueNum = value,
                unit = "kg",
                measuredAt = nowIso,
                source = "manual",
            )
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "weight:manual:${UUID.randomUUID()}",
                    kind = OutboxKind.WEIGHT_LOG,
                    payloadJson = EverythingJson.encodeToString(payload),
                    createdAtMs = System.currentTimeMillis(),
                ),
            )
            _uiState.update { it.copy(statusMessage = "Weight queued") }
            if (config.isConfigured) {
                SyncWorker.enqueueOneTime(appContext)
                syncNow()
            }
        }
        return true
    }
}
