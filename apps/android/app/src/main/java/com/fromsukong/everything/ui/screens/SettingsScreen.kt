package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.components.HairlineDivider

@Composable
fun SettingsScreen(
    page: SettingsPage,
    state: MainUiState,
    onClose: () -> Unit,
    onTestConnection: (String) -> Unit,
    onSaveServer: (baseUrl: String, token: String, deviceId: String) -> String?,
    onClearCredentials: () -> Unit,
    onToggleKeyCalendar: (Long) -> Unit,
    onSetCalendarSpace: (Long, String?) -> Unit = { _, _ -> },
    onSyncCalendarsNow: () -> Unit = {},
    onRequestCalendarPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit = {},
    onRequestHealthPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    onOpenNotificationAccess: () -> Unit = {},
    onSetTrackingEnabled: (Boolean) -> Unit = {},
    onRequestTrackingLocation: () -> Unit = {},
    onRequestBatteryUnrestricted: () -> Unit = {},
    onOpenUsageAccess: () -> Unit = {},
    onRequestPhoneSource: (PhoneSource) -> Unit = {},
    onRetryFailedSync: () -> Unit = {},
    onDiscardFailedSync: () -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "← Back",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .semantics { contentDescription = "Back" }
                    .clickable(role = Role.Button, onClick = onClose)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
            )
            Text(page.title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Spacer(modifier = Modifier.size(48.dp))
        }
        HairlineDivider()

        when (page) {
            SettingsPage.CALENDARS -> KeyCalendarsSettingsSection(
                permissionGranted = state.calendarPermissionGranted,
                calendars = state.deviceCalendars,
                selectedIds = state.keyCalendarIds,
                calendarSpaceIds = state.calendarSpaceIds,
                activeProjects = state.activeProjects,
                lastSentAtMs = state.calendarLastSentAtMs,
                syncError = state.calendarSyncError,
                serverConfigured = state.config.isConfigured,
                send = state.calendarSend,
                onSyncNow = onSyncCalendarsNow,
                nowInstant = state.nowInstant,
                onToggle = onToggleKeyCalendar,
                onSetCalendarSpace = onSetCalendarSpace,
                onRequestPermission = onRequestCalendarPermission,
                showHeader = false,
            )

            SettingsPage.HEALTH_CONNECT -> {
                HealthConnectSettingsSection(
                    availability = state.healthAvailability,
                    permissionState = state.healthPermissionState,
                    lastError = state.lastHealthError,
                    onRequestPermissions = onRequestHealthPermissions,
                    onOpenHealthSettings = onOpenHealthSettings,
                    showHeader = false,
                )
                if (state.accountStats.activityAvailability == HealthAvailability.AVAILABLE) {
                    val stepsAndWorkoutsAllowed = state.accountStats.activityStepsAllowed &&
                        state.accountStats.activityWorkoutsAllowed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !stepsAndWorkoutsAllowed) {
                                onRequestPhoneSource(PhoneSource.HEALTH)
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (stepsAndWorkoutsAllowed) {
                                "Steps and workouts enabled"
                            } else {
                                "Steps and workouts (for Account display)"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (stepsAndWorkoutsAllowed) colors.ink else colors.muted,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (stepsAndWorkoutsAllowed) "Allowed" else "Allow",
                            style = if (stepsAndWorkoutsAllowed) {
                                MaterialTheme.typography.labelMedium
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            color = if (stepsAndWorkoutsAllowed) colors.muted else colors.accent,
                        )
                    }
                    HairlineDivider()
                }
            }

            SettingsPage.TRACKING -> TrackingSettingsSection(
                status = state.trackingStatus,
                onToggleEnabled = onSetTrackingEnabled,
                onRequestLocation = onRequestTrackingLocation,
                onRequestBatteryUnrestricted = onRequestBatteryUnrestricted,
                onOpenUsageAccess = onOpenUsageAccess,
                onOpenNotificationAccess = onOpenNotificationAccess,
                onRequestPostNotifications = onRequestNotificationPermission,
                onRequestSource = onRequestPhoneSource,
                showHeader = false,
            )

            SettingsPage.NOTIFICATIONS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.notificationPermissionGranted, onClick = onRequestNotificationPermission)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.notificationPermissionGranted) {
                            "Task reminders are on"
                        } else {
                            "Task reminders are off"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.notificationPermissionGranted) colors.ink else colors.muted,
                    )
                    Text(
                        text = if (state.notificationPermissionGranted) "Allowed" else "Allow",
                        style = if (state.notificationPermissionGranted) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        color = if (state.notificationPermissionGranted) colors.muted else colors.accent,
                    )
                }
                HairlineDivider()
            }

            SettingsPage.SYNC -> {
                if (!state.lastSyncError.isNullOrBlank()) {
                    Text(
                        text = state.lastSyncError,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    HairlineDivider()
                }
                if (state.deadOutboxCount > 0) {
                    FailedSyncNoticeRow(
                        deadCount = state.deadOutboxCount,
                        onRetry = onRetryFailedSync,
                        onDiscard = onDiscardFailedSync,
                    )
                } else if (state.lastSyncError.isNullOrBlank() && !state.authError) {
                    Text(
                        text = "Everything is synced.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                    HairlineDivider()
                }
            }

            SettingsPage.SERVER -> ServerSettingsContent(
                state = state,
                onTestConnection = onTestConnection,
                onSaveServer = onSaveServer,
                onClearCredentials = onClearCredentials,
            )
        }
        Spacer(modifier = Modifier.height(28.dp))
    }
}

@Composable
private fun ServerSettingsContent(
    state: MainUiState,
    onTestConnection: (String) -> Unit,
    onSaveServer: (baseUrl: String, token: String, deviceId: String) -> String?,
    onClearCredentials: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var baseUrl by remember(state.config.baseUrl) { mutableStateOf(state.config.baseUrl) }
    var bearerToken by remember(state.config.bearerToken) { mutableStateOf(state.config.bearerToken) }
    var deviceId by remember(state.config.deviceId) { mutableStateOf(state.config.deviceId) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HairlineField(
            label = "TAILSCALE SERVER URL",
            value = baseUrl,
            placeholder = "https://<node>.<tailnet>.ts.net",
            onValueChange = {
                baseUrl = it
                validationError = null
            },
            keyboardType = KeyboardType.Uri,
        )
        HairlineField(
            label = "SCOPED BEARER TOKEN",
            value = bearerToken,
            placeholder = "ev_...",
            onValueChange = {
                bearerToken = it
                validationError = null
            },
            isPassword = true,
        )
        HairlineField(
            label = "DEVICE ID",
            value = deviceId,
            placeholder = "android-phone",
            onValueChange = { deviceId = it },
        )
        if (!validationError.isNullOrBlank()) {
            Text(validationError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.warn)
        }
        if (!state.connectionTestStatus.isNullOrBlank()) {
            Text(state.connectionTestStatus, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.isTestingConnection) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = colors.accent, modifier = Modifier.size(16.dp))
                } else {
                    Text(
                        text = "Test /health",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (baseUrl.isNotBlank()) colors.accent else colors.muted,
                        modifier = Modifier.clickable(enabled = baseUrl.isNotBlank()) { onTestConnection(baseUrl) },
                    )
                }
                if (state.config.isConfigured) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.warn,
                        modifier = Modifier.clickable(onClick = onClearCredentials),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accent)
                    .clickable { validationError = onSaveServer(baseUrl, bearerToken, deviceId) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text("Save", style = MaterialTheme.typography.labelLarge, color = colors.bg)
            }
        }
    }
}
