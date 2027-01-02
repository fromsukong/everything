package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.routines.formatRoutineDaysSummary
import com.fromsukong.everything.routines.routineColorArgbOrNull
import com.fromsukong.everything.routines.routineCrossesMidnight
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar

@Composable
fun RoutinesScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onAddRoutine: () -> Unit,
    onEditRoutine: (RoutineDto) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val routines = state.routines.items
    val error = state.routines.error

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_routines",
        header = {
            HeaderBar(
                leadingText = "Routine",
                onBack = onBack,
                onAdd = if (state.routines.supported) onAddRoutine else null,
                addContentDescription = "Add routine",
            )
        },
    ) {
        if (!error.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onRefresh)
                        .padding(vertical = 4.dp),
                )
            }
            HairlineDivider()
        }

        if (!state.routines.supported) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Routines are not available on this server yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }
        } else if (routines.isEmpty()) {
            if (error.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (state.routines.loading) "Loading…" else "No routines yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    if (!state.routines.loading) {
                        Text(
                            text = "Add weekly colour bands like focus, rest, or sleep as a quiet guide in your day view.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                        )
                        Text(
                            text = "Add your first routine",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier
                                .testTag("routine_add_first")
                                .clickable(role = Role.Button, onClick = onAddRoutine)
                                .padding(vertical = 4.dp),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                routines.forEach { routine ->
                    RoutineCard(
                        routine = routine,
                        onClick = { onEditRoutine(routine) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun RoutineCard(
    routine: RoutineDto,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val swatchColor = routineColorArgbOrNull(routine.color)?.let(::Color) ?: colors.accent
    val crossesMidnight = routineCrossesMidnight(routine.startTime, routine.endTime)
    val timeText = if (crossesMidnight) {
        "${routine.startTime}\u2013${routine.endTime} (+1)"
    } else {
        "${routine.startTime}\u2013${routine.endTime}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("routine_card_${routine.id}")
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(swatchColor),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = routine.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatRoutineDaysSummary(routine.days),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelMedium,
            color = colors.muted,
            maxLines = 1,
        )
    }
}
