package com.fromsukong.everything

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainViewModel
import com.fromsukong.everything.ui.SettingsDialog
import com.fromsukong.everything.ui.TodayScreen

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val launchedForHealthRationale = isHealthRationaleIntent(intent)

        setContent {
            EverythingTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                var showRationaleDialog by remember { mutableStateOf(launchedForHealthRationale) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = PermissionController.createRequestPermissionResultContract(),
                ) {
                    viewModel.onHealthPermissionsResult()
                }

                TodayScreen(
                    state = state,
                    onSync = viewModel::syncNow,
                    onOpenSettings = viewModel::openSettings,
                    onRequestHealthPermissions = {
                        permissionLauncher.launch(HealthConnectReader.REQUIRED_PERMISSIONS)
                    },
                    onOpenHealthSettings = {
                        val settingsIntent = HealthConnectReader(this@MainActivity).settingsIntent()
                        runCatching { startActivity(settingsIntent) }
                    },
                    onCaptureTask = viewModel::captureTask,
                    onCompleteTask = viewModel::completeTask,
                    onLogWeight = viewModel::logManualWeight,
                    onClearStatusMessage = viewModel::clearStatusMessage,
                )

                if (state.showSettingsDialog) {
                    SettingsDialog(
                        initialConfig = state.config,
                        isTestingConnection = state.isTestingConnection,
                        connectionTestStatus = state.connectionTestStatus,
                        onDismiss = viewModel::closeSettings,
                        onTestConnection = viewModel::testConnection,
                        onSave = viewModel::saveSettings,
                        onClearCredentials = viewModel::clearCredentials,
                    )
                }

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

    override fun onResume() {
        super.onResume()
        viewModel.refreshHealthStatus()
    }

    private fun isHealthRationaleIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == ACTION_SHOW_PERMISSIONS_RATIONALE ||
            action == Intent.ACTION_VIEW_PERMISSION_USAGE
    }

    companion object {
        private const val ACTION_SHOW_PERMISSIONS_RATIONALE =
            "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
    }
}
