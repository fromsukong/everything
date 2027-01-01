package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceDot

@Composable
internal fun KeyCalendarsSettingsSection(
    permissionGranted: Boolean,
    calendars: List<DeviceCalendarInfo>,
    selectedIds: Set<Long>,
    onToggle: (Long) -> Unit,
    onRequestPermission: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    SectionHeader(title = "KEY CALENDARS")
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
        HairlineDivider()
        return
    }
    if (calendars.isEmpty()) {
        Text(
            text = "No device calendars found.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
        HairlineDivider()
        return
    }
    calendars.forEach { cal ->
        val checked = cal.id in selectedIds
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(cal.id) }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle(cal.id) },
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.muted,
                    checkmarkColor = colors.bg,
                ),
            )
            SpaceDot(color = Color(cal.color), size = 9.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(cal.displayName, style = MaterialTheme.typography.bodyLarge, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (cal.accountName.isNotBlank()) {
                    Text(cal.accountName, style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
    }
}

@Composable
internal fun HealthConnectSettingsSection(
    availability: HealthAvailability,
    permissionState: HealthPermissionState,
    lastError: String?,
    onRequestPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val needsPermission = !permissionState.allGranted ||
        (permissionState.backgroundSupported && !permissionState.backgroundGranted)
    SectionHeader(title = "HEALTH CONNECT")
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
