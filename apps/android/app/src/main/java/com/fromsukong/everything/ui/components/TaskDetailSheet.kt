package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ItemSuggestionDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.domain.filterItemSuggestions
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskDetailSheetContent(
    task: TaskDto,
    space: ParaItemDto?,
    today: LocalDate,
    suggestions: List<ItemSuggestionDto> = emptyList(),
    onComplete: (TaskDto) -> Unit,
    onReschedule: (taskId: String, plannedDate: String, setPlannedTime: Boolean, plannedTime: String?) -> Unit = { _, _, _, _ -> },
    onPatch: (PatchTaskOutboxPayload) -> Unit = {},
    onAddItem: (taskId: String, rawInput: String) -> Int = { _, _ -> 0 },
    onSetItemDone: (taskId: String, itemId: String, done: Boolean) -> Unit = { _, _, _ -> },
    onRemoveItem: (taskId: String, itemId: String) -> Unit = { _, _ -> },
    onBlockTime: (TaskDto) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val uriHandler = LocalUriHandler.current
    val safeUrl = task.externalUrl?.trim()?.takeIf {
        it.startsWith("https://") || it.startsWith("http://")
    }
    var titleDraft by remember(task.id, task.title) { mutableStateOf(task.title) }
    var itemDraft by remember(task.id) { mutableStateOf("") }
    val addItemFocus = remember { FocusRequester() }
    val filteredSuggestions = remember(suggestions, task.items) {
        filterItemSuggestions(suggestions, task.items, limit = 8)
    }
    val hasTitleChange = titleDraft.trim().isNotEmpty() && titleDraft.trim() != task.title

    val commitTitle: () -> Unit = {
        val cleaned = titleDraft.trim()
        if (cleaned.isNotEmpty() && cleaned != task.title) {
            onPatch(PatchTaskOutboxPayload(taskId = task.id, expectedRev = task.rev, title = cleaned))
        }
    }

    val submitItemDraft: () -> Unit = {
        if (itemDraft.isNotBlank()) {
            onAddItem(task.id, itemDraft)
            itemDraft = ""
            runCatching { addItemFocus.requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitTitle() }),
                modifier = Modifier.fillMaxWidth().sheetTextInput(),
            )

            val metaParts = buildList {
                add(task.status.replaceFirstChar { it.uppercaseChar() })
                add("P${task.priority.coerceIn(1, 4)}")
                if (space != null) add(space.title)
            }
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateChipPicker(
                    prefix = "Plan",
                    selectedIso = task.plannedDate,
                    today = today,
                    onSelect = { newDate ->
                        if (newDate != null) {
                            onReschedule(task.id, newDate, false, null)
                        } else {
                            onPatch(
                                PatchTaskOutboxPayload(
                                    taskId = task.id,
                                    expectedRev = task.rev,
                                    setPlannedDate = true,
                                    plannedDate = null,
                                    setRepeat = task.repeat != null,
                                    repeat = null,
                                ),
                            )
                        }
                    },
                )
                TimeChipPicker(
                    selectedTime = task.plannedTime,
                    onSelect = { newTime ->
                        if (!task.plannedDate.isNullOrBlank()) {
                            onReschedule(task.id, task.plannedDate.take(10), true, newTime)
                        } else {
                            onPatch(
                                PatchTaskOutboxPayload(
                                    taskId = task.id,
                                    expectedRev = task.rev,
                                    setPlannedTime = true,
                                    plannedTime = newTime,
                                ),
                            )
                        }
                    },
                )
                DateChipPicker(
                    prefix = "Deadline",
                    selectedIso = task.dueDate,
                    today = today,
                    onSelect = { newDue ->
                        onPatch(
                            PatchTaskOutboxPayload(
                                taskId = task.id,
                                expectedRev = task.rev,
                                setDueDate = true,
                                dueDate = newDue,
                            ),
                        )
                    },
                )
                RepeatChipPicker(
                    selectedRepeat = task.repeat,
                    onSelect = { newRepeat ->
                        val needsPlan = newRepeat != null && task.plannedDate.isNullOrBlank()
                        onPatch(
                            PatchTaskOutboxPayload(
                                taskId = task.id,
                                expectedRev = task.rev,
                                setRepeat = true,
                                repeat = newRepeat,
                                setPlannedDate = needsPlan,
                                plannedDate = if (needsPlan) today.toString() else null,
                            ),
                        )
                    },
                )
                TaskMetaChip(
                    label = if (task.notify) "No alert" else "Alert off",
                    active = !task.notify,
                    onClick = {
                        onPatch(
                            PatchTaskOutboxPayload(
                                taskId = task.id,
                                expectedRev = task.rev,
                                notify = !task.notify,
                            ),
                        )
                    },
                )
            }

            HairlineDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CHECKLIST",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                    )
                    if (task.items.isNotEmpty()) {
                        val doneCount = task.items.count { it.done }
                        Text(
                            text = "$doneCount of ${task.items.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                        )
                    }
                }

                task.items.forEach { item ->
                    ChecklistItemRow(
                        item = item,
                        onToggle = { onSetItemDone(task.id, item.id, !item.done) },
                        onRemove = { onRemoveItem(task.id, item.id) },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = itemDraft,
                        onValueChange = { next ->
                            if (next.contains('\n') || next.contains('\r')) {
                                val added = onAddItem(task.id, next)
                                if (added > 0) {
                                    itemDraft = ""
                                    runCatching { addItemFocus.requestFocus() }
                                } else {
                                    itemDraft = next.replace("\r", "").replace("\n", "")
                                }
                            } else {
                                itemDraft = next
                            }
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitItemDraft() }),
                        decorationBox = { inner ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (itemDraft.isEmpty()) {
                                    Text(
                                        text = "Add item…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.muted,
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(addItemFocus)
                            .sheetTextInput(),
                    )
                    if (itemDraft.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Add",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier.clickable(onClick = submitItemDraft),
                        )
                    }
                }

                if (filteredSuggestions.isNotEmpty()) {
                    Text(
                        text = "YOU OFTEN BUY",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        filteredSuggestions.forEach { suggestion ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.accentSoft)
                                    .clickable { onAddItem(task.id, suggestion.title) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "+ ${suggestion.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (!task.notes.isNullOrBlank()) {
                HairlineDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "NOTES",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                    )
                    Text(
                        text = task.notes.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                    )
                }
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
        }

        HairlineDivider()
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasTitleChange) {
                    Text(
                        text = "Save title",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink,
                        modifier = Modifier
                            .clickable(onClick = commitTitle)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
                Text(
                    text = "Block time",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.muted,
                    modifier = Modifier
                        .clickable { onBlockTime(task) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            Text(
                text = "Mark done",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .clickable {
                        commitTitle()
                        onComplete(task)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ChecklistItemRow(
    item: TaskItemDto,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (item.done) colors.accent else Color.Transparent)
                .then(
                    if (item.done) Modifier else Modifier.border(1.4.dp, colors.muted, RoundedCornerShape(6.dp)),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (item.done) {
                Text(
                    text = "✓",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onAccent,
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
            ),
            color = if (item.done) colors.muted else colors.ink,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "×",
                style = MaterialTheme.typography.titleMedium,
                color = colors.muted,
            )
        }
    }
}
