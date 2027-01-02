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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.formatDisplayDate
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.safeMapOpenUri
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor
import java.time.LocalDate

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
            label = selectedPara?.title ?: "Life",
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
                text = { Text("None (Life)", color = if (selectedParaId == null) colors.accent else colors.ink) },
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlockRepeatEndsRow(
    repeatUntilIso: String?,
    minDate: LocalDate,
    onSelectNever: () -> Unit,
    onPickDate: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val parsedUntil = parseIsoDateOrNull(repeatUntilIso)
    val dateLabel = parsedUntil?.let(::formatDisplayDate) ?: "Pick date"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("ENDS", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TaskMetaChip(
                label = "Never",
                active = parsedUntil == null,
                onClick = onSelectNever,
                modifier = Modifier.testTag("block_repeat_ends_never"),
            )
            TaskMetaChip(
                label = if (parsedUntil != null) "On $dateLabel" else "On date",
                active = parsedUntil != null,
                onClick = onPickDate,
                modifier = Modifier.testTag("block_repeat_ends_date"),
            )
        }
        if (parsedUntil != null && parsedUntil.isBefore(minDate)) {
            Text(
                text = "End date must be on or after ${formatDisplayDate(minDate)}.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlockPlaceRow(
    places: List<PlaceDto>,
    selectedPlaceId: String?,
    fallbackPlace: BlockPlaceDto?,
    onSelectPlace: (String?) -> Unit,
    onOpenInMaps: (String) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var expanded by remember { mutableStateOf(false) }
    val selectedFromList = places.firstOrNull { it.id == selectedPlaceId }
    val selectedFallback = fallbackPlace?.takeIf { it.id == selectedPlaceId }
    val selectedName = selectedFromList?.name?.takeIf { it.isNotBlank() }
        ?: selectedFallback?.name?.takeIf { it.isNotBlank() }
        ?: "None"
    val mapUri = when {
        selectedFromList != null -> safeMapOpenUri(selectedFromList.mapsUrl, selectedFromList.lat, selectedFromList.lng)
        selectedFallback != null -> safeMapOpenUri(selectedFallback.mapsUrl, selectedFallback.lat, selectedFallback.lng)
        else -> null
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("PLACE", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TaskMetaChip(
                    label = if (selectedPlaceId != null) selectedName else "None",
                    active = selectedPlaceId != null,
                    showChevron = true,
                    onClick = { expanded = true },
                    modifier = Modifier.testTag("block_place_chip"),
                )
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = colors.sheet,
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                "None",
                                color = if (selectedPlaceId == null) colors.accent else colors.ink,
                            )
                        },
                        onClick = {
                            onSelectPlace(null)
                            expanded = false
                        },
                    )
                    if (selectedFallback != null && selectedFromList == null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    selectedFallback.name.ifBlank { "Saved place" },
                                    color = colors.accent,
                                )
                            },
                            onClick = {
                                onSelectPlace(selectedFallback.id)
                                expanded = false
                            },
                        )
                    }
                    places.forEach { place ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = place.name,
                                    color = if (selectedPlaceId == place.id) colors.accent else colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                onSelectPlace(place.id)
                                expanded = false
                            },
                        )
                    }
                }
            }
            if (mapUri != null) {
                Text(
                    text = "Open in Maps",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.accent,
                    modifier = Modifier
                        .testTag("block_open_in_maps")
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accentSoft)
                        .semantics { contentDescription = "Open in Maps" }
                        .clickable(role = Role.Button) { onOpenInMaps(mapUri) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}
