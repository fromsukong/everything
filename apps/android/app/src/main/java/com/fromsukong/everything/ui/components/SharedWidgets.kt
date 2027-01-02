package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.TimeMode

@Composable
fun SpaceDot(color: Color, size: Dp = 8.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun SpaceInitialBadge(
    label: String,
    color: Color,
    size: Dp = 26.dp,
) {
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "·"
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1,
        )
        trailing?.invoke()
    }
}

@Composable
fun KeyAllToggle(
    mode: TimeMode,
    onSelect: (TimeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .border(1.dp, colors.line, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleSegment("Key", mode == TimeMode.KEY) { onSelect(TimeMode.KEY) }
        ToggleSegment("All", mode == TimeMode.ALL) { onSelect(TimeMode.ALL) }
    }
}

@Composable
private fun ToggleSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Box(
        modifier = Modifier
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) colors.accent else colors.muted,
            maxLines = 1,
        )
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = EverythingThemeTokens.colors.line,
    )
}

@Composable
fun SheetGrabHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(EverythingThemeTokens.colors.line),
        )
    }
}

@Composable
fun ChevronDownGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 8.dp, height = 5.dp)) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width / 2f, size.height)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun CheckGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(16.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(color, Offset(size.width * 0.18f, size.height * 0.54f), Offset(size.width * 0.42f, size.height * 0.78f), stroke, StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.42f, size.height * 0.78f), Offset(size.width * 0.84f, size.height * 0.24f), stroke, StrokeCap.Round)
    }
}

@Composable
fun BackArrowGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        val path = Path().apply {
            moveTo(size.width * 0.52f, size.height * 0.18f)
            lineTo(size.width * 0.18f, size.height * 0.50f)
            lineTo(size.width * 0.52f, size.height * 0.82f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.20f, size.height * 0.50f),
            end = Offset(size.width * 0.86f, size.height * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun AddSquareButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isUpArrow: Boolean = false,
    contentDescriptionText: String = if (isUpArrow) "Save" else "Quick capture",
    enabled: Boolean = true,
) {
    val colors = EverythingThemeTokens.colors
    val bgColor = if (enabled) colors.accent else colors.line
    val fgColor = if (enabled) colors.bg else colors.muted
    Box(
        modifier = modifier
            .size(width = 48.dp, height = 46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .semantics { contentDescription = contentDescriptionText }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            val stroke = 2.2.dp.toPx()
            val midX = size.width / 2f
            val midY = size.height / 2f
            if (isUpArrow) {
                drawLine(fgColor, Offset(midX, size.height * 0.85f), Offset(midX, size.height * 0.15f), stroke, StrokeCap.Round)
                drawLine(fgColor, Offset(midX, size.height * 0.15f), Offset(size.width * 0.22f, size.height * 0.43f), stroke, StrokeCap.Round)
                drawLine(fgColor, Offset(midX, size.height * 0.15f), Offset(size.width * 0.78f, size.height * 0.43f), stroke, StrokeCap.Round)
            } else {
                drawLine(fgColor, Offset(midX, size.height * 0.1f), Offset(midX, size.height * 0.9f), stroke, StrokeCap.Round)
                drawLine(fgColor, Offset(size.width * 0.1f, midY), Offset(size.width * 0.9f, midY), stroke, StrokeCap.Round)
            }
        }
    }
}
