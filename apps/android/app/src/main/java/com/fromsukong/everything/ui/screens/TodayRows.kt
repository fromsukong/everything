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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.formatEventTimeLabel
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.domain.SleepPill
import com.fromsukong.everything.domain.TaskSecondLine
import com.fromsukong.everything.domain.formatNapBadge
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.figureTextStyle
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun TodayEventRow(
    event: DeviceCalendarEvent,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val timeLabel = formatEventTimeLabel(event, BangkokZone)
        Text(
            text = timeLabel,
            style = figureTextStyle(timeLabel, MaterialTheme.typography.bodyMedium),
            color = colors.muted,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(event.color)),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = event.title,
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
internal fun TodayTaskRow(
    task: TaskDto,
    rightLabel: String?,
    isWarn: Boolean,
    onComplete: () -> Unit,
    onOpen: () -> Unit,
    spaceLabel: String? = null,
    secondLine: TaskSecondLine? = null,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(onClick = onComplete),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .border(1.4.dp, colors.muted, CircleShape),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondLine != null) {
                Text(
                    text = secondLine.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (secondLine.isWarn) colors.warn else colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!spaceLabel.isNullOrBlank() || !rightLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!spaceLabel.isNullOrBlank()) {
                    Text(
                        text = spaceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 100.dp),
                    )
                }
                if (!rightLabel.isNullOrBlank()) {
                    Text(
                        text = rightLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isWarn) colors.warn else colors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    HairlineDivider()
}

@Composable
internal fun BodySummaryRow(
    sleepDurationMinutes: Int?,
    napMinutes: Int,
    weightKg: Double?,
    weightDeltaKg: Double?,
    pills: List<SleepPill>,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val napBadge = formatNapBadge(napMinutes)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val sleepLabel = sleepDurationMinutes?.takeIf { it > 0 }?.let(::formatDurationMinutes) ?: "—"
            Text(
                text = sleepLabel,
                style = figureTextStyle(
                    sleepLabel,
                    MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                ),
                color = colors.ink,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(12.dp))
            if (weightKg != null) {
                val deltaText = weightDeltaKg?.let { delta ->
                    val arrow = if (delta < -0.04) "▼" else if (delta > 0.04) "▲" else ""
                    " $arrow${String.format(Locale.US, "%.1f", abs(delta))}"
                }.orEmpty()
                val weightText = "${formatWeightKg(weightKg)}$deltaText"
                Text(
                    text = weightText,
                    style = figureTextStyle(weightText, MaterialTheme.typography.bodySmall),
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.width(8.dp))
            SleepSevenPills(pills = pills)
        }
        if (napBadge != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = napBadge,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }
    }
    HairlineDivider()
}

@Composable
fun SleepSevenPills(
    pills: List<SleepPill>,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val maxBarHeight = 24.dp
    Row(
        modifier = modifier.height(maxBarHeight),
        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        pills.forEachIndexed { index, pill ->
            if (pill.isMissing) {
                Box(
                    modifier = Modifier
                        .width(7.dp)
                        .height(maxBarHeight)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.line),
                )
            } else {
                val visualFraction = pill.heightFraction.coerceIn(0.22f, 1f)
                val isCurrentNight = index == pills.lastIndex
                Box(
                    modifier = Modifier
                        .width(7.dp)
                        .height(maxBarHeight * visualFraction)
                        .alpha(if (pill.isFull) 1f else 0.45f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isCurrentNight) colors.accentGraphic else colors.muted),
                )
            }
        }
    }
}

@Composable
internal fun FailedSyncNoticeRow(
    deadCount: Int,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val noun = if (deadCount == 1) "change" else "changes"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "$deadCount $noun failed to sync",
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Retry",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier.clickable(onClick = onRetry),
            )
            Text(
                text = "Discard",
                style = MaterialTheme.typography.labelLarge,
                color = colors.muted,
                modifier = Modifier.clickable(onClick = onDiscard),
            )
        }
    }
    HairlineDivider()
}

@Composable
internal fun QuietActionRow(
    label: String,
    action: String?,
    onClick: () -> Unit,
    maxLines: Int = 1,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!action.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = action,
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                maxLines = 1,
            )
        }
    }
    HairlineDivider()
}
