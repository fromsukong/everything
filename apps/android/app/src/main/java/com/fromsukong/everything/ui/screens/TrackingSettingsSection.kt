package com.fromsukong.everything.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.formatAsOfTimeBkk
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.tracking.SourceAccess
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader

@Composable
internal fun TrackingSettingsSection(
    status: TrackingStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestLocation: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onRequestSource: (PhoneSource) -> Unit,
    headerModifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    if (showHeader) {
        SectionHeader(title = "TRACKING", modifier = headerModifier)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleEnabled(!status.enabled) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Track my activity",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.ink,
        )
        Switch(
            checked = status.enabled,
            onCheckedChange = onToggleEnabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
            ),
        )
    }
    HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))

    TrackingPermissionRow(
        label = "Location: all the time",
        granted = status.locationAllTimeGranted,
        actionLabel = if (!status.locationForegroundGranted) "Tap to allow" else "All the time",
        onAction = onRequestLocation,
    )
    TrackingPermissionRow(
        label = "Battery: unrestricted",
        granted = status.batteryUnrestricted,
        actionLabel = "Tap to allow",
        onAction = onRequestBatteryUnrestricted,
    )
    TrackingPermissionRow(
        label = "App usage access",
        granted = status.usageAccessGranted,
        actionLabel = "Tap to allow",
        onAction = onOpenUsageAccess,
    )
    TrackingPermissionRow(
        label = "Notification access",
        granted = status.notificationAccessGranted,
        actionLabel = "Tap to allow",
        onAction = onOpenNotificationAccess,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !status.postNotificationsGranted) {
        TrackingPermissionRow(
            label = "Notifications",
            granted = false,
            actionLabel = "Tap to allow",
            onAction = onRequestPostNotifications,
        )
    }

    PhoneSourceRows(status, onRequestSource)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "Waiting to send: ${status.waitingCount}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )
        val sentText = when {
            status.serverNotReady -> "Server not ready yet"
            status.lastSentAtMs != null -> "Last sent: ${formatAsOfTimeBkk(status.lastSentAtMs)}"
            else -> "Last sent: Not yet"
        }
        Text(
            text = sentText,
            style = MaterialTheme.typography.bodySmall,
            color = if (status.serverNotReady) colors.warn else colors.muted,
        )
    }
    HairlineDivider()
}

@Composable
private fun PhoneSourceRows(status: TrackingStatus, onRequestSource: (PhoneSource) -> Unit) {
    val healthAvailable = status.healthAccess != SourceAccess.UNAVAILABLE
    TrackingPermissionRow(
        label = "Steps, heart rate and workouts",
        granted = status.healthAccess == SourceAccess.ALLOWED,
        actionLabel = if (healthAvailable) "Tap to allow" else "Not available",
        enabled = healthAvailable,
        onAction = { onRequestSource(PhoneSource.HEALTH) },
    )
    TrackingPermissionRow(
        label = "Calls",
        granted = status.callsGranted,
        actionLabel = "Tap to allow",
        onAction = { onRequestSource(PhoneSource.CALLS) },
    )
    TrackingPermissionRow(
        label = "Text messages",
        granted = status.smsGranted,
        actionLabel = "Tap to allow",
        onAction = { onRequestSource(PhoneSource.SMS) },
    )
    TrackingPermissionRow(
        label = "Photos and videos (details only, never the files)",
        granted = status.mediaGranted,
        actionLabel = "Tap to allow",
        onAction = { onRequestSource(PhoneSource.MEDIA) },
    )
}

@Composable
private fun TrackingPermissionRow(
    label: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !granted, onClick = onAction)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (granted) colors.ink else colors.muted,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        if (granted) {
            Text(
                text = "Allowed",
                style = MaterialTheme.typography.labelMedium,
                color = colors.muted,
            )
        } else {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) colors.accent else colors.muted,
            )
        }
    }
    HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
}
