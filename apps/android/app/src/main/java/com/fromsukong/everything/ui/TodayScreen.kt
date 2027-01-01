package com.fromsukong.everything.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.formatAsOfTimeBkk
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightDeltaKg
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.data.issueBadgeLabel
import com.fromsukong.everything.data.sleepProgressFraction
import com.fromsukong.everything.data.weightDeltaKg
import com.fromsukong.everything.health.HealthAvailability

@Composable
fun TodayScreen(
    state: MainUiState,
    onSync: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestHealthPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    onCaptureTask: (String) -> Boolean,
    onCompleteTask: (TaskDto) -> Unit,
    onLogWeight: (String) -> Boolean,
    onClearStatusMessage: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            onClearStatusMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeaderBar(
                state = state,
                onSync = onSync,
                onOpenSettings = onOpenSettings,
            )

            if (state.pendingOutboxCount > 0 || !state.lastSyncError.isNullOrBlank()) {
                StatusBanner(
                    pendingCount = state.pendingOutboxCount,
                    errorMessage = state.lastSyncError,
                )
            }

            if (!state.config.isConfigured) {
                SetupCard(onOpenSettings = onOpenSettings)
            }

            if (state.healthAvailability != HealthAvailability.UNAVAILABLE && !state.healthPermissionsGranted) {
                HealthConnectBanner(
                    availability = state.healthAvailability,
                    onRequestPermissions = onRequestHealthPermissions,
                    onOpenHealthSettings = onOpenHealthSettings,
                )
            }

            if (state.config.isConfigured || state.today != null) {
                val health = state.today?.health
                SleepCard(health = health)
                WeightCard(
                    health = health,
                    onLogWeight = onLogWeight,
                )
                QuickCaptureCard(onCaptureTask = onCaptureTask)
                val visibleTasks = state.today?.topTasks
                    .orEmpty()
                    .filterNot { it.id in state.optimisticallyCompletedIds }
                    .take(3)
                TopTasksCard(
                    tasks = visibleTasks,
                    inboxCount = state.today?.inboxCount ?: 0,
                    openTaskCount = state.today?.openTaskCount ?: 0,
                    hasSnapshot = state.today != null,
                    onCompleteTask = onCompleteTask,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HeaderBar(
    state: MainUiState,
    onSync: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "everything",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                SyncPill(state = state)
            }
            val dateLabel = state.today?.todayDateBkk?.takeIf { it.isNotBlank() } ?: "Asia/Bangkok"
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onSync,
                enabled = state.config.isConfigured && !state.isSyncing,
            ) {
                if (state.isSyncing) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Sync now",
                    )
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Server settings",
                )
            }
        }
    }
}

@Composable
private fun SyncPill(state: MainUiState) {
    val label = when {
        !state.config.isConfigured -> "Setup needed"
        state.isOnline && state.snapshotFetchedAtMs != null ->
            "Synced ${formatAsOfTimeBkk(state.snapshotFetchedAtMs)}"
        state.snapshotFetchedAtMs != null ->
            "Offline · ${formatAsOfTimeBkk(state.snapshotFetchedAtMs)}"
        else -> "Offline"
    }
    val containerColor = when {
        !state.config.isConfigured -> MaterialTheme.colorScheme.surfaceVariant
        state.isOnline -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        !state.config.isConfigured -> MaterialTheme.colorScheme.onSurfaceVariant
        state.isOnline -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusBanner(
    pendingCount: Int,
    errorMessage: String?,
) {
    Surface(
        color = if (!errorMessage.isNullOrBlank()) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (pendingCount > 0) {
                Text(
                    text = "$pendingCount queued change(s) waiting to sync",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SetupCard(onOpenSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Connect your Tailscale server",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Enter your everything-server HTTPS Tailscale URL and a scoped bearer token to load your tasks, sleep, and weight.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenSettings) {
                Text("Open Settings")
            }
        }
    }
}

@Composable
private fun HealthConnectBanner(
    availability: HealthAvailability,
    onRequestPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Health Connect",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (availability == HealthAvailability.UPDATE_REQUIRED) {
                        "Update Health Connect to enable sleep and weight sync."
                    } else {
                        "Grant read access for sleep sessions and weight entries."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = if (availability == HealthAvailability.UPDATE_REQUIRED) {
                    onOpenHealthSettings
                } else {
                    onRequestPermissions
                },
            ) {
                Text(if (availability == HealthAvailability.UPDATE_REQUIRED) "Open" else "Allow")
            }
        }
    }
}

@Composable
private fun SleepCard(health: HealthSummaryDto?) {
    val targetMinutes = health?.targetSleepMinutes?.takeIf { it > 0 } ?: 480
    val latestMinutes = health?.latestSleep?.durationMinutes ?: 0
    val progress = sleepProgressFraction(latestMinutes, targetMinutes)
    val recentNights = health?.sleepNights.orEmpty().take(7).reversed()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = "Sleep",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (health?.latestSleep != null) {
                        "${formatDurationMinutes(latestMinutes)} / ${formatDurationMinutes(targetMinutes)}"
                    } else {
                        "No data · target ${formatDurationMinutes(targetMinutes)}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (progress >= 1f) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            if (recentNights.isNotEmpty()) {
                SleepMiniBars(nights = recentNights, targetMinutes = targetMinutes)
            }
        }
    }
}

@Composable
private fun SleepMiniBars(
    nights: List<SleepNightDto>,
    targetMinutes: Int,
) {
    val maxMinutes = maxOf(targetMinutes, nights.maxOfOrNull { it.durationMinutes } ?: targetMinutes)
        .coerceAtLeast(1)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        nights.forEach { night ->
            val ratio = (night.durationMinutes.toFloat() / maxMinutes.toFloat()).coerceIn(0.08f, 1f)
            val barColor = if (night.durationMinutes >= targetMinutes) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
            }
            val dayLabel = night.sleepDate.takeLast(2).ifBlank { "–" }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((34f * ratio).dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(barColor),
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun WeightCard(
    health: HealthSummaryDto?,
    onLogWeight: (String) -> Boolean,
) {
    var input by remember { mutableStateOf("") }
    val latest = health?.latestWeight
    val delta = weightDeltaKg(latest, health?.weightHistory.orEmpty())

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Weight",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = latest?.let { formatWeightKg(it.valueNum) } ?: "No reading yet",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (delta != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = formatWeightDeltaKg(delta),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("kg (e.g. 72.4)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (onLogWeight(input)) input = ""
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        if (onLogWeight(input)) input = ""
                    },
                ) {
                    Text("Log")
                }
            }
        }
    }
}

@Composable
private fun QuickCaptureCard(onCaptureTask: (String) -> Boolean) {
    var draft by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Quick capture to inbox...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (onCaptureTask(draft)) draft = ""
                    },
                ),
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = draft.isNotBlank(),
                onClick = {
                    if (onCaptureTask(draft)) draft = ""
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add task",
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add")
            }
        }
    }
}

@Composable
private fun TopTasksCard(
    tasks: List<TaskDto>,
    inboxCount: Int,
    openTaskCount: Int,
    hasSnapshot: Boolean,
    onCompleteTask: (TaskDto) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Top 3 Tasks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Inbox $inboxCount · Open $openTaskCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (tasks.isEmpty()) {
                Text(
                    text = if (hasSnapshot) "All clear for now." else "Sync to load your top tasks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                tasks.forEachIndexed { index, task ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    }
                    TaskRow(
                        task = task,
                        onComplete = { onCompleteTask(task) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskRow(
    task: TaskDto,
    onComplete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = false,
            onCheckedChange = { checked ->
                if (checked) onComplete()
            },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PriorityBadge(priority = task.priority)
                task.issueBadgeLabel()?.let { badge ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PriorityBadge(priority: Int) {
    val label = "P${priority.coerceIn(1, 4)}"
    val bg = when (priority) {
        1 -> MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
        2 -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when (priority) {
        1 -> MaterialTheme.colorScheme.error
        2 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
