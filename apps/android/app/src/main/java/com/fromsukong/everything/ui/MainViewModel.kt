package com.fromsukong.everything.ui

import android.app.Application
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fromsukong.everything.calendar.CalendarSyncObserver
import com.fromsukong.everything.calendar.CalendarChangeWorker
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.calendar.DeviceCalendarWriter
import com.fromsukong.everything.calendar.eventCopyKey
import com.fromsukong.everything.calendar.hideRemovedCopies
import com.fromsukong.everything.calendar.sendCalendarsNow
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.data.BlocksListResponse
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ItemSuggestionsResponse
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.ParaListResponse
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.SERVER_URL_POLICY_MESSAGE
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SummaryCardKey
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.data.normalizeBaseUrl
import com.fromsukong.everything.domain.BlockDateRange
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.applyPendingOutboxToTasks
import com.fromsukong.everything.domain.buildBlockDragDraft
import com.fromsukong.everything.domain.mergeBlocksWithOutbox
import com.fromsukong.everything.domain.parseChecklistDraft
import com.fromsukong.everything.domain.parseQuickCaptureDate
import com.fromsukong.everything.domain.resolveStoredSpace
import com.fromsukong.everything.domain.splitPastedChecklistLines
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.BankApps
import com.fromsukong.everything.money.CaptureSelection
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.ContactPhotoProcessor
import com.fromsukong.everything.money.readContactPhotoBytes
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.currentMonthKey
import com.fromsukong.everything.money.moneyErrorMessage
import com.fromsukong.everything.money.shiftMonthKey
import com.fromsukong.everything.money.spaceToMoneyParam
import com.fromsukong.everything.profile.ProfilePhotoStore
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.reminders.ReminderStore
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.AndroidHealthActivityGateway
import com.fromsukong.everything.tracking.PhoneSourceAccess
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingService
import com.fromsukong.everything.tracking.TrackingStatusHelper
import com.fromsukong.everything.tracking.UsageCollector
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private val trackedEventDao = EverythingDatabase.getInstance(appContext).trackedEventDao()
    private val trackingPrefs = TrackingPrefs(appContext)
    private val healthActivity = AndroidHealthActivityGateway(appContext)
    private val api = EverythingApi()
    private val healthReader = HealthConnectReader(appContext)
    private val calendarReader = DeviceCalendarReader(appContext)
    private val calendarWriter = DeviceCalendarWriter(appContext)
    private val calendarSyncStore = CalendarSyncStore(appContext)
    private val calendarSyncObserver = CalendarSyncObserver(appContext, viewModelScope) {
        TimeBlockWidgetUpdater.refresh(appContext)
        syncCalendarsIfNeeded()
    }
    private val blockWindowLoader = BlockWindowLoader()
    private val eventSheetController by lazy {
        EventSheetController(_uiState, viewModelScope, calendarReader, calendarWriter, ::refreshCalendars) { removed ->
            eventCopyKey(removed, _uiState.value.deviceCalendars)?.let { uiPrefs.addRemovedEventCopy(it, removed.endEpochMs) }
        }
    }
    internal val holdings by lazy { HoldingsController(_uiState, viewModelScope, api, dao) }
    internal val photoCache by lazy { ContactPhotoCache(File(appContext.filesDir, "contact_photos")) }
    internal val owes by lazy {
        MoneyOwesController(
            _uiState,
            viewModelScope,
            api,
            dao,
            ::refreshMoneyMonth,
            photoCache,
            ::applyTaskOverlayAndReschedule,
        )
    }
    internal val eventPeople by lazy { EventPeopleController(_uiState, viewModelScope, api) }
    internal val habits by lazy { HabitsController(appContext, _uiState, viewModelScope, dao) }
    internal val goals by lazy { GoalsController(_uiState, viewModelScope, dao) }
    internal val profile by lazy {
        ProfileController(_uiState, viewModelScope, dao, photoStore = ProfilePhotoStore(appContext))
    }
    internal val places by lazy { PlacesController(_uiState, viewModelScope, dao) }
    internal val career by lazy { CareerController(_uiState, viewModelScope, dao) }
    internal val projects by lazy { ProjectsController(_uiState, viewModelScope, dao, api) }
    private val captureSelection = CaptureSelection(appContext)
    private val reminderStore = ReminderStore(appContext)
    private val moneySelectionMutex = Mutex()
    private val moneyMonthSeq = AtomicLong(0L)
    private val moneySpaceMonthsSeq = AtomicLong(0L)
    private val calendarSpaceLock = Any()
    private val undoSeq = AtomicLong(1L)
    private val notifPermSeq = AtomicLong(1L)
    private var syncedTasks: List<TaskDto> = emptyList()
    private var syncedBlocks: List<PlanBlockDto> = emptyList()
    private var pendingOutboxRows: List<OutboxEntity> = emptyList()
    private var pendingOpenTaskId: String? = null
    private var grocerySaveJob: Job? = null

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeLocalState()
        refreshHealthStatus()
        refreshCalendars()
        refreshMoneyStatus()
        refreshNotificationStatus()
        refreshTrackingStatus()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { ReminderScheduler.rescheduleFromDatabase(appContext) }
            runCatching { TrackingService.startIfEnabled(appContext) }
            runCatching { UsageCollector.collectIfGranted(appContext, trackedEventDao, trackingPrefs) }
            refreshTrackingStatus()
        }
        if (_uiState.value.config.isConfigured) {
            SyncWorker.schedulePeriodic(appContext)
            syncNow()
            viewModelScope.launch(Dispatchers.IO) { syncCalendarsIfNeeded() }
        }
        calendarSyncObserver.register()
        holdings.loadCached()
        owes.loadCached()
        habits.loadCached()
        goals.loadCached()
        profile.loadCached()
        places.loadCached()
        career.loadCached()
        viewModelScope.launch {
            val cached = loadCachedMoneyMonth(dao, _uiState.value.effectiveSpace)
            if (cached != null && _uiState.value.moneyMonth == null) {
                _uiState.update { it.copy(moneyMonth = cached, moneyMonthKey = it.moneyMonthKey ?: cached.month) }
            }
            val cachedSpaces = buildMap {
                loadCachedMoneyMonth(dao, SpaceSelection.Personal)?.let { put("personal", it) }
                _uiState.value.activeProjects.forEach { project ->
                    loadCachedMoneyMonth(dao, SpaceSelection.Project(project.id))?.let { put(project.id, it) }
                }
            }
            if (cachedSpaces.isNotEmpty()) {
                _uiState.update { it.copy(moneySpaceMonths = cachedSpaces + it.moneySpaceMonths) }
            }
            val cachedActivity = loadCachedAccountActivity(dao)
            if (cachedActivity != null) {
                _uiState.update { s ->
                    s.copy(accountStats = s.accountStats.copy(activitySnapshot = cachedActivity))
                }
            }
            refreshActivityForDisplay()
        }
    }

    private fun initialState(): MainUiState {
        val prefs = uiPrefs.load()
        val calSync = calendarSyncStore.load()
        return MainUiState(
            config = configStore.load(),
            healthAvailability = healthReader.availability(),
            calendarPermissionGranted = calendarReader.hasPermission(),
            writeCalendarPermissionGranted = calendarWriter.hasWritePermission(),
            notificationPermissionGranted = ReminderScheduler.hasNotificationPermission(appContext),
            calendarSpaceIds = prefs.calendarSpaceIds,
            lastEventCalendarBySpace = prefs.lastEventCalendarBySpace,
            calendarLastSentAtMs = calSync.lastSentAtMs,
            calendarSyncError = calSync.lastError,
            selectedSpace = prefs.selectedSpace,
            expandedSummaryCards = prefs.expandedSummaryCards,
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
            trackedEventDao.observeCount().collect { count ->
                // The upload worker changes the count, and with it the last-sent status.
                _uiState.update {
                    it.copy(
                        trackingStatus = it.trackingStatus.copy(
                            waitingCount = count,
                            lastSentAtMs = trackingPrefs.getLastSentAtMs(),
                            serverNotReady = trackingPrefs.isServerNotReady(),
                        ),
                    )
                }
            }
        }
        viewModelScope.launch {
            dao.observePendingRows().collect { rows ->
                pendingOutboxRows = rows
                applyTaskOverlayAndReschedule()
            }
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
                if (syncedTasks.isEmpty() && decoded != null && decoded.topTasks.isNotEmpty()) {
                    syncedTasks = decoded.topTasks
                    applyTaskOverlayAndReschedule()
                }
                migratedSpace?.let(uiPrefs::setSelectedSpace)
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_TASKS_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<TasksListResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) {
                    syncedTasks = decoded.tasks
                    _uiState.update { s -> s.copy(accountStats = s.accountStats.copy(tasksLoaded = true)) }
                    applyTaskOverlayAndReschedule()
                }
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_DONE_TASKS_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<TasksListResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) {
                    _uiState.update { s ->
                        s.copy(
                            accountStats = s.accountStats.copy(
                                doneTasks = decoded.tasks,
                                doneTasksLoaded = true,
                                doneTasksError = null,
                            ),
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_SUGGESTIONS_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<ItemSuggestionsResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) {
                    _uiState.update { it.copy(itemSuggestions = decoded.suggestions) }
                }
            }
        }
        viewModelScope.launch {
            dao.observeSnapshot(SNAPSHOT_BLOCKS_KEY).collect { snapshot ->
                val decoded = snapshot?.let { runCatching { EverythingJson.decodeFromString<BlocksListResponse>(it.payloadJson) }.getOrNull() }
                if (decoded != null) {
                    syncedBlocks = decoded.blocks
                    applyTaskOverlayAndReschedule()
                }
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

    private fun applyTaskOverlayAndReschedule() {
        val overlaid = applyPendingOutboxToTasks(syncedTasks, pendingOutboxRows)
        val (fromDate, toDate) = blockWindowRange(_uiState.value.todayBkk)
        val contactNamesById = _uiState.value.moneyOwes.contacts.associate { it.id to it.name }
        val overlaidBlocks = mergeBlocksWithOutbox(
            syncedBlocks,
            BlockDateRange(fromDate, toDate),
            blockWindowLoader.snapshot(),
            pendingOutboxRows,
            contactNamesById,
        )
        val openTargetId = pendingOpenTaskId
        _uiState.update { s ->
            val currentSelectedId = s.selectedTask?.id
            val nextSelected = when {
                openTargetId != null -> overlaid.firstOrNull { it.id == openTargetId } ?: s.selectedTask
                currentSelectedId != null -> overlaid.firstOrNull { it.id == currentSelectedId } ?: s.selectedTask
                else -> null
            }
            if (openTargetId != null && overlaid.any { it.id == openTargetId }) {
                pendingOpenTaskId = null
            }
            s.copy(allTasks = overlaid, blocks = overlaidBlocks, selectedTask = nextSelected)
        }
        viewModelScope.launch(Dispatchers.IO) {
            // Read both lists from the database: on start one of the in-memory copies may still be
            // empty, and planning from it would drop a reminder that is due but not yet delivered.
            runCatching { ReminderScheduler.rescheduleFromDatabase(appContext) }
        }
    }

    fun refreshOnResume() {
        _uiState.update { it.copy(nowInstant = Instant.now()) }
        refreshHealthStatus()
        refreshCalendars()
        refreshMoneyStatus()
        refreshNotificationStatus()
        // Location may have just been allowed from system settings.
        TrackingService.startIfEnabled(appContext)
        refreshTrackingStatus()
        when (val top = _uiState.value.navStack.top) {
            NavRoute.Home -> refreshMoneySummary()
            NavRoute.Money -> {
                refreshMoneySummary()
                holdings.refresh()
                owes.refreshContacts()
            }
            NavRoute.Contacts -> owes.refreshContacts()
            NavRoute.Places -> {
                places.refresh()
                owes.refreshContacts()
            }
            is NavRoute.ContactDetail -> {
                owes.refreshContacts()
                owes.loadContactDetail(top.contactId)
            }
            NavRoute.Time -> eventPeople.refresh()
            NavRoute.Tasks -> refreshDoneTasks()
            NavRoute.Habits -> habits.refresh()
            NavRoute.Goals -> {
                goals.refresh()
                profile.refresh()
                if (_uiState.value.career == null) career.refresh()
            }
            NavRoute.Projects -> {
                projects.refreshPara()
                profile.refresh()
            }
            NavRoute.Body -> refreshActivityForDisplay()
            NavRoute.Account -> refreshAccountInfo()
            is NavRoute.Settings -> if (top.page == SettingsPage.HEALTH_CONNECT) refreshActivityForDisplay()
            else -> Unit
        }
    }

    fun refreshNotificationStatus() {
        val granted = ReminderScheduler.hasNotificationPermission(appContext)
        _uiState.update {
            it.copy(
                notificationPermissionGranted = granted,
                trackingStatus = it.trackingStatus.copy(postNotificationsGranted = granted),
            )
        }
    }

    fun refreshTrackingStatus() {
        val previous = _uiState.value.trackingStatus
        val status = TrackingStatusHelper.read(appContext, trackingPrefs, previous.waitingCount, previous.healthAccess)
        _uiState.update { it.copy(trackingStatus = status) }
        viewModelScope.launch {
            val access = PhoneSourceAccess.health(healthActivity)
            _uiState.update { it.copy(trackingStatus = it.trackingStatus.copy(healthAccess = access)) }
        }
    }

    /** A newly allowed source is collected right away rather than at the next periodic sync. */
    fun onPhoneSourcePermissionResult() {
        refreshTrackingStatus()
        refreshActivityForDisplay()
        collectPhoneSources()
    }

    private fun collectPhoneSources() {
        if (trackingPrefs.isEnabled()) runCatching { ActivityUploader.enqueueNow(appContext) }
    }

    fun setTrackingEnabled(enabled: Boolean) {
        trackingPrefs.setEnabled(enabled)
        if (enabled) {
            TrackingService.startIfEnabled(appContext)
            collectPhoneSources()
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { UsageCollector.collectIfGranted(appContext, trackedEventDao, trackingPrefs) }
                refreshTrackingStatus()
            }
        } else {
            TrackingService.stop(appContext)
        }
        refreshTrackingStatus()
    }

    fun onLocationPermissionResult() {
        TrackingService.startIfEnabled(appContext)
        refreshTrackingStatus()
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                notificationPermissionGranted = granted && ReminderScheduler.hasNotificationPermission(appContext),
                requestNotificationPermissionNonce = 0L,
            )
        }
    }

    fun clearNotificationPermissionRequest() {
        _uiState.update { it.copy(requestNotificationPermissionNonce = 0L) }
    }

    fun openTaskById(taskId: String) {
        val trimmed = taskId.trim()
        if (trimmed.isEmpty()) return
        val match = _uiState.value.allTasks.firstOrNull { it.id == trimmed }
        if (match != null) {
            pendingOpenTaskId = null
            _uiState.update { it.copy(navStack = it.navStack.resetToRootAndPush(NavRoute.Home, NavRoute.Tasks), selectedTask = match) }
        } else {
            pendingOpenTaskId = trimmed
            _uiState.update { it.copy(navStack = it.navStack.resetToRootAndPush(NavRoute.Home, NavRoute.Tasks)) }
        }
    }

    private fun maybeRequestNotificationPermission(wouldNotify: Boolean) {
        if (!wouldNotify) return
        if (ReminderScheduler.hasNotificationPermission(appContext)) return
        if (reminderStore.hasRequestedNotificationPermission()) return
        reminderStore.markRequestedNotificationPermission()
        _uiState.update { it.copy(requestNotificationPermissionNonce = notifPermSeq.incrementAndGet()) }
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
            // Covers app start and a permission just granted, here or in system settings.
            runCatching { CalendarChangeWorker.arm(appContext) }
            val snap = readCalendarWindow(calendarReader)
            val canWrite = calendarWriter.hasWritePermission()
            val events = hideRemovedCopies(snap.events, snap.calendars, uiPrefs.removedEventCopies(snap.now.toEpochMilli()))
            _uiState.update { it.copy(calendarPermissionGranted = snap.permissionGranted, writeCalendarPermissionGranted = canWrite, deviceCalendars = snap.calendars, calendarEvents = events, nowInstant = snap.now) }
            TimeBlockWidgetUpdater.refresh(appContext)
        }
    }

    fun onWriteCalendarPermissionResult(granted: Boolean) {
        if (eventSheetController.handleWritePermissionResult(granted)) {
            if (granted) refreshCalendars()
            return
        }
        val hasWrite = granted && calendarWriter.hasWritePermission()
        _uiState.update { s ->
            val nextSheet = s.blockSheet?.let {
                if (hasWrite) it.copy(mode = BlockSheetMode.EVENT, writePermissionDeniedMessage = null)
                else it.copy(mode = BlockSheetMode.BLOCK, writePermissionDeniedMessage = "Calendar write permission is needed to create events.")
            }
            s.copy(writeCalendarPermissionGranted = hasWrite, blockSheet = nextSheet)
        }
        if (hasWrite) refreshCalendars()
    }

    fun onCalendarPermissionResult(granted: Boolean) {
        refreshCalendars()
    }

    fun onHealthPermissionsResult() {
        refreshHealthStatus()
        refreshActivityForDisplay()
        if (_uiState.value.config.isConfigured) syncNow()
    }

    fun navigate(route: NavRoute) {
        _uiState.update { it.copy(navStack = it.navStack.push(route), nowInstant = Instant.now()) }
        refreshForRoute(route)
    }

    fun switchTab(root: NavRoute) {
        _uiState.update { it.copy(navStack = it.navStack.switchTab(root), nowInstant = Instant.now()) }
        refreshForRoute(root)
    }

    fun resetTo(root: NavRoute, target: NavRoute) {
        _uiState.update { it.copy(navStack = it.navStack.resetToRootAndPush(root, target), nowInstant = Instant.now()) }
        refreshForRoute(target)
    }

    fun pop() {
        _uiState.update { it.copy(navStack = it.navStack.pop(), connectionTestStatus = null, nowInstant = Instant.now()) }
        refreshForRoute(_uiState.value.navStack.top)
    }

    fun openContactDetail(contact: ContactDto) {
        _uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(photoError = null)) }
        navigate(NavRoute.ContactDetail(contact.id))
    }

    fun openContactOwe(contact: ContactDto, kind: String) {
        owes.openContact(contact, initialOweMode = kind)
    }

    fun loadContactDetail(contactId: String, force: Boolean = false) {
        owes.loadContactDetail(contactId, force)
    }

    fun logMeetingToday(contactId: String, note: String?) {
        owes.logMeetingToday(contactId, note)
    }

    fun fetchContactPhoto(contactId: String) {
        owes.fetchContactPhoto(contactId)
    }

    fun removeContactPhoto(contactId: String) {
        owes.removeContactPhoto(contactId)
    }

    fun onContactPhotoPicked(contact: ContactDto, uri: Uri) {
        owes.setPhotoError(null)
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                readContactPhotoBytes(appContext.contentResolver, uri)
            }
            if (raw == null) {
                owes.setPhotoError("Couldn't read that photo.")
                return@launch
            }
            val processed = withContext(Dispatchers.Default) {
                ContactPhotoProcessor.process(raw)
            }
            if (processed == null) {
                owes.setPhotoError("Couldn't process that photo.")
                return@launch
            }
            owes.uploadContactPhoto(contact.id, processed)
        }
    }

    private fun refreshForRoute(route: NavRoute) {
        when (route) {
            NavRoute.Money -> {
                refreshMoneyStatus()
                refreshMoneySummary()
                holdings.refresh()
                owes.refreshContacts()
            }
            NavRoute.Contacts -> owes.refreshContacts()
            NavRoute.Places -> {
                places.refresh()
                owes.refreshContacts()
            }
            is NavRoute.ContactDetail -> {
                owes.refreshContacts()
                owes.loadContactDetail(route.contactId)
            }
            NavRoute.Time -> eventPeople.refresh()
            NavRoute.Tasks -> refreshDoneTasks()
            NavRoute.Habits -> habits.refresh()
            NavRoute.Goals -> {
                goals.refresh()
                profile.refresh()
                if (_uiState.value.habits.isEmpty()) habits.refresh()
                if (_uiState.value.career == null) career.refresh()
            }
            NavRoute.Projects -> {
                projects.refreshPara()
                profile.refresh()
            }
            NavRoute.Body -> refreshActivityForDisplay()
            NavRoute.Account -> refreshAccountInfo()
            is NavRoute.Settings -> {
                _uiState.update {
                    it.copy(
                        connectionTestStatus = null,
                        calendarSend = it.calendarSend as? CalendarSendState.Sending,
                    )
                }
                if (route.page == SettingsPage.HEALTH_CONNECT) {
                    refreshActivityForDisplay()
                }
            }
            else -> Unit
        }
    }

    fun refreshAccountInfo() {
        if (!_uiState.value.config.isConfigured) return
        profile.refresh()
        places.refresh()
        career.refresh()
        goals.refresh()
    }

    fun refreshAccountStats() {
        refreshActivityForDisplay()
        if (!_uiState.value.config.isConfigured) return
        refreshDoneTasks()
        habits.refresh()
        goals.refresh()
        profile.refresh()
        career.refresh()
        owes.refreshContacts()
        refreshAccountMoneyMonth()
    }

    private fun refreshDoneTasks() {
        val config = _uiState.value.config
        if (!config.isConfigured) return
        viewModelScope.launch {
            api.listTasks(config, limit = 200, status = "done")
                .onSuccess { res ->
                    dao.upsertSnapshot(
                        com.fromsukong.everything.data.SnapshotEntity(
                            key = SNAPSHOT_DONE_TASKS_KEY,
                            payloadJson = EverythingJson.encodeToString(res),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    _uiState.update { s ->
                        s.copy(
                            accountStats = s.accountStats.copy(
                                doneTasks = res.tasks,
                                doneTasksLoaded = true,
                                doneTasksError = null,
                            ),
                        )
                    }
                }
                .onFailure {
                    _uiState.update { s ->
                        s.copy(accountStats = s.accountStats.copy(doneTasksError = "Can't reach server"))
                    }
                }
        }
    }

    private fun refreshAccountMoneyMonth() {
        val s = _uiState.value
        if (!s.config.isConfigured) return
        val monthKey = currentMonthKey(s.todayBkk)
        viewModelScope.launch {
            fetchAndCacheMoneyMonth(api, dao, s.config, s.effectiveSpace, monthKey)
                .onSuccess { dto ->
                    _uiState.update { cur ->
                        cur.copy(
                            accountStats = cur.accountStats.copy(
                                accountMoneyMonth = dto,
                                accountMoneyError = null,
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { cur ->
                        cur.copy(
                            accountStats = cur.accountStats.copy(
                                accountMoneyError = moneyErrorMessage(err),
                            ),
                        )
                    }
                }
        }
    }

    fun refreshActivityForDisplay() {
        viewModelScope.launch {
            val now = Instant.now()
            val today = now.atZone(com.fromsukong.everything.data.BangkokZone).toLocalDate()
            val result = withContext(Dispatchers.IO) {
                readAccountActivity(healthActivity, today, now.toEpochMilli())
            }
            if (result.snapshot != null) {
                withContext(Dispatchers.IO) { cacheAccountActivity(dao, result.snapshot) }
            }
            _uiState.update { s ->
                s.copy(
                    accountStats = s.accountStats.copy(
                        activityAvailability = result.availability,
                        activityStepsAllowed = result.stepsAllowed,
                        activityWorkoutsAllowed = result.workoutsAllowed,
                        activitySnapshot = result.snapshot ?: s.accountStats.activitySnapshot,
                        activityLoaded = true,
                        activityError = result.error,
                    ),
                )
            }
        }
    }

    fun setSummaryExpanded(key: SummaryCardKey, expanded: Boolean) {
        uiPrefs.setSummaryExpanded(key, expanded)
        _uiState.update { state ->
            state.copy(
                expandedSummaryCards = if (expanded) {
                    state.expandedSummaryCards + key
                } else {
                    state.expandedSummaryCards - key
                },
            )
        }
    }
    fun setTimeDate(date: java.time.LocalDate) {
        _uiState.update { it.copy(timeSelectedDate = date) }
        viewModelScope.launch(Dispatchers.IO) {
            if (blockWindowLoader.fetchIfNeeded(date, _uiState.value.todayBkk, _uiState.value.config, api)) {
                applyTaskOverlayAndReschedule()
            }
        }
    }
    fun openNewBlockSheet(date: java.time.LocalDate, startTime: java.time.LocalTime) {
        _uiState.update { it.copy(blockSheet = BlockSheetState(null, draftForNewBlock(date, startTime, 60, it.effectiveSpace.projectIdOrNull))) }
    }
    fun openBlockForTask(task: TaskDto) {
        _uiState.update { it.copy(blockSheet = BlockSheetState(null, draftForTask(task, it.todayBkk, it.nowInstant))) }
    }
    fun openExistingBlockSheet(block: PlanBlockDto) {
        _uiState.update { it.copy(blockSheet = BlockSheetState(block, draftForExistingBlock(block))) }
    }
    fun setBlockSheetMode(mode: BlockSheetMode) {
        _uiState.update { s -> s.copy(blockSheet = s.blockSheet?.copy(mode = mode, writePermissionDeniedMessage = null)) }
    }
    fun moveOrResizeBlock(block: PlanBlockDto, date: java.time.LocalDate, range: DragTimeRange) {
        saveBlock(block, BlockEditScope.THIS_DAY, buildBlockDragDraft(block, date, range))
    }
    fun createCalendarEvent(draft: NewCalendarEventDraft) {
        val space = _uiState.value.effectiveSpace
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { calendarWriter.insertEvent(draft) }
            result.onSuccess {
                uiPrefs.setLastEventCalendar(space, draft.calendarId)
                _uiState.update { s ->
                    s.copy(
                        blockSheet = null,
                        lastEventCalendarBySpace = s.lastEventCalendarBySpace + (space.storageKey to draft.calendarId),
                        transientMessage = "Event saved",
                    )
                }
                refreshCalendars()
            }.onFailure {
                _uiState.update { it.copy(transientMessage = "Could not create event") }
            }
        }
    }
    fun openEventSheet(event: DeviceCalendarEvent) {
        eventSheetController.open(event)
        eventPeople.refresh()
        owes.refreshContacts()
    }
    fun dismissEventSheet() = eventSheetController.dismiss()
    fun requestRemoveEvent(launchWritePermission: () -> Unit) = eventSheetController.requestRemove(launchWritePermission)
    fun setEventRemoveScope(scope: EventRemoveScope) = eventSheetController.setRemoveScope(scope)
    fun cancelEventRemoval() = eventSheetController.cancelRemoval()
    fun confirmRemoveEvent() = eventSheetController.confirmRemove()
    fun closeBlockSheet() { _uiState.update { it.copy(blockSheet = null) } }
    fun saveBlock(existing: PlanBlockDto?, scope: BlockEditScope, draft: BlockDraft) {
        _uiState.update { it.copy(blockSheet = null) }
        viewModelScope.launch {
            saveBlockViaOutbox(dao, appContext, _uiState.value.config.isConfigured, existing, scope, draft)
            syncNow()
        }
    }
    fun removeBlock(existing: PlanBlockDto, scope: BlockEditScope) {
        _uiState.update { it.copy(blockSheet = null) }
        viewModelScope.launch {
            removeBlockViaOutbox(dao, appContext, _uiState.value.config.isConfigured, existing, scope)
            syncNow()
        }
    }
    fun setSpacesSheetVisible(visible: Boolean) { _uiState.update { it.copy(showSpacesSheet = visible) } }
    fun setCalendarSpace(calendarId: Long, projectId: String?) {
        synchronized(calendarSpaceLock) {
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
        calendarSyncObserver.scheduleDebounced()
    }
    private suspend fun syncCalendarsIfNeeded() {
        val config = _uiState.value.config
        if (!config.isConfigured) return
        runCatching { CalendarSyncRunner.syncFromContext(appContext, config, api, calendarReader, uiPrefs, calendarSyncStore) }
        val calSync = calendarSyncStore.load()
        _uiState.update { it.copy(calendarLastSentAtMs = calSync.lastSentAtMs, calendarSyncError = calSync.lastError) }
    }
    fun syncCalendarsNow() {
        if (_uiState.value.calendarSend == CalendarSendState.Sending) return
        _uiState.update { it.copy(calendarSend = CalendarSendState.Sending) }
        refreshCalendars()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { sendCalendarsNow(appContext, _uiState.value.config, api) }
            val calSync = calendarSyncStore.load()
            _uiState.update { it.copy(calendarSend = result, calendarLastSentAtMs = calSync.lastSentAtMs, calendarSyncError = calSync.lastError) }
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
        refreshMoneyMonth()
    }
    fun selectMoneySegment(segment: MoneySegment) {
        _uiState.update { it.copy(moneySegment = segment) }
    }
    fun refreshMoneyMonth(targetMonth: String? = null) {
        val s = _uiState.value
        val space = s.effectiveSpace
        val spaceKey = spaceToMoneyParam(space)
        val monthKey = targetMonth ?: s.moneyMonthKey ?: currentMonthKey(s.todayBkk)
        val seq = moneyMonthSeq.incrementAndGet()
        _uiState.update { it.copy(moneyMonthKey = monthKey, moneyLoading = s.config.isConfigured) }
        if (!s.config.isConfigured) return
        viewModelScope.launch {
            fetchAndCacheMoneyMonth(api, dao, s.config, space, monthKey)
                .onSuccess { dto ->
                    if (moneyMonthSeq.get() == seq) {
                        _uiState.update { cur ->
                            val updatedTx = cur.selectedMoneyTx?.let { open ->
                                dto.transactions.firstOrNull { it.id == open.id } ?: open
                            }
                            val updatedSpaces = if (spaceKey != "all") {
                                cur.moneySpaceMonths + (spaceKey to dto)
                            } else {
                                cur.moneySpaceMonths
                            }
                            cur.copy(
                                moneyMonth = dto,
                                moneyMonthKey = monthKey,
                                moneySpaceMonths = updatedSpaces,
                                selectedMoneyTx = updatedTx,
                                moneyLoading = false,
                                moneyError = null,
                            )
                        }
                        refreshMoneySpaceMonths(monthKey, skipSpaceKey = spaceKey.takeIf { it != "all" })
                    }
                }
                .onFailure { err -> if (moneyMonthSeq.get() == seq) _uiState.update { it.copy(moneyLoading = false, moneyError = moneyErrorMessage(err)) } }
        }
    }
    private fun refreshMoneySpaceMonths(monthKey: String, skipSpaceKey: String? = null) {
        val s = _uiState.value
        if (!s.config.isConfigured) return
        val targets = buildList {
            if (skipSpaceKey != "personal") add(SpaceSelection.Personal)
            s.activeProjects.forEach { project ->
                if (project.id != skipSpaceKey) add(SpaceSelection.Project(project.id))
            }
        }
        if (targets.isEmpty()) return
        val seq = moneySpaceMonthsSeq.incrementAndGet()
        viewModelScope.launch {
            val fetched = buildMap {
                for (target in targets) {
                    val result = fetchAndCacheMoneyMonth(api, dao, s.config, target, monthKey)
                    result.getOrNull()?.let { put(spaceToMoneyParam(target), it) }
                }
            }
            if (fetched.isNotEmpty() && moneySpaceMonthsSeq.get() == seq) {
                _uiState.update { cur ->
                    if (cur.moneyMonthKey == monthKey) {
                        cur.copy(moneySpaceMonths = cur.moneySpaceMonths + fetched)
                    } else {
                        cur
                    }
                }
            }
        }
    }
    fun shiftMoneyMonth(delta: Long) {
        val cur = _uiState.value.moneyMonthKey ?: currentMonthKey(_uiState.value.todayBkk)
        refreshMoneyMonth(shiftMonthKey(cur, delta))
    }
    fun openMoneyBudgetSheet() = openMoneyBudgetSheetFor(spaceToMoneyParam(_uiState.value.effectiveSpace))
    fun openMoneyBudgetSheetFor(spaceKey: String) {
        val normalized = spaceKey.takeUnless { it == "all" } ?: "personal"
        _uiState.update { it.copy(showMoneyBudgetSheet = true, moneyBudgetSpace = normalized, moneySheetError = null) }
    }
    fun closeMoneyBudgetSheet() { _uiState.update { it.copy(showMoneyBudgetSheet = false, moneyBudgetSpace = null, moneySheetError = null) } }
    fun selectMoneyTx(tx: MoneyMonthTxDto?) {
        owes.clearTxOweError()
        _uiState.update { it.copy(selectedMoneyTx = tx, moneySheetError = null) }
        if (tx != null) owes.refreshContacts()
    }
    fun saveMoneyBudget(rawAmount: String) {
        val s = _uiState.value
        if (!s.config.isConfigured || s.moneySheetSaving) return
        val spaceParam = (s.moneyBudgetSpace ?: spaceToMoneyParam(s.effectiveSpace)).takeUnless { it == "all" } ?: "personal"
        _uiState.update { it.copy(moneySheetSaving = true, moneySheetError = null) }
        viewModelScope.launch {
            submitMoneyBudget(api, s.config, spaceParam, rawAmount)
                .onSuccess {
                    _uiState.update { it.copy(moneySheetSaving = false, showMoneyBudgetSheet = false, moneyBudgetSpace = null, transientMessage = "Budget saved") }
                    refreshMoneyMonth()
                }
                .onFailure { err -> _uiState.update { it.copy(moneySheetSaving = false, moneySheetError = err.message.takeIf { err is IllegalArgumentException } ?: moneyErrorMessage(err)) } }
        }
    }
    fun saveMoneyTxDecision(tx: MoneyMonthTxDto, spaceParam: String, treatment: String, alwaysForPayee: Boolean) {
        val s = _uiState.value
        if (!s.config.isConfigured || s.moneySheetSaving) return
        _uiState.update { it.copy(moneySheetSaving = true, moneySheetError = null) }
        viewModelScope.launch {
            submitMoneyTxDecision(api, s.config, tx, spaceParam, treatment, alwaysForPayee)
                .onSuccess { _uiState.update { it.copy(moneySheetSaving = false, selectedMoneyTx = null, transientMessage = if (alwaysForPayee) "Rule saved" else "Updated") }; refreshMoneyMonth() }
                .onFailure { err ->
                    _uiState.update { it.copy(moneySheetSaving = false, moneySheetError = moneyTxErrorMessage(err)) }
                    // A saved rule already changed other rows, so show what the server now has.
                    if (err is PayeeRuleSavedException) refreshMoneyMonth()
                }
        }
    }
    fun selectSpace(space: SpaceSelection) {
        uiPrefs.setSelectedSpace(space)
        _uiState.update {
            it.copy(
                selectedSpace = space,
                showSpacesSheet = false,
                moneyError = null,
                accountStats = it.accountStats.copy(accountMoneyMonth = null, accountMoneyError = null),
            )
        }
        viewModelScope.launch {
            val cached = loadCachedMoneyMonth(dao, space)
            _uiState.update { it.copy(moneyMonth = cached) }
            refreshMoneyMonth()
        }
    }
    fun openCapture(initialText: String = "", kind: CaptureKind = CaptureKind.TASK, shared: Boolean = false) {
        _uiState.update { it.copy(showQuickCaptureSheet = true, quickCaptureInitialText = initialText, quickCaptureKind = kind, quickCaptureShared = shared, quickCaptureError = null, quickCaptureSpaceId = it.effectiveSpace.projectIdOrNull) }
    }
    fun closeCapture() { _uiState.update { it.copy(showQuickCaptureSheet = false, quickCaptureInitialText = "") } }
    fun setCaptureKind(kind: CaptureKind) { _uiState.update { it.copy(quickCaptureKind = kind) } }
    fun setCaptureSpace(spaceId: String?) { _uiState.update { it.copy(quickCaptureSpaceId = spaceId) } }
    fun selectTask(task: TaskDto?) { _uiState.update { it.copy(selectedTask = task) } }
    fun openSettings(page: SettingsPage = SettingsPage.SERVER) {
        navigate(NavRoute.Settings(page))
    }
    fun openSettingsToTracking() = resetTo(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING))
    fun openCalendarSettingsFromNotice() = resetTo(NavRoute.Home, NavRoute.Settings(SettingsPage.CALENDARS))
    fun closeSettings() = pop()
    fun clearTransientMessage() { _uiState.update { it.copy(transientMessage = null) } }
    fun showTransientMessage(message: String) { _uiState.update { it.copy(transientMessage = message) } }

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
        val wasConfigured = _uiState.value.config.isConfigured
        configStore.save(cleanedUrl, cleanedToken, rawDeviceId)
        calendarSyncStore.clearBackoff()
        // A new server or token deserves a try now, not after the 403/404 back-off.
        trackingPrefs.setServerNotReady(false)
        runCatching { ActivityUploader.enqueueNow(appContext) }
        refreshTrackingStatus()
        _uiState.update {
            it.copy(
                config = configStore.load(),
                navStack = if (wasConfigured) it.navStack.pop() else NavStack.Home,
                authError = false,
                lastSyncError = null,
                calendarSyncError = null,
                connectionTestStatus = null,
            )
        }
        SyncWorker.schedulePeriodic(appContext)
        viewModelScope.launch {
            dao.wakeMoneyRows()
            syncNow()
            withContext(Dispatchers.IO) { syncCalendarsIfNeeded() }
        }
        return null
    }

    fun clearCredentials() {
        configStore.clearCredentials()
        calendarSyncStore.reset()
        _uiState.update {
            it.copy(
                config = configStore.load(),
                navStack = NavStack.Home,
                authError = false,
                lastSyncError = null,
                calendarLastSentAtMs = null,
                calendarSyncError = null,
            )
        }
    }

    fun syncNow() {
        val config = _uiState.value.config
        if (!config.isConfigured || _uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true) }
            val outcome = SyncWorker.syncNow(appContext, api)
            if (!outcome.authFailed && !outcome.shouldRetry) {
                withContext(Dispatchers.IO) {
                    refreshSecondarySnapshots(api, dao, config)
                    val s = _uiState.value
                    if (blockWindowLoader.refreshForDateIfOutsideWindow(s.effectiveTimeDate, s.todayBkk, config, api)) {
                        applyTaskOverlayAndReschedule()
                    }
                    runCatching { ReminderScheduler.rescheduleFromDatabase(appContext) }
                }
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
            refreshTrackingStatus()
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

    fun captureTask(input: NewTaskInput): Boolean {
        val rawText = input.rawText.trim()
        if (rawText.isEmpty()) return false
        val today = _uiState.value.todayBkk
        val checklist = parseChecklistDraft(rawText)
        val titleSource = checklist?.title ?: rawText
        val parsedDate = parseQuickCaptureDate(titleSource, today)
        val cleanTitle = parsedDate.cleanTitle.ifBlank { titleSource }.take(300)
        val effectivePlannedDate = input.plannedDate?.takeIf { it.isNotBlank() }
            ?: parsedDate.dueDate?.toString()
            ?: if (!input.repeat.isNullOrBlank()) today.toString() else null
        val effectiveRepeat = input.repeat?.takeIf { it.isNotBlank() }
        val effectiveNotify = input.notify
        val items = checklist?.items.orEmpty().map { itemTitle ->
            CreateTaskItemDto(
                id = UUID.randomUUID().toString(),
                title = itemTitle.take(200),
            )
        }
        val wouldNotify = effectiveNotify && (effectivePlannedDate != null || !input.dueDate.isNullOrBlank())
        maybeRequestNotificationPermission(wouldNotify)
        viewModelScope.launch {
            enqueueCreateTask(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                title = cleanTitle,
                spaceId = input.spaceId,
                dueDate = input.dueDate?.takeIf { it.isNotBlank() },
                plannedDate = effectivePlannedDate,
                plannedTime = input.plannedTime?.takeIf { it.isNotBlank() },
                notify = effectiveNotify,
                repeat = effectiveRepeat,
                items = items,
            )
            _uiState.update { it.copy(showQuickCaptureSheet = false, quickCaptureInitialText = "", transientMessage = "Task saved") }
            syncNow()
        }
        return true
    }

    fun captureTask(rawText: String, spaceId: String?): Boolean =
        captureTask(NewTaskInput(rawText = rawText, spaceId = spaceId))

    fun saveGroceryList(lines: List<String>) {
        if (grocerySaveJob?.isActive == true) return
        grocerySaveJob = viewModelScope.launch {
            val result = enqueueGroceryList(dao, appContext, _uiState.value.config.isConfigured, lines)
            _uiState.update { it.afterGrocerySave(result) }
            if (result is GrocerySaveResult.Saved) syncNow()
        }
    }

    fun rescheduleTask(
        taskId: String,
        plannedDate: String,
        setPlannedTime: Boolean = false,
        plannedTime: String? = null,
    ) {
        val current = _uiState.value.allTasks.firstOrNull { it.id == taskId }
        maybeRequestNotificationPermission(current?.notify != false)
        viewModelScope.launch {
            enqueueRescheduleTask(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                taskId = taskId,
                plannedDate = plannedDate,
                setPlannedTime = setPlannedTime,
                plannedTime = plannedTime,
            )
            syncNow()
        }
    }

    fun patchTask(payload: PatchTaskOutboxPayload) {
        val current = _uiState.value.allTasks.firstOrNull { it.id == payload.taskId }
        val nextNotify = payload.notify ?: current?.notify ?: true
        val nextPlanDate = if (payload.setPlannedDate) payload.plannedDate else current?.plannedDate
        val nextDueDate = if (payload.setDueDate) payload.dueDate else current?.dueDate
        maybeRequestNotificationPermission(nextNotify && (nextPlanDate != null || nextDueDate != null))
        val withRev = if (payload.expectedRev != null) payload else payload.copy(expectedRev = current?.rev)
        viewModelScope.launch {
            enqueuePatchTask(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                payload = withRev,
            )
            syncNow()
        }
    }

    fun addTaskItem(taskId: String, rawInput: String): Int {
        val lines = splitPastedChecklistLines(rawInput)
        if (lines.isEmpty()) return 0
        viewModelScope.launch {
            val configured = _uiState.value.config.isConfigured
            val baseNow = System.currentTimeMillis()
            lines.forEachIndexed { idx, line ->
                enqueueAddTaskItem(
                    dao = dao,
                    context = appContext,
                    isConfigured = configured,
                    taskId = taskId,
                    title = line.take(200),
                    nowMs = baseNow + idx,
                )
            }
            syncNow()
        }
        return lines.size
    }

    fun setTaskItemDone(taskId: String, itemId: String, done: Boolean) {
        viewModelScope.launch {
            enqueueSetTaskItemDone(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                taskId = taskId,
                itemId = itemId,
                done = done,
            )
            syncNow()
        }
    }

    fun removeTaskItem(taskId: String, itemId: String) {
        viewModelScope.launch {
            enqueueRemoveTaskItem(
                dao = dao,
                context = appContext,
                isConfigured = _uiState.value.config.isConfigured,
                taskId = taskId,
                itemId = itemId,
            )
            syncNow()
        }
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
        calendarSyncObserver.unregister()
        flushPendingCompletions()
        super.onCleared()
    }
}
