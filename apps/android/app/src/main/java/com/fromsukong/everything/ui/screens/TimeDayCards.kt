package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.ProjectTimeStrip
import com.fromsukong.everything.domain.parseBlockRepeatRule
import com.fromsukong.everything.money.formatBlockPeopleLine
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

@Composable
internal fun AllDayEventChip(event: DeviceCalendarEvent, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    val barColor = Color(event.color)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .border(1.dp, barColor.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
            .background(colors.sheet)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(barColor))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = event.title,
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ProjectStripBlock(
    strip: ProjectTimeStrip,
    dayStartMs: Long,
    hourHeightDp: Dp,
    gutterWidthDp: Dp,
    trackWidth: Dp,
) {
    val colors = EverythingThemeTokens.colors
    val base = spaceColorFor(strip.projectId)
    val startMin = ((strip.startEpochMs - dayStartMs) / 60_000f).coerceIn(0f, 1440f)
    val endMin = ((strip.endEpochMs - dayStartMs) / 60_000f).coerceIn(startMin + 15f, 1440f)
    val topDp = hourHeightDp * (startMin / 60f)
    val heightDp = (hourHeightDp * ((endMin - startMin) / 60f)).coerceAtLeast(20.dp)
    Box(
        modifier = Modifier
            .offset(x = gutterWidthDp, y = topDp)
            .width(trackWidth)
            .height(heightDp)
            .clip(RoundedCornerShape(6.dp))
            .background(base.copy(alpha = if (colors.isDark) 0.18f else 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = strip.gridLabel(BangkokZone),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = lerp(base, colors.ink, if (colors.isDark) 0.4f else 0.25f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TimelineEventCard(event: DeviceCalendarEvent, modifier: Modifier, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    val calColor = Color(event.color)
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.bg.copy(alpha = 0.94f))
            .border(1.dp, calColor.copy(alpha = 0.65f), shape)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.width(3.5.dp).fillMaxSize().background(calColor))
        Text(
            text = event.title,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun TimelineBlockCard(
    block: PlanBlockDto,
    projectLabel: String?,
    modifier: Modifier,
    isDragging: Boolean = false,
    showPeople: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val accent = block.paraItemId?.let(::spaceColorFor) ?: colors.accent
    val fillAlpha = when {
        isDragging && colors.isDark -> 0.48f
        isDragging -> 0.34f
        colors.isDark -> 0.36f
        else -> 0.22f
    }
    val fill = lerp(colors.bg, accent, fillAlpha)
    val shape = RoundedCornerShape(6.dp)
    val isRepeat = parseBlockRepeatRule(block.repeat) != null
    val label = if (isRepeat) "${block.title} \u21BB" else block.title
    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .then(
                if (isDragging) Modifier.border(1.5.dp, accent, shape) else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(start = 7.dp, end = 7.dp, top = 4.dp, bottom = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (showPeople) {
            formatBlockPeopleLine(block.people)?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!projectLabel.isNullOrBlank()) {
            Text(
                text = projectLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
