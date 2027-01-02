package com.fromsukong.everything

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fromsukong.everything.habits.NfcAvailability
import com.fromsukong.everything.habits.checkNfcAvailability
import com.fromsukong.everything.habits.disableNfcReader
import com.fromsukong.everything.habits.enableNfcReader
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.StatementImportActivity
import com.fromsukong.everything.places.safeMapOpenUri
import com.fromsukong.everything.profile.processProfilePhotoUri
import com.fromsukong.everything.para.processParaImageUri
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingStatusHelper
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainViewModel
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.openDeviceCalendarEvent
import com.fromsukong.everything.ui.rememberPhoneSourceRequester
import com.fromsukong.everything.widget.TimeBlockWidget
import com.fromsukong.everything.widget.defaultNewBlockStart
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val launchedForHealthRationale = isHealthRationaleIntent(intent)
        handleIncomingCaptureIntent(intent)

        setContent {
            EverythingTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                var showRationaleDialog by remember { mutableStateOf(launchedForHealthRationale) }

                val healthPermissionLauncher = rememberLauncherForActivityResult(
                    contract = PermissionController.createRequestPermissionResultContract(),
                ) {
                    viewModel.onHealthPermissionsResult()
                }
                val calendarPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    viewModel.onCalendarPermissionResult(granted)
                }
                val writeCalendarPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    viewModel.onWriteCalendarPermissionResult(granted)
                }
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    viewModel.onNotificationPermissionResult(granted)
                }
                val locationBackgroundLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    viewModel.onLocationPermissionResult()
                    if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    ) {
                        openAppDetailsSettings()
                    }
                }
                val locationForegroundLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) { result ->
                    viewModel.onLocationPermissionResult()
                    // "Approximate" alone is not enough for recording.
                    val fgGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        TrackingStatusHelper.hasForegroundLocation(this@MainActivity)
                    if (fgGranted) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            !TrackingStatusHelper.hasBackgroundLocation(this@MainActivity)
                        ) {
                            TrackingPrefs(this@MainActivity).markRequestedLocationBackground()
                            locationBackgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    } else if (
                        !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
                        !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
                    ) {
                        openAppDetailsSettings()
                    }
                }
                val requestNextLocationPermission = {
                    val trackingPrefs = TrackingPrefs(this@MainActivity)
                    when {
                        !TrackingStatusHelper.hasForegroundLocation(this@MainActivity) -> {
                            val canPrompt = !trackingPrefs.hasRequestedLocationForeground() ||
                                shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ||
                                shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (canPrompt) {
                                trackingPrefs.markRequestedLocationForeground()
                                locationForegroundLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            } else {
                                openAppDetailsSettings()
                            }
                        }
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            !TrackingStatusHelper.hasBackgroundLocation(this@MainActivity) -> {
                            val canPrompt = !trackingPrefs.hasRequestedLocationBackground() ||
                                shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            if (canPrompt) {
                                trackingPrefs.markRequestedLocationBackground()
                                locationBackgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            } else {
                                openAppDetailsSettings()
                            }
                        }
                    }
                }
                val requestPhoneSource = rememberPhoneSourceRequester(
                    onResult = viewModel::onPhoneSourcePermissionResult,
                    openAppDetails = ::openAppDetailsSettings,
                )
                LaunchedEffect(state.requestNotificationPermissionNonce) {
                    if (state.requestNotificationPermissionNonce > 0L) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.clearNotificationPermissionRequest()
                        }
                    }
                }
                val statementPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        val importIntent = Intent(this@MainActivity, StatementImportActivity::class.java)
                            .setAction(Intent.ACTION_SEND)
                            .setType("application/pdf")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { startActivity(importIntent) }
                    }
                }
                val photoScope = rememberCoroutineScope()
                val profilePhotoPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia(),
                ) { uri ->
                    if (uri != null) {
                        photoScope.launch {
                            val processed = withContext(Dispatchers.IO) {
                                processProfilePhotoUri(this@MainActivity, uri)
                            }
                            processed
                                .onSuccess { bytes -> viewModel.profile.uploadPhoto(bytes) }
                                .onFailure { viewModel.profile.onPhotoPickFailed() }
                        }
                    }
                }

                val scope = rememberCoroutineScope()
                var pendingParaImageId by remember { mutableStateOf<String?>(null) }
                val paraPhotoPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia(),
                ) { uri ->
                    val targetId = pendingParaImageId
                    pendingParaImageId = null
                    if (uri != null && targetId != null) {
                        scope.launch {
                            processParaImageUri(this@MainActivity, uri)
                                .onSuccess { bytes -> viewModel.projects.uploadImage(targetId, bytes) }
                                .onFailure {
                                    viewModel.projects.reportImageError(
                                        targetId,
                                        "Could not read that image. Try another photo.",
                                    )
                                }
                        }
                    }
                }

                val actions = remember {
                    EverythingAppActions(
                        onNavigate = viewModel::navigate,
                        onSwitchTab = viewModel::switchTab,
                        onResetTo = viewModel::resetTo,
                        onBack = viewModel::pop,
                        onTimeDateChange = viewModel::setTimeDate,
                        onSummaryToggle = viewModel::setSummaryExpanded,
                        onEventClick = viewModel::openEventSheet,
                        onOpenEventInCalendarApp = { ev -> openDeviceCalendarEvent(this@MainActivity, ev) },
                        onRequestRemoveEvent = {
                            viewModel.requestRemoveEvent {
                                writeCalendarPermissionLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                            }
                        },
                        onEventRemoveScopeChange = viewModel::setEventRemoveScope,
                        onCancelEventRemoval = viewModel::cancelEventRemoval,
                        onConfirmRemoveEvent = viewModel::confirmRemoveEvent,
                        onDismissEventSheet = viewModel::dismissEventSheet,
                        onOpenNewBlock = viewModel::openNewBlockSheet,
                        onOpenNewBlockForPara = viewModel::openNewBlockForPara,
                        onOpenBlockForTask = viewModel::openBlockForTask,
                        onOpenExistingBlock = viewModel::openExistingBlockSheet,
                        onBlockMoveOrResize = viewModel::moveOrResizeBlock,
                        onBlockSheetModeChange = viewModel::setBlockSheetMode,
                        onCreateCalendarEvent = viewModel::createCalendarEvent,
                        onRequestWriteCalendarPermission = {
                            writeCalendarPermissionLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                        },
                        onDismissBlockSheet = viewModel::closeBlockSheet,
                        onSaveBlock = viewModel::saveBlock,
                        onRemoveBlock = viewModel::removeBlock,
                        onOpenCapture = { kind -> viewModel.openCapture(kind = kind) },
                        onOpenCaptureForPara = { paraId -> viewModel.openCapture(kind = CaptureKind.TASK, paraItemId = paraId) },
                        onDismissCapture = viewModel::closeCapture,
                        onCaptureKindChange = viewModel::setCaptureKind,
                        onCaptureParaChange = viewModel::setCaptureParaItem,
                        onSubmitTask = viewModel::captureTask,
                        onSubmitWeight = viewModel::logManualWeight,
                        onSubmitGrocery = viewModel::saveGroceryList,
                        onCompleteTask = viewModel::requestCompleteTask,
                        onRescheduleTask = viewModel::rescheduleTask,
                        onPatchTask = viewModel::patchTask,
                        onAddTaskItem = viewModel::addTaskItem,
                        onSetTaskItemDone = viewModel::setTaskItemDone,
                        onRemoveTaskItem = viewModel::removeTaskItem,
                        onUndoComplete = viewModel::undoCompleteTask,
                        onCommitUndo = viewModel::commitUndoComplete,
                        onSelectTask = viewModel::selectTask,
                        onRequestCalendarPermission = {
                            calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                        },
                        onRequestNotificationPermission = {
                            val reminderStore = com.fromsukong.everything.reminders.ReminderStore(this@MainActivity)
                            val canPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                (!reminderStore.hasRequestedNotificationPermission() ||
                                    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                            if (canPrompt) {
                                reminderStore.markRequestedNotificationPermission()
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                runCatching { startActivity(settingsIntent) }.onFailure {
                                    runCatching {
                                        startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                                .setData(Uri.fromParts("package", packageName, null)),
                                        )
                                    }
                                }
                            }
                        },
                        onSyncCalendarsNow = viewModel::syncCalendarsNow,
                        onOpenSettingsPage = viewModel::openSettings,
                        onOpenTrackingSettings = viewModel::openSettingsToTracking,
                        onOpenCalendarSettingsNotice = viewModel::openCalendarSettingsFromNotice,
                        onRefreshHabits = { viewModel.habits.refresh() },
                        onNewHabit = { viewModel.habits.openSheet(null) },
                        onEditHabit = { viewModel.habits.openSheet(it) },
                        onDismissHabitSheet = { viewModel.habits.closeSheet() },
                        onSaveHabit = { viewModel.habits.save(it) },
                        onDeleteHabit = { viewModel.habits.delete() },
                        onLinkHabitTag = { habit ->
                            viewModel.habits.openNfcLink(habit)
                            when (checkNfcAvailability(this@MainActivity)) {
                                NfcAvailability.DISABLED -> viewModel.habits.setNfcDisabledError()
                                NfcAvailability.UNAVAILABLE -> viewModel.habits.setNfcUnavailableError()
                                NfcAvailability.AVAILABLE -> enableNfcReader(this@MainActivity) { tag ->
                                    runOnUiThread { viewModel.habits.onTagDiscoveredInForeground(tag) }
                                }
                            }
                        },
                        onDismissNfcLink = { viewModel.habits.closeNfcLink() },
                        onOpenNfcSettings = {
                            runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                .onFailure { openAppDetailsSettings() }
                        },
                        onRetryNfcLink = {
                            when (checkNfcAvailability(this@MainActivity)) {
                                NfcAvailability.DISABLED -> viewModel.habits.setNfcDisabledError()
                                NfcAvailability.UNAVAILABLE -> viewModel.habits.setNfcUnavailableError()
                                NfcAvailability.AVAILABLE -> {
                                    viewModel.habits.resetNfcScan()
                                    enableNfcReader(this@MainActivity) { tag ->
                                        runOnUiThread { viewModel.habits.onTagDiscoveredInForeground(tag) }
                                    }
                                }
                            }
                        },
                        onRefreshGoals = { viewModel.goals.refresh() },
                        onNewGoal = { viewModel.goals.openSheet(null) },
                        onEditGoal = { viewModel.goals.openSheet(it) },
                        onDismissGoalSheet = { viewModel.goals.closeSheet() },
                        onSaveGoal = { viewModel.goals.save(it) },
                        onDeleteGoal = { viewModel.goals.delete() },
                        onToggleGoalStep = { goal, stepId -> viewModel.goals.toggleStep(goal, stepId) },
                        onDropGoal = { viewModel.goals.drop(it) },
                        onReopenGoal = { viewModel.goals.reopen(it) },
                        onSaveBirthDate = { viewModel.profile.saveBirthDate(it) },
                        onOpenProfileEdit = { viewModel.profile.openEditSheet() },
                        onDismissProfileEdit = { viewModel.profile.closeEditSheet() },
                        onOpenPurposeEdit = { viewModel.profile.openPurposeEditSheet() },
                        onDismissPurposeEdit = { viewModel.profile.closePurposeEditSheet() },
                        onSaveProfile = { viewModel.profile.saveProfile(it) },
                        onPickProfilePhoto = {
                            runCatching {
                                profilePhotoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            }
                        },
                        onRemoveProfilePhoto = { viewModel.profile.deletePhoto() },
                        onCopyText = { label, value -> copyTextToClipboard(label, value) },
                        onOpenInMaps = { rawUri -> openSafeMapUri(rawUri) },
                        onRefreshProfile = { viewModel.profile.refresh() },
                        onRefreshPlaces = { viewModel.places.refresh() },
                        onAddPlace = { viewModel.places.openSheet(null) },
                        onEditPlace = { viewModel.places.openSheet(it) },
                        onDismissPlaceSheet = { viewModel.places.closeSheet() },
                        onSavePlace = { viewModel.places.save(it) },
                        onDeletePlace = { viewModel.places.delete() },
                        onRefreshRoutines = { viewModel.routines.refresh() },
                        onAddRoutine = { viewModel.routines.openSheet(null) },
                        onEditRoutine = { viewModel.routines.openSheet(it) },
                        onDismissRoutineSheet = { viewModel.routines.closeSheet() },
                        onSaveRoutine = { viewModel.routines.save(it) },
                        onDeleteRoutine = { viewModel.routines.delete() },
                        onRefreshCareer = { viewModel.career.refresh() },
                        onAddCareerRole = { viewModel.career.openRoleSheet(null) },
                        onOpenCareerRole = { viewModel.career.openRoleSheet(it) },
                        onDismissCareerRoleSheet = { viewModel.career.closeRoleSheet() },
                        onSaveCareerRole = { role, salarySatang -> viewModel.career.saveRole(role, salarySatang) },
                        onRetryCareerRolePay = { viewModel.career.retryRolePay() },
                        onDeleteCareerRole = { viewModel.career.deleteRole() },
                        onAddCareerPay = { roleId -> viewModel.career.openPaySheet(roleId, null) },
                        onEditCareerPay = { roleId, pay -> viewModel.career.openPaySheet(roleId, pay) },
                        onDismissCareerPaySheet = { viewModel.career.closePaySheet() },
                        onSaveCareerPay = { viewModel.career.savePay(it) },
                        onDeleteCareerPay = { viewModel.career.deletePay() },
                        onEditParaItem = { viewModel.projects.openSheet(it) },
                        onDismissParaEditSheet = { viewModel.projects.closeSheet() },
                        onPickParaImage = { itemId ->
                            pendingParaImageId = itemId
                            paraPhotoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onRemoveParaImage = { itemId -> viewModel.projects.removeImage(itemId) },
                        onSaveParaItem = { startPatch, targetPatch, colorPatch ->
                            viewModel.projects.save(startPatch, targetPatch, colorPatch)
                        },
                        onRefreshContacts = { viewModel.owes.refreshContacts() },
                        onTestConnection = viewModel::testConnection,
                        onSaveServer = viewModel::saveSettings,
                        onClearCredentials = viewModel::clearCredentials,
                        onRequestHealthPermissions = {
                            healthPermissionLauncher.launch(viewModel.uiState.value.requestableHealthPermissions)
                        },
                        onRetryFailedSync = viewModel::retryDeadSyncItems,
                        onDiscardFailedSync = viewModel::discardDeadSyncItems,
                        onOpenHealthSettings = {
                            val settingsIntent = HealthConnectReader(this@MainActivity).settingsIntent()
                            runCatching { startActivity(settingsIntent) }
                        },
                        onOpenNotificationAccessSettings = {
                            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                        },
                        onSetTrackingEnabled = { enabled ->
                            viewModel.setTrackingEnabled(enabled)
                            if (enabled && (
                                    !TrackingStatusHelper.hasForegroundLocation(this@MainActivity) ||
                                        !TrackingStatusHelper.hasBackgroundLocation(this@MainActivity)
                                    )
                            ) {
                                requestNextLocationPermission()
                            }
                        },
                        onRequestTrackingLocation = { requestNextLocationPermission() },
                        onRequestBatteryUnrestricted = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                .setData(Uri.fromParts("package", packageName, null))
                            runCatching { startActivity(intent) }.onFailure {
                                openAppDetailsSettings()
                            }
                        },
                        onOpenUsageAccessSettings = {
                            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                                .onFailure { openAppDetailsSettings() }
                        },
                        onRequestPhoneSource = requestPhoneSource,
                        onOpenMoneyBankPicker = { viewModel.setMoneyBankPickerVisible(true) },
                        onDismissMoneyBankPicker = { viewModel.setMoneyBankPickerVisible(false) },
                        onToggleMoneyBankApp = viewModel::toggleMoneyBankApp,
                        onImportStatement = { statementPickerLauncher.launch(arrayOf("application/pdf")) },
                        onMoneyPrevMonth = { viewModel.shiftMoneyMonth(-1) },
                        onMoneyNextMonth = { viewModel.shiftMoneyMonth(1) },
                        onMoneySelectMonth = { viewModel.refreshMoneyMonth(it) },
                        onSelectMoneySegment = viewModel::selectMoneySegment,
                        onOpenMoneyBudget = viewModel::openMoneyBudgetSheet,
                        onOpenMoneyBudgetForSpace = viewModel::openMoneyBudgetSheetFor,
                        onDismissMoneyBudget = viewModel::closeMoneyBudgetSheet,
                        onSaveMoneyBudget = viewModel::saveMoneyBudget,
                        onRemoveMoneyBudget = { viewModel.saveMoneyBudget("0") },
                        onSelectMoneyTx = viewModel::selectMoneyTx,
                        onSaveMoneyTx = viewModel::saveMoneyTxDecision,
                        onAddHolding = { viewModel.holdings.open(null) },
                        onSelectHolding = { viewModel.holdings.open(it) },
                        onDismissHolding = { viewModel.holdings.close() },
                        onSaveHolding = { viewModel.holdings.save(it) },
                        onRemoveHolding = { viewModel.holdings.remove() },
                        onCreateContact = { name, id -> viewModel.owes.createContactInline(name, id) },
                        onAddPerson = { viewModel.owes.openContact(null) },
                        onSelectPerson = { viewModel.owes.openContact(it) },
                        onOpenContactDetail = viewModel::openContactDetail,
                        onLoadContactDetail = { id, force -> viewModel.loadContactDetail(id, force) },
                        onLogMeetingToday = { id, note -> viewModel.logMeetingToday(id, note) },
                        onFetchContactPhoto = viewModel::fetchContactPhoto,
                        onPickContactPhoto = { contact, uri -> viewModel.onContactPhotoPicked(contact, uri) },
                        onRemoveContactPhoto = viewModel::removeContactPhoto,
                        onOpenContactOwe = { contact, kind -> viewModel.openContactOwe(contact, kind) },
                        onDismissContactSheet = { viewModel.owes.closeContact() },
                        onSaveContact = { id, draft -> viewModel.owes.saveContact(id, draft) },
                        onDeleteContact = { id -> viewModel.owes.deleteContact(id) },
                        onOpenQuickOwe = { kind -> viewModel.owes.openQuickOwe(kind) },
                        onDismissQuickOwe = { viewModel.owes.closeQuickOwe() },
                        onSaveStandaloneOwe = { cid, pid, kind, amt, date, note, close ->
                            viewModel.owes.saveStandaloneOwe(cid, pid, kind, amt, date, note, close)
                        },
                        onSaveTxOwes = { tx, entries, onDone ->
                            viewModel.owes.saveTxOwes(tx.id, tx.occurredAt, tx.space, entries, onDone)
                        },
                        onDeleteOwe = { oweId, contactId -> viewModel.owes.deleteOwe(oweId, contactId) },
                        onAddEventPerson = { ev, contact -> viewModel.eventPeople.addPerson(ev, contact) },
                        onRemoveEventPerson = { ev, cid -> viewModel.eventPeople.removePerson(ev, cid) },
                        onClearTransientMessage = viewModel::clearTransientMessage,
                    )
                }

                EverythingApp(state = state, actions = actions, photoCache = viewModel.photoCache)

                if (showRationaleDialog) {
                    AlertDialog(
                        onDismissRequest = { showRationaleDialog = false },
                        title = { Text(stringResource(R.string.health_rationale_title)) },
                        text = { Text(stringResource(R.string.health_rationale_body)) },
                        confirmButton = {
                            TextButton(onClick = { showRationaleDialog = false }) {
                                Text("OK")
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingCaptureIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshOnResume()
        // Keeps UID fallback active while the app is open and handles returning from NFC settings.
        val availability = enableNfcReader(this) { tag ->
            runOnUiThread { viewModel.habits.onTagDiscoveredInForeground(tag) }
        }
        val linkSheet = viewModel.uiState.value.nfcLinkSheet
        if (linkSheet != null) {
            when (availability) {
                NfcAvailability.DISABLED -> viewModel.habits.setNfcDisabledError()
                NfcAvailability.UNAVAILABLE -> viewModel.habits.setNfcUnavailableError()
                NfcAvailability.AVAILABLE -> {
                    val err = linkSheet.status as? com.fromsukong.everything.habits.NfcLinkStatus.Error
                    if (err?.openNfcSettings == true) viewModel.habits.resetNfcScan()
                }
            }
        }
    }

    override fun onPause() {
        disableNfcReader(this)
        super.onPause()
    }

    override fun onStop() {
        viewModel.flushPendingCompletions()
        super.onStop()
    }

    private fun handleIncomingCaptureIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_QUICK_CAPTURE -> viewModel.openCapture(initialText = "", kind = CaptureKind.TASK)
            TimeBlockWidget.ACTION_OPEN_TIME -> viewModel.switchTab(NavRoute.Time)
            TimeBlockWidget.ACTION_NEW_TIME_BLOCK -> {
                val (date, startTime) = defaultNewBlockStart(Instant.now())
                viewModel.switchTab(NavRoute.Time)
                viewModel.openNewBlockSheet(date, startTime)
            }
            ReminderScheduler.ACTION_OPEN_TASK -> {
                intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID)?.let(viewModel::openTaskById)
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    // Some apps share styled text, which getStringExtra would drop.
                    val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                        ?.toString()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                    viewModel.openCapture(initialText = sharedText, kind = CaptureKind.TASK, shared = true)
                }
            }
        }
    }

    private fun copyTextToClipboard(label: String, value: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        viewModel.showTransientMessage("$label copied")
    }

    private fun openSafeMapUri(rawUri: String) {
        val safe = safeMapOpenUri(rawUri, null, null) ?: return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
        }.onFailure {
            viewModel.showTransientMessage("No maps app available")
        }
    }

    private fun openAppDetailsSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.fromParts("package", packageName, null)),
            )
        }
    }

    private fun isHealthRationaleIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == ACTION_SHOW_PERMISSIONS_RATIONALE ||
            action == Intent.ACTION_VIEW_PERMISSION_USAGE
    }

    companion object {
        private const val ACTION_QUICK_CAPTURE = "com.fromsukong.everything.ACTION_QUICK_CAPTURE"
        private const val ACTION_SHOW_PERMISSIONS_RATIONALE =
            "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
    }
}
