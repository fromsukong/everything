package com.fromsukong.everything.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun KeyCalendarsSheetContent(
    calendars: List<DeviceCalendarInfo>,
    selectedIds: Set<Long>,
    onSave: (Set<Long>) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var draft by remember(selectedIds) { mutableStateOf(selectedIds) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        Text(
            text = "KEY CALENDARS",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Text(
            text = "Pick the calendars you must not miss.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))

        if (calendars.isEmpty()) {
            Text(
                text = "No device calendars found.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                calendars.forEach { cal ->
                    val checked = cal.id in draft
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                draft = if (checked) draft - cal.id else draft + cal.id
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                draft = if (isChecked) draft + cal.id else draft - cal.id
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.accent,
                                uncheckedColor = colors.muted,
                                checkmarkColor = colors.bg,
                            ),
                        )
                        SpaceDot(color = Color(cal.color), size = 9.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cal.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cal.accountName.isNotBlank()) {
                                Text(
                                    text = cal.accountName,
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
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Cancel",
                style = MaterialTheme.typography.labelLarge,
                color = colors.muted,
                modifier = Modifier
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
            Text(
                text = "Save",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .clickable { onSave(draft) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun TaskDetailSheetContent(
    task: TaskDto,
    space: ParaItemDto?,
    onComplete: (TaskDto) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val uriHandler = LocalUriHandler.current
    val safeUrl = task.externalUrl?.trim()?.takeIf {
        it.startsWith("https://") || it.startsWith("http://")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = task.title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )

        val metaParts = buildList {
            if (!task.dueDate.isNullOrBlank()) add("Due ${task.dueDate.take(10)}")
            add(task.status.replaceFirstChar { it.uppercaseChar() })
            add("P${task.priority.coerceIn(1, 4)}")
            if (space != null) add(space.title)
        }
        Text(
            text = metaParts.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )

        HairlineDivider()

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "NOTES",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
            Text(
                text = task.notes?.trim()?.takeIf { it.isNotEmpty() } ?: "No notes.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (task.notes.isNullOrBlank()) colors.muted else colors.ink,
            )
        }

        if (safeUrl != null || !task.externalId.isNullOrBlank()) {
            HairlineDivider()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "GITHUB",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                )
                Text(
                    text = task.externalId?.takeIf { it.isNotBlank() } ?: safeUrl.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (safeUrl != null) colors.accent else colors.ink,
                    modifier = if (safeUrl != null) {
                        Modifier.clickable { runCatching { uriHandler.openUri(safeUrl) } }
                    } else {
                        Modifier
                    },
                )
            }
        }

        HairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                text = "Mark done",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .clickable { onComplete(task) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}
