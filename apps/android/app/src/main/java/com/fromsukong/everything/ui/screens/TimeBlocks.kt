package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.formatEventTimeLabel
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import java.time.Duration
import java.time.Instant

@Composable
internal fun KeyAgendaEventRow(event: DeviceCalendarEvent) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatEventTimeLabel(event, BangkokZone),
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
internal fun AllEventBlock(
    event: DeviceCalendarEvent,
    isKey: Boolean,
) {
    val colors = EverythingThemeTokens.colors
    val baseColor = Color(event.color)
    val tintBg = if (colors.isDark) {
        lerp(colors.bg, baseColor, 0.24f)
    } else {
        lerp(Color.White, baseColor, 0.16f)
    }
    val durationMinutes = if (event.allDay) {
        30L
    } else {
        Duration.between(
            Instant.ofEpochMilli(event.startEpochMs),
            Instant.ofEpochMilli(event.endEpochMs),
        ).toMinutes().coerceAtLeast(30L)
    }
    val blockHeight = (durationMinutes * 0.78f).dp.coerceIn(44.dp, 128.dp)
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = formatEventTimeLabel(event, BangkokZone),
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isKey) FontWeight.Bold else FontWeight.Normal,
            ),
            color = if (isKey) colors.ink else colors.muted,
            modifier = Modifier
                .width(50.dp)
                .padding(top = 11.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(blockHeight)
                .clip(shape)
                .drawBehind {
                    val outerRadius = 12.dp.toPx()
                    if (isKey) {
                        val accentWidth = 4.dp.toPx()
                        val innerRadius = (outerRadius - accentWidth * 0.35f).coerceAtLeast(0f)
                        drawRoundRect(
                            color = baseColor,
                            size = size,
                            cornerRadius = CornerRadius(outerRadius, outerRadius),
                        )
                        drawRoundRect(
                            color = tintBg,
                            topLeft = Offset(accentWidth, 0f),
                            size = Size(size.width - accentWidth, size.height),
                            cornerRadius = CornerRadius(innerRadius, innerRadius),
                        )
                    } else {
                        drawRoundRect(
                            color = tintBg,
                            size = size,
                            cornerRadius = CornerRadius(outerRadius, outerRadius),
                        )
                    }
                }
                .padding(
                    start = if (isKey) 16.dp else 13.dp,
                    end = 13.dp,
                    top = 10.dp,
                    bottom = 10.dp,
                ),
            contentAlignment = Alignment.TopStart,
        ) {
            Text(
                text = event.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isKey) FontWeight.Bold else FontWeight.Normal,
                ),
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
