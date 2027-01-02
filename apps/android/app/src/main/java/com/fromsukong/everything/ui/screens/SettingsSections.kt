package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.formatCalendarLastSent
import com.fromsukong.everything.calendar.resolveCalendarSpace
import java.time.Instant
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.ChevronDownGlyph
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceDot
import com.fromsukong.everything.ui.spaceColorFor

@Composable
internal fun KeyCalendarsSettingsSection(
    permissionGranted: Boolean,
    calendars: List<DeviceCalendarInfo>,
    selectedIds: Set<Long>,
    calendarSpaceIds: Map<Long, String>,
    activeProjects: List<ParaItemDto>,
    lastSentAtMs: Long? = null,
    syncError: String? = null,
    nowInstant: Instant = Instant.now(),
    serverConfigured: Boolean = false,
    send: CalendarSendState? = null,
    onSyncNow: () -> Unit = {},
    onToggle: (Long) -> Unit,
    onSetCalendarSpace: (Long, String?) -> Unit,
    onRequestPermission: () -> Unit,
    showHeader: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    val activeProjectIds = remember(activeProjects) { activeProjects.mapTo(LinkedHashSet()) { it.id } }
    if (showHeader) {
        SectionHeader(title = "KEY CALENDARS")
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
            val checked = cal.id in selectedIds
            val assignedSpace = resolveCalendarSpace(cal.id, calendarSpaceIds, activeProjectIds)
            val assignedProject = (assignedSpace as? SpaceSelection.Project)?.let { project ->
                activeProjects.firstOrNull { it.id == project.projectId }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(cal.id) }
                    .padding(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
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
                CalendarSpacePicker(
                    selectedProject = assignedProject,
                    activeProjects = activeProjects,
                    onSelectProject = { projectId -> onSetCalendarSpace(cal.id, projectId) },
                )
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
private fun CalendarSpacePicker(
    selectedProject: ParaItemDto?,
    activeProjects: List<ParaItemDto>,
    onSelectProject: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val label = "Space: ${selectedProject?.title ?: "Life"}"

    Box {
        Row(
            modifier = Modifier
                .widthIn(max = 152.dp)
                .clip(shape)
                .border(1.dp, colors.line, shape)
                .clickable { expanded = true }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(5.dp))
            ChevronDownGlyph(color = colors.muted)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.sheet,
        ) {
            DropdownMenuItem(
                text = { Text("Life", color = colors.ink) },
                onClick = {
                    expanded = false
                    onSelectProject(null)
                },
            )
            activeProjects.forEach { project ->
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SpaceDot(color = spaceColorFor(project.id), size = 8.dp)
                            Text(project.title, color = colors.ink)
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectProject(project.id)
                    },
                )
            }
        }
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
