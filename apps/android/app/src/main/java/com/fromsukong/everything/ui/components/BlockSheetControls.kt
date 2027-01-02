package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

@Composable
internal fun BlockScopeToggle(scope: BlockEditScope, onSelect: (BlockEditScope) -> Unit) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Row(modifier = Modifier.clip(shape).border(1.dp, colors.line, shape)) {
        listOf(
            BlockEditScope.THIS_DAY to "This day",
            BlockEditScope.EVERY_TIME to "Every time",
        ).forEach { (value, label) ->
            val active = scope == value
            Box(
                modifier = Modifier
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (active) colors.accent else colors.muted,
                )
            }
        }
    }
}

@Composable
internal fun BlockTaskPickerList(
    openTasks: List<TaskDto>,
    selectedTaskId: String?,
    onPick: (TaskDto) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 160.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, colors.line, RoundedCornerShape(10.dp))
            .verticalScroll(rememberScrollState()),
    ) {
        openTasks.forEach { task ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(task) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (task.id == selectedTaskId) colors.accent else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            HairlineDivider()
        }
    }
}

@Composable
internal fun BlockParaChipPicker(
    paraChoices: List<ParaItemDto>,
    selectedParaId: String?,
    onSelect: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var expanded by remember { mutableStateOf(false) }
    val selectedPara = paraChoices.firstOrNull { it.id == selectedParaId }
    Box {
        TaskMetaChip(
            label = selectedPara?.title ?: "Personal",
            active = selectedPara != null,
            showChevron = true,
            leading = selectedPara?.let { p -> { SpaceDot(color = spaceColorFor(p.id), size = 7.dp) } },
            onClick = { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.sheet,
        ) {
            DropdownMenuItem(
                text = { Text("None (Personal)", color = if (selectedParaId == null) colors.accent else colors.ink) },
                onClick = { onSelect(null); expanded = false },
            )
            paraChoices.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "${item.title} (${item.type})",
                            color = if (selectedParaId == item.id) colors.accent else colors.ink,
                        )
                    },
                    onClick = { onSelect(item.id); expanded = false },
                )
            }
        }
    }
}

@Composable
internal fun BlockChoiceRow(
    label: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    customLabel: String,
    onSelect: (Int) -> Unit,
    onCustom: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                TaskMetaChip(label = text, active = selected == value, onClick = { onSelect(value) })
            }
            TaskMetaChip(label = customLabel, active = selected !in options.map { it.first }, onClick = onCustom)
        }
    }
}

@Composable
internal fun BlockRepeatRow(selected: String?, onSelect: (String?) -> Unit) {
    val colors = EverythingThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("REPEAT", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                null to "Once",
                "daily" to "Daily",
                "weekdays" to "Weekdays",
                "weekly" to "Weekly",
            ).forEach { (value, text) ->
                TaskMetaChip(label = text, active = selected == value, onClick = { onSelect(value) })
            }
        }
    }
}
