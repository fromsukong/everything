package com.fromsukong.everything.ui

import android.app.Application
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ParaListResponse
import com.fromsukong.everything.data.SERVER_URL_POLICY_MESSAGE
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.data.normalizeBaseUrl
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.parseQuickCaptureDate
import com.fromsukong.everything.domain.resolveStoredSpace
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.BankApps
import com.fromsukong.everything.money.CaptureSelection
import com.fromsukong.everything.sync.SyncWorker
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val configStore = ServerConfigStore(appContext)
    private val uiPrefs = UiPreferencesStore(appContext)
    private val dao = EverythingDatabase.getInstance(appContext).outboxDao()
    private val api = EverythingApi()
    private val healthReader = HealthConnectReader(appContext)
    private val calendarReader = DeviceCalendarReader(appContext)
    private val captureSelection = CaptureSelection(appContext)
    private val moneySelectionMutex = Mutex()
    private val keyCalendarLock = Any()
    private val undoSeq = AtomicLong(1L)

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeLocalState()
        refreshHealthStatus()
        refreshCalendars()
        refreshMoneyStatus()
        if (_uiState.value.config.isConfigured) {
            SyncWorker.schedulePeriodic(appContext)
            syncNow()
        }
    }

    private fun initialState(): MainUiState {
        val prefs = uiPrefs.load()
        return MainUiState(
            config = configStore.load(),
            healthAvailability = healthReader.availability(),
            calendarPermissionGranted = calendarReader.hasPermission(),
            keyCalendarIds = prefs.keyCalendarIds,
            calendarSpaceIds = prefs.calendarSpaceIds,
            hasPromptedKeyCalendars = prefs.hasPromptedKeyCalendars,
            selectedSpace = prefs.selectedSpace,
            pinnedSlot1 = AppDestination.fromId(prefs.pinnedSlot1, AppDestination.TASKS),
            pinnedSlot2 = AppDestination.fromId(prefs.pinnedSlot2, AppDestination.TIME),
            timeMode = TimeMode.fromId(prefs.timeMode),
        )
    }

    private fun observeLocalState() {
        viewModelScope.launch {
            dao.observePendingCount().collect { count -> _uiState.update { it.copy(pendingOutboxCount = count) } }
        }
        viewModelScope.launch {
            dao.observeDeadCount().collect { count -> _uiState.update { it.copy(deadOutboxCount = count) } }
        }
        viewModelScope.launch {
            dao.observeSnapshot(EverythingDatabase.SNAPSHOT_TODAY_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<TodayResponse>(it.payloadJson) }.getOrNull() }
                var migratedSpace: SpaceSelection? = null
                _uiState.update { s ->
                    val nextPara = s.paraItems.ifEmpty { decoded?.paraItems.orEmpty() }
                    val resolved = resolveStoredSpace(s.selectedSpace, nextPara)
                    if (resolved != s.selectedSpace) migratedSpace = resolved
                    s.copy(today = decoded, paraItems = nextPara, selectedSpace = resolved, snapshotFetchedAtMs = snapshot?.fetchedAtMs)
                }
                migratedSpace?.let(uiPrefs::setSelectedSpace)
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_TASKS_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<TasksListResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) _uiState.update { it.copy(allTasks = decoded.tasks) }
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_PARA_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<ParaListResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) {
                    var migratedSpace: SpaceSelection? = null
                    _uiState.update { s ->
                        val resolved = resolveStoredSpace(s.selectedSpace, decoded.items)
                        if (resolved != s.selectedSpace) migratedSpace = resolved
                        s.copy(paraItems = decoded.items, selectedSpace = resolved)
                    }
                    migratedSpace?.let(uiPrefs::setSelectedSpace)
                }
            }
        }
    }

    fun refreshOnResume() {
        _uiState.update { it.copy(nowInstant = Instant.now()) }
        refreshHealthStatus()
        refreshCalendars()
        refreshMoneyStatus()
        if (_uiState.value.activeDestination == AppDestination.MONEY) refreshMoneySummary()
    }

    fun refreshHealthStatus() {
        viewModelScope.launch {
            val availability = healthReader.availability()
            if (availability != HealthAvailability.AVAILABLE) {
                _uiState.update {
                    it.copy(
                        healthAvailability = availability,
                        healthPermissionsGranted = false,
                        healthPermissionState = com.fromsukong.everything.health.HealthPermissionState(),
                        requestableHealthPermissions = HealthConnectReader.REQUIRED_PERMISSIONS,
                    )
                }
                return@launch
            }
            val permResult = healthReader.permissionState()
            val permState = permResult.getOrNull() ?: com.fromsukong.everything.health.HealthPermissionState()
            val permError = permResult.exceptionOrNull()?.let {
                "Health Connect permission check failed: ${it.message ?: it::class.java.simpleName}"
            }
            _uiState.update {
                it.copy(
                    healthAvailability = availability,
                    healthPermissionsGranted = permState.allGranted,
                    healthPermissionState = permState,
                    requestableHealthPermissions = healthReader.requestablePermissions(),
                    lastHealthError = permError ?: it.lastHealthError,
                )
            }
        }
    }

    fun refreshCalendars() {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = readCalendarWindow(calendarReader)
            _uiState.update { it.copy(calendarPermissionGranted = snap.permissionGranted, deviceCalendars = snap.calendars, calendarEvents = snap.events, nowInstant = snap.now) }
        }
    }

    fun onCalendarPermissionResult(granted: Boolean) {
        refreshCalendars()
        val s = _uiState.value
        if (granted && !s.hasPromptedKeyCalendars && s.keyCalendarIds.isEmpty()) _uiState.update { it.copy(showKeyCalendarsSheet = true) }
    }

    fun onHealthPermissionsResult() {
        refreshHealthStatus()
        if (_uiState.value.config.isConfigured) syncNow()
    }

    fun navigate(destination: AppDestination) {
        _uiState.update { it.copy(activeDestination = destination, showAppsSheet = false, showSettingsScreen = false, nowInstant = Instant.now()) }
        val s = _uiState.value
        if (destination == AppDestination.TIME && s.calendarPermissionGranted && !s.hasPromptedKeyCalendars && s.keyCalendarIds.isEmpty()) {
            _uiState.update { it.copy(showKeyCalendarsSheet = true) }
        }
        if (destination == AppDestination.MONEY) {
            refreshMoneyStatus()
            refreshMoneySummary()
        }
    }

    fun setTimeMode(mode: TimeMode) { uiPrefs.setTimeMode(mode.id); _uiState.update { it.copy(timeMode = mode) } }
    fun setAppsSheetVisible(visible: Boolean) { _uiState.update { it.copy(showAppsSheet = visible) } }
    fun setSpacesSheetVisible(visible: Boolean) { _uiState.update { it.copy(showSpacesSheet = visible) } }
    fun setKeyCalendarsSheetVisible(visible: Boolean) { _uiState.update { it.copy(showKeyCalendarsSheet = visible) } }
    fun dismissKeyCalendarsSheet() { uiPrefs.markKeyCalendarsPrompted(); _uiState.update { it.copy(showKeyCalendarsSheet = false, hasPromptedKeyCalendars = true) } }
    fun toggleKeyCalendar(id: Long) {
        synchronized(keyCalendarLock) {
            val next = _uiState.updateAndGet { s ->
                val cur = s.keyCalendarIds
                val updated = if (id in cur) cur - id else cur + id
                s.copy(keyCalendarIds = updated, hasPromptedKeyCalendars = true)
            }.keyCalendarIds
            uiPrefs.setKeyCalendarIds(next)
        }
    }
    fun setCalendarSpace(calendarId: Long, projectId: String?) {
        synchronized(keyCalendarLock) {
            val trimmed = projectId?.trim()?.takeIf { it.isNotEmpty() }
            val next = _uiState.updateAndGet { s ->
                val updated = if (trimmed == null) {
                    s.calendarSpaceIds - calendarId
                } else {
                    s.calendarSpaceIds + (calendarId to trimmed)
                }
                s.copy(calendarSpaceIds = updated)
            }.calendarSpaceIds
            uiPrefs.setCalendarSpaceIds(next)
        }
    }
    fun setMoneyBankPickerVisible(visible: Boolean) {
        _uiState.update { it.copy(showMoneyBankPicker = visible) }
        if (visible) refreshMoneyStatus()
    }
    fun toggleMoneyBankApp(packageName: String, enabled: Boolean) {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                moneySelectionMutex.withLock {
                    captureSelection.setEnabled(packageName, enabled)
                    BankApps.loadEntries(appContext, captureSelection)
                }
            }
            _uiState.update { it.copy(moneyApps = apps) }
        }
    }
    private fun refreshMoneyStatus() {
        viewModelScope.launch {
            val granted = withContext(Dispatchers.IO) {
                NotificationManagerCompat.getEnabledListenerPackages(appContext).contains(appContext.packageName)
            }
            val apps = withContext(Dispatchers.IO) {
                moneySelectionMutex.withLock { BankApps.loadEntries(appContext, captureSelection) }
            }
            _uiState.update { it.copy(moneyAccessGranted = granted, moneyApps = apps) }
        }
    }
    private fun refreshMoneySummary() {
        val config = _uiState.value.config
        if (!config.isConfigured) return
        viewModelScope.launch {
            api.fetchMoneySummary(config).onSuccess { summary ->
                _uiState.update { it.copy(moneySummary = summary) }
            }
        }
    }
    fun selectSpace(space: SpaceSelection) { uiPrefs.setSelectedSpace(space); _uiState.update { it.copy(selectedSpace = space, showSpacesSheet = false) } }
    fun openCapture(initialText: String = "", kind: CaptureKind = CaptureKind.TASK) {
        _uiState.update { it.copy(showQuickCaptureSheet = true, quickCaptureInitialText = initialText, quickCaptureKind = kind, quickCaptureSpaceId = it.effectiveSpace.projectIdOrNull, showAppsSheet = false) }
    }
    fun closeCapture() { _uiState.update { it.copy(showQuickCaptureSheet = false, quickCaptureInitialText = "") } }
    fun setCaptureKind(kind: CaptureKind) { _uiState.update { it.copy(quickCaptureKind = kind) } }
    fun setCaptureSpace(spaceId: String?) { _uiState.update { it.copy(quickCaptureSpaceId = spaceId) } }
    fun selectTask(task: TaskDto?) { _uiState.update { it.copy(selectedTask = task) } }
    fun openSettings() { _uiState.update { it.copy(showAppsSheet = false, showSettingsScreen = true, connectionTestStatus = null) } }
    fun closeSettings() { _uiState.update { it.copy(showSettingsScreen = false, connectionTestStatus = null) } }
    fun clearTransientMessage() { _uiState.update { it.copy(transientMessage = null) } }

    fun pinToSlot(slotIndex: Int, destination: AppDestination) {
        if (destination == AppDestination.TODAY) return
        val s = _uiState.value
        val (n1, n2) = if (slotIndex == 0) {
            if (destination == s.pinnedSlot2) destination to s.pinnedSlot1 else destination to s.pinnedSlot2
        } else {
            if (destination == s.pinnedSlot1) s.pinnedSlot2 to destination else s.pinnedSlot1 to destination
        }
        uiPrefs.setPinnedSlots(n1.id, n2.id)
        _uiState.update { it.copy(pinnedSlot1 = n1, pinnedSlot2 = n2) }
    }

    fun testConnection(rawBaseUrl: String) {
        val cleaned = normalizeBaseUrl(rawBaseUrl)
        if (!isAllowedServerUrl(cleaned)) {
            _uiState.update { it.copy(connectionTestStatus = SERVER_URL_POLICY_MESSAGE) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestStatus = null) }
            val status = api.checkHealth(cleaned).fold(
                onSuccess = { if (it.ok) "Connected (/health ok)" else "Server responded ok=false" },
                onFailure = { "Failed: ${it.message ?: "unreachable"}" },
            )
            _uiState.update { it.copy(isTestingConnection = false, connectionTestStatus = status) }
        }
    }

    fun saveSettings(rawBaseUrl: String, rawToken: String, rawDeviceId: String): String? {
        val cleanedUrl = normalizeBaseUrl(rawBaseUrl)
        val cleanedToken = rawToken.trim()
        if (!isAllowedServerUrl(cleanedUrl)) return SERVER_URL_POLICY_MESSAGE
        if (cleanedToken.isEmpty()) return "Scoped bearer token is required."
        configStore.save(cleanedUrl, cleanedToken, rawDeviceId)
        _uiState.update {
            it.copy(
                config = configStore.load(),
                showSettingsScreen = false,
                authError = false,
                lastSyncError = null,
                connectionTestStatus = null,
            )
        }
        SyncWorker.schedulePeriodic(appContext)
        viewModelScope.launch {
            dao.wakeMoneyRows()
            syncNow()
        }
        return null
    }

    fun clearCredentials() {
        configStore.clearCredentials()
        _uiState.update { it.copy(config = configStore.load(), showSettingsScreen = false, authError = false, lastSyncError = null) }
    }

    fun syncNow() {
        val config = _uiState.value.config
        if (!config.isConfigured || _uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            val outcome = SyncWorker.syncNow(appContext, api)
            if (!outcome.authFailed && !outcome.shouldRetry) {
                withContext(Dispatchers.IO) { refreshSecondarySnapshots(api, dao, config) }
            }
            _uiState.update { s ->
                s.copy(
                    isSyncing = false,
                    authError = outcome.authFailed,
                    lastSyncError = outcome.errorMessage,
                    lastHealthError = outcome.healthError,
                    nowInstant = Instant.now(),
                    optimisticallyCompletedIds = if (outcome.refreshedToday && s.pendingUndo == null) {
                        emptySet()
                    } else {
                        s.optimisticallyCompletedIds
                    },
                )
            }
            if (!outcome.authFailed && !outcome.shouldRetry) {
                refreshMoneySummary()
            }
        }
    }

    fun retryDeadSyncItems() {
        viewModelScope.launch {
            dao.retryDead()
            _uiState.update { it.copy(lastSyncError = null, authError = false) }
            syncNow()
        }
    }

    fun discardDeadSyncItems() {
        viewModelScope.launch {
            dao.discardDead()
        }
    }

    fun captureTask(rawText: String, spaceId: String?): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return false
        val parsed = parseQuickCaptureDate(trimmed, _uiState.value.todayBkk)
        viewModelScope.launch {
            enqueueCreateTask(dao, appContext, _uiState.value.config.isConfigured, parsed.cleanTitle.take(300), spaceId, parsed.dueDate?.toString())
            _uiState.update { it.copy(showQuickCaptureSheet = false, quickCaptureInitialText = "", transientMessage = "Task saved") }
            syncNow()
        }
        return true
    }

    fun requestCompleteTask(task: TaskDto) {
        val prev = _uiState.value.pendingUndo
        val key = "task:complete:${task.id}"
        val token = undoSeq.incrementAndGet()
        _uiState.update {
            it.copy(
                optimisticallyCompletedIds = it.optimisticallyCompletedIds + task.id,
                pendingUndo = PendingTaskUndo(task = task, token = token, idempotencyKey = key),
            )
        }
        viewModelScope.launch {
            if (prev != null) {
                dao.markReadyNow(prev.idempotencyKey)
            }
            val nowMs = System.currentTimeMillis()
            enqueueCompleteTask(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                task = task,
                notBeforeMs = nowMs + COMPLETE_UNDO_DELAY_MS,
                nowMs = nowMs,
            )
            if (prev != null) {
                syncNow()
            }
        }
    }

    fun undoCompleteTask(token: Long) {
        val pending = _uiState.value.pendingUndo ?: return
        if (pending.token != token) return
        _uiState.update { it.copy(optimisticallyCompletedIds = it.optimisticallyCompletedIds - pending.task.id, pendingUndo = null) }
        viewModelScope.launch {
            dao.deleteByIdempotencyKey(pending.idempotencyKey)
        }
    }

    fun commitUndoComplete(token: Long) {
        val pending = _uiState.value.pendingUndo ?: return
        if (pending.token != token) return
        _uiState.update { it.copy(pendingUndo = null) }
        viewModelScope.launch {
            dao.markReadyNow(pending.idempotencyKey)
            syncNow()
        }
    }

    fun flushPendingCompletions() {
        val pending = _uiState.value.pendingUndo ?: return
        _uiState.update { it.copy(pendingUndo = null) }
        viewModelScope.launch {
            dao.markReadyNow(pending.idempotencyKey)
            if (_uiState.value.config.isConfigured) {
                SyncWorker.enqueueOneTime(appContext)
            }
        }
    }

    fun logManualWeight(rawWeight: String): Boolean {
        val value = rawWeight.trim().replace(',', '.').toDoubleOrNull()
        if (value == null || !value.isFinite() || value !in 20.0..400.0) {
            _uiState.update { it.copy(transientMessage = "Enter weight between 20 and 400 kg") }
            return false
        }
        viewModelScope.launch {
            enqueueManualWeight(dao, appContext, _uiState.value.config, value)
            _uiState.update { it.copy(showQuickCaptureSheet = false, quickCaptureInitialText = "", transientMessage = "Weight saved") }
            syncNow()
        }
        return true
    }

    override fun onCleared() {
        flushPendingCompletions()
        super.onCleared()
    }
}
