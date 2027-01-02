package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingColors
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.QuickActionPalette

sealed interface HomeTarget {
    data class Route(val route: NavRoute) : HomeTarget
}

enum class HomeActionIcon {
    HABITS,
    GOALS,
    PROJECTS,
    CONTACTS,
}

data class HomeQuickAction(
    val id: String,
    val label: String,
    val icon: HomeActionIcon,
    val target: HomeTarget,
)

/**
 * Single source of truth for the four quick-action shortcuts shown on Home.
 */
val HomeQuickActions: List<HomeQuickAction> = listOf(
    HomeQuickAction("habits", "Habits", HomeActionIcon.HABITS, HomeTarget.Route(NavRoute.Habits)),
    HomeQuickAction("goals", "Goals", HomeActionIcon.GOALS, HomeTarget.Route(NavRoute.Goals)),
    HomeQuickAction("projects", "Projects", HomeActionIcon.PROJECTS, HomeTarget.Route(NavRoute.Projects)),
    HomeQuickAction("contacts", "Contacts", HomeActionIcon.CONTACTS, HomeTarget.Route(NavRoute.Contacts)),
)

/**
 * Resolves the distinct tinted tile palette for each Home quick action.
 * These four colours are a deliberate Home-only exception to the single-accent rule.
 */
fun paletteForHomeAction(icon: HomeActionIcon, colors: EverythingColors): QuickActionPalette =
    when (icon) {
        HomeActionIcon.HABITS -> colors.quickHabits
        HomeActionIcon.GOALS -> colors.quickGoals
        HomeActionIcon.PROJECTS -> colors.quickProjects
        HomeActionIcon.CONTACTS -> colors.quickContacts
    }

private const val QUICK_ACTION_COLUMNS = 2
const val HOME_QUICK_TILE_TAG_PREFIX = "home_quick_tile_"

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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        actions.chunked(QUICK_ACTION_COLUMNS).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
    val palette = paletteForHomeAction(action.icon, colors)
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .heightIn(min = 96.dp)
            .testTag("$HOME_QUICK_TILE_TAG_PREFIX${action.id}")
            .clip(shape)
            .background(palette.soft)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        HomeQuickActionGlyph(
            icon = action.icon,
            color = palette.icon,
            modifier = Modifier,
        )
        Text(
            text = action.label,
            style = MaterialTheme.typography.titleSmall,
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
    Canvas(modifier = modifier.size(32.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.075f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val pad = strokeWidth * 0.6f

        when (icon) {
            HomeActionIcon.HABITS -> {
                val gap = w * 0.09f
                val cell = (minOf(w, h) - pad * 2f - gap) / 2f
                val corner = CornerRadius(w * 0.08f, w * 0.08f)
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
            HomeActionIcon.CONTACTS -> {
                val mainHead = Offset(w * 0.40f, h * 0.33f)
                val mainRadius = w * 0.16f
                drawCircle(color = color, radius = mainRadius, center = mainHead, style = stroke)
                val mainBody = Path().apply {
                    moveTo(w * 0.12f, h * 0.80f)
                    quadraticTo(w * 0.16f, h * 0.56f, w * 0.40f, h * 0.56f)
                    quadraticTo(w * 0.64f, h * 0.56f, w * 0.68f, h * 0.80f)
                }
                drawPath(path = mainBody, color = color, style = stroke)
                val sideHead = Offset(w * 0.72f, h * 0.38f)
                drawCircle(color = color, radius = w * 0.11f, center = sideHead, style = stroke)
                val sideBody = Path().apply {
                    moveTo(w * 0.68f, h * 0.57f)
                    quadraticTo(w * 0.84f, h * 0.58f, w * 0.88f, h * 0.78f)
                }
                drawPath(path = sideBody, color = color, style = stroke)
            }
        }
    }
}
