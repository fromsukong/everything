package com.fromsukong.everything

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.StatementImportActivity
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainViewModel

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

                val actions = remember {
                    EverythingAppActions(
                        onNavigate = viewModel::navigate,
                        onOpenApps = { viewModel.setAppsSheetVisible(true) },
                        onDismissApps = { viewModel.setAppsSheetVisible(false) },
                        onPinToSlot = viewModel::pinToSlot,
                        onOpenSpaces = { viewModel.setSpacesSheetVisible(true) },
                        onDismissSpaces = { viewModel.setSpacesSheetVisible(false) },
                        onSelectSpace = viewModel::selectSpace,
                        onTimeModeChange = viewModel::setTimeMode,
                        onOpenCapture = { viewModel.openCapture() },
                        onDismissCapture = viewModel::closeCapture,
                        onCaptureKindChange = viewModel::setCaptureKind,
                        onCaptureSpaceChange = viewModel::setCaptureSpace,
                        onSubmitTask = viewModel::captureTask,
                        onSubmitWeight = viewModel::logManualWeight,
                        onCompleteTask = viewModel::requestCompleteTask,
                        onUndoComplete = viewModel::undoCompleteTask,
                        onCommitUndo = viewModel::commitUndoComplete,
                        onSelectTask = viewModel::selectTask,
                        onRequestCalendarPermission = {
                            calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                        },
                        onOpenKeyCalendars = { viewModel.setKeyCalendarsSheetVisible(true) },
                        onDismissKeyCalendars = viewModel::dismissKeyCalendarsSheet,
                        onSaveKeyCalendars = viewModel::saveKeyCalendars,
                        onToggleKeyCalendar = viewModel::toggleKeyCalendar,
                        onOpenSettings = viewModel::openSettings,
                        onCloseSettings = viewModel::closeSettings,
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
                        onOpenMoneyBankPicker = { viewModel.setMoneyBankPickerVisible(true) },
                        onDismissMoneyBankPicker = { viewModel.setMoneyBankPickerVisible(false) },
                        onToggleMoneyBankApp = viewModel::toggleMoneyBankApp,
                        onImportStatement = { statementPickerLauncher.launch(arrayOf("application/pdf")) },
                        onClearTransientMessage = viewModel::clearTransientMessage,
                    )
                }

                EverythingApp(state = state, actions = actions)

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
    }

    override fun onStop() {
        viewModel.flushPendingCompletions()
        super.onStop()
    }

    private fun handleIncomingCaptureIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_QUICK_CAPTURE -> viewModel.openCapture(initialText = "", kind = CaptureKind.TASK)
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                    viewModel.openCapture(initialText = sharedText, kind = CaptureKind.TASK)
                }
            }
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
