package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingThemeTokens

sealed interface HomeTarget {
    data class Destination(val destination: AppDestination) : HomeTarget
    data object Settings : HomeTarget
}

enum class HomeActionIcon {
    TIME,
    TASKS,
    HABITS,
    GOALS,
    BODY,
    MONEY,
    PROJECTS,
    SETTINGS,
}

data class HomeQuickAction(
    val id: String,
    val label: String,
    val icon: HomeActionIcon,
    val target: HomeTarget,
)

/**
 * Single source of truth for the quick-action destinations shown on Today.
 * Add a future destination (e.g. Habits, Goals) as one line here.
 */
val HomeQuickActions: List<HomeQuickAction> = listOf(
    HomeQuickAction("time", "Time", HomeActionIcon.TIME, HomeTarget.Destination(AppDestination.TIME)),
    HomeQuickAction("tasks", "Tasks", HomeActionIcon.TASKS, HomeTarget.Destination(AppDestination.TASKS)),
    HomeQuickAction("habits", "Habits", HomeActionIcon.HABITS, HomeTarget.Destination(AppDestination.HABITS)),
    HomeQuickAction("goals", "Goals", HomeActionIcon.GOALS, HomeTarget.Destination(AppDestination.GOALS)),
    HomeQuickAction("body", "Body", HomeActionIcon.BODY, HomeTarget.Destination(AppDestination.BODY)),
    HomeQuickAction("money", "Money", HomeActionIcon.MONEY, HomeTarget.Destination(AppDestination.MONEY)),
    HomeQuickAction("projects", "Projects", HomeActionIcon.PROJECTS, HomeTarget.Destination(AppDestination.PARA)),
    HomeQuickAction("settings", "Settings", HomeActionIcon.SETTINGS, HomeTarget.Settings),
)

private const val QUICK_ACTION_COLUMNS = 3

@Composable
fun HomeQuickActionsGrid(
    onAction: (HomeTarget) -> Unit,
    modifier: Modifier = Modifier,
    actions: List<HomeQuickAction> = HomeQuickActions,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.chunked(QUICK_ACTION_COLUMNS).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { action ->
                    HomeQuickActionTile(
                        action = action,
                        onClick = { onAction(action.target) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(QUICK_ACTION_COLUMNS - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HomeQuickActionTile(
    action: HomeQuickAction,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        HomeQuickActionGlyph(icon = action.icon, color = colors.ink)
        Text(
            text = action.label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeQuickActionGlyph(
    icon: HomeActionIcon,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.75.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val pad = strokeWidth * 0.6f

        when (icon) {
            HomeActionIcon.TIME -> {
                val radius = (minOf(w, h) - pad * 2f) / 2f
                val center = Offset(w / 2f, h / 2f)
                drawCircle(color = color, radius = radius, center = center, style = stroke)
                drawLine(color, center, Offset(w / 2f, h * 0.27f), strokeWidth, StrokeCap.Round)
                drawLine(color, center, Offset(w * 0.68f, h * 0.56f), strokeWidth, StrokeCap.Round)
            }
            HomeActionIcon.TASKS -> {
                val radius = (minOf(w, h) - pad * 2f) / 2f
                drawCircle(color = color, radius = radius, center = Offset(w / 2f, h / 2f), style = stroke)
                val path = Path().apply {
                    moveTo(w * 0.30f, h * 0.52f)
                    lineTo(w * 0.44f, h * 0.66f)
                    lineTo(w * 0.72f, h * 0.36f)
                }
                drawPath(path = path, color = color, style = stroke)
            }
            HomeActionIcon.HABITS -> {
                val cell = (minOf(w, h) - pad * 2f - 3.dp.toPx()) / 2f
                val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                val gap = 3.dp.toPx()
                drawRoundRect(color, Offset(pad, pad), Size(cell, cell), corner, style = stroke)
                drawRoundRect(color, Offset(pad + cell + gap, pad), Size(cell, cell), corner)
                drawRoundRect(color, Offset(pad, pad + cell + gap), Size(cell, cell), corner)
                drawRoundRect(color, Offset(pad + cell + gap, pad + cell + gap), Size(cell, cell), corner, style = stroke)
            }
            HomeActionIcon.GOALS -> {
                val center = Offset(w / 2f, h / 2f)
                val outer = (minOf(w, h) - pad * 2f) / 2f
                drawCircle(color = color, radius = outer, center = center, style = stroke)
                drawCircle(color = color, radius = outer * 0.52f, center = center, style = stroke)
                drawCircle(color = color, radius = strokeWidth * 0.9f, center = center)
            }
            HomeActionIcon.BODY -> {
                val path = Path().apply {
                    moveTo(w * 0.10f, h * 0.54f)
                    lineTo(w * 0.29f, h * 0.54f)
                    lineTo(w * 0.41f, h * 0.22f)
                    lineTo(w * 0.57f, h * 0.80f)
                    lineTo(w * 0.70f, h * 0.44f)
                    lineTo(w * 0.78f, h * 0.54f)
                    lineTo(w * 0.90f, h * 0.54f)
                }
                drawPath(path = path, color = color, style = stroke)
            }
            HomeActionIcon.MONEY -> {
                val top = h * 0.22f
                val boxH = h * 0.56f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(pad, top),
                    size = Size(w - pad * 2f, boxH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = stroke,
                )
                drawLine(
                    color = color,
                    start = Offset(pad, h * 0.42f),
                    end = Offset(w - pad, h * 0.42f),
                    strokeWidth = strokeWidth,
                )
                drawCircle(
                    color = color,
                    radius = strokeWidth * 0.85f,
                    center = Offset(w * 0.70f, h * 0.60f),
                )
            }
            HomeActionIcon.PROJECTS -> {
                val path = Path().apply {
                    moveTo(pad, h * 0.28f)
                    lineTo(w * 0.40f, h * 0.28f)
                    lineTo(w * 0.50f, h * 0.39f)
                    lineTo(w - pad, h * 0.39f)
                    lineTo(w - pad, h * 0.78f)
                    lineTo(pad, h * 0.78f)
                    close()
                }
                drawPath(path = path, color = color, style = stroke)
            }
            HomeActionIcon.SETTINGS -> {
                val ys = floatArrayOf(h * 0.25f, h * 0.50f, h * 0.75f)
                val knobXs = floatArrayOf(w * 0.64f, w * 0.34f, w * 0.58f)
                val knobR = 2.2.dp.toPx()
                ys.forEachIndexed { idx, y ->
                    val kx = knobXs[idx]
                    drawLine(color, Offset(pad, y), Offset(kx - knobR, y), strokeWidth, StrokeCap.Round)
                    drawLine(color, Offset(kx + knobR, y), Offset(w - pad, y), strokeWidth, StrokeCap.Round)
                    drawCircle(color = color, radius = knobR, center = Offset(kx, y), style = stroke)
                }
            }
        }
    }
}
