package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.AgendaDay
import com.fromsukong.everything.domain.AgendaRow
import com.fromsukong.everything.domain.parseBlockRepeatRule
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.spaceColorFor

@Composable
internal fun TimeAgendaView(
    agendaDays: List<AgendaDay>,
    emptyMessage: String,
    onEventClick: (DeviceCalendarEvent) -> Unit,
    onBlockClick: (PlanBlockDto) -> Unit,
    onScrolledChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val scrollState = rememberScrollState()
    val isScrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("scroll_time_agenda")
            .verticalScroll(scrollState),
    ) {
        if (agendaDays.isEmpty()) {
            SectionHeader(title = "TODAY")
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            )
            return@Column
        }

        agendaDays.forEach { day ->
            SectionHeader(title = day.label)
            day.rows.forEach { row ->
                when (row) {
                    is AgendaRow.EventRow -> AgendaEventItemRow(row, onClick = { onEventClick(row.event) })
                    is AgendaRow.BlockRow -> AgendaBlockItemRow(row, onClick = { onBlockClick(row.block) })
                    is AgendaRow.StripRow -> AgendaStripItemRow(row)
                }
            }
        }

        Text(
            text = "Nothing else to miss in the next 4 weeks.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun AgendaEventItemRow(row: AgendaRow.EventRow, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.timeLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(row.event.color)),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = row.event.title,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    HairlineDivider()
}

@Composable
internal fun AgendaBlockItemRow(row: AgendaRow.BlockRow, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    val accent = row.block.paraItemId?.let(::spaceColorFor) ?: colors.accent
    val isRepeat = parseBlockRepeatRule(row.block.repeat) != null
    val title = if (isRepeat) "${row.block.title} \u21BB" else row.block.title
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.timeLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(10.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(accent),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!row.projectLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = row.projectLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    HairlineDivider()
}

@Composable
internal fun AgendaStripItemRow(row: AgendaRow.StripRow, onClick: (() -> Unit)? = null) {
    val colors = EverythingThemeTokens.colors
    val base = spaceColorFor(row.strip.projectId)
    val baseMod = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Row(
        modifier = baseMod.padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.timeLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(base.copy(alpha = 0.45f)),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = row.strip.rowLabel(),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    HairlineDivider()
}
