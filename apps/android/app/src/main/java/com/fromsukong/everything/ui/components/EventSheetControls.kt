package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.ui.BlockSheetMode
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
internal fun BlockModeToggle(
    mode: BlockSheetMode,
    onSelect: (BlockSheetMode) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Row(modifier = Modifier.clip(shape).border(1.dp, colors.line, shape)) {
        BlockSheetMode.entries.forEach { entry ->
            val active = mode == entry
            Box(
                modifier = Modifier
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(entry) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = entry.label,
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
internal fun CalendarChipPicker(
    calendars: List<DeviceCalendarInfo>,
    selectedCalendarId: Long?,
    onSelect: (Long) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var expanded by remember { mutableStateOf(false) }
    val selected = calendars.firstOrNull { it.id == selectedCalendarId }
    Box {
        TaskMetaChip(
            label = selected?.displayName ?: "No calendar",
            active = selected != null,
            showChevron = calendars.isNotEmpty(),
            leading = selected?.let { cal -> { SpaceDot(color = Color(cal.color), size = 7.dp) } },
            onClick = { if (calendars.isNotEmpty()) expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.sheet,
        ) {
            calendars.forEach { cal ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = cal.displayName,
                            color = if (cal.id == selectedCalendarId) colors.accent else colors.ink,
                        )
                    },
                    leadingIcon = { SpaceDot(color = Color(cal.color), size = 8.dp) },
                    onClick = {
                        onSelect(cal.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
