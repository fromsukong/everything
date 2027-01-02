package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.formatCalendarLastSent
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceDot
import java.time.Instant

@Composable
internal fun CalendarsSettingsSection(
    permissionGranted: Boolean,
    calendars: List<DeviceCalendarInfo>,
    lastSentAtMs: Long? = null,
    syncError: String? = null,
    nowInstant: Instant = Instant.now(),
    serverConfigured: Boolean = false,
    send: CalendarSendState? = null,
    onSyncNow: () -> Unit = {},
    onRequestPermission: () -> Unit,
    showHeader: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    if (showHeader) {
        SectionHeader(title = "CALENDARS")
    }
    if (!permissionGranted) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onRequestPermission)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Calendar access is off", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            Text("Allow", style = MaterialTheme.typography.labelLarge, color = colors.accent)
        }
    } else if (calendars.isEmpty()) {
        Text(
            text = "No device calendars found.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
    } else {
        calendars.forEach { cal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SpaceDot(color = Color(cal.color), size = 9.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        cal.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (cal.accountName.isNotBlank()) {
                        Text(
                            cal.accountName,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
    if (permissionGranted && serverConfigured) {
        CalendarSyncNowRow(send = send, nowInstant = nowInstant, onSyncNow = onSyncNow)
    }
    // The row above already says it when a manual send hit the same refusal.
    if (!syncError.isNullOrBlank() && syncError != (send as? CalendarSendState.Failed)?.message) {
        Text(
            text = syncError,
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
    if (permissionGranted || lastSentAtMs != null) {
        val lastSentText = lastSentAtMs?.let { formatCalendarLastSent(it, nowInstant) } ?: "Not yet"
        Text(
            text = "Calendars last sent to server: $lastSentText",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
    HairlineDivider()
}

@Composable
private fun CalendarSyncNowRow(send: CalendarSendState?, nowInstant: Instant, onSyncNow: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    val sending = send == CalendarSendState.Sending
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !sending, onClick = onSyncNow)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Sync calendars now",
            style = MaterialTheme.typography.labelLarge,
            color = if (sending) colors.muted else colors.accent,
        )
        when (send) {
            CalendarSendState.Sending ->
                CircularProgressIndicator(strokeWidth = 2.dp, color = colors.accent, modifier = Modifier.size(16.dp))
            is CalendarSendState.Sent -> Text(
                text = "Sent ${formatCalendarLastSent(send.atMs, nowInstant)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            else -> Unit
        }
    }
    if (send is CalendarSendState.Failed) {
        Text(
            text = send.message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun HealthConnectSettingsSection(
    availability: HealthAvailability,
    permissionState: HealthPermissionState,
    lastError: String?,
    onRequestPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    showHeader: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    val needsPermission = !permissionState.allGranted ||
        (permissionState.backgroundSupported && !permissionState.backgroundGranted)
    if (showHeader) {
        SectionHeader(title = "HEALTH CONNECT")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = availability != HealthAvailability.UNAVAILABLE) {
                if (availability == HealthAvailability.AVAILABLE && needsPermission) {
                    onRequestPermissions()
                } else {
                    onOpenHealthSettings()
                }
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when {
                availability == HealthAvailability.UNAVAILABLE -> "Unavailable on this device"
                availability == HealthAvailability.UPDATE_REQUIRED -> "Update required"
                permissionState.allGranted && permissionState.backgroundSupported && !permissionState.backgroundGranted ->
                    "Sleep and weight enabled · Background off"
                permissionState.allGranted -> "Sleep and weight enabled"
                permissionState.sleepGranted -> "Sleep enabled · Weight off"
                permissionState.weightGranted -> "Weight enabled · Sleep off"
                else -> "Permission needed"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.weight(1f),
        )
        if (availability != HealthAvailability.UNAVAILABLE) {
            Text(
                text = if (needsPermission) "Allow" else "Manage",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
            )
        }
    }
    if (!lastError.isNullOrBlank()) {
        Text(
            text = lastError,
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
    HairlineDivider()
}
