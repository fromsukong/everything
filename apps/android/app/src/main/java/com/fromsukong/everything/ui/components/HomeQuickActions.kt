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
import androidx.compose.ui.geometry.Offset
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
    HEALTH,
    PURPOSE,
    PEACE_OF_MIND,
    RELATIONSHIP,
}

data class HomeQuickAction(
    val id: String,
    val label: String,
    val icon: HomeActionIcon,
    val target: HomeTarget,
)

/**
 * Single source of truth for the four life pillars shown on Home (2x2 order):
 * top row: Health, Purpose; bottom row: Peace of mind, Relationship.
 */
val HomeQuickActions: List<HomeQuickAction> = listOf(
    HomeQuickAction("health", "Health", HomeActionIcon.HEALTH, HomeTarget.Route(NavRoute.Body)),
    HomeQuickAction("purpose", "Purpose", HomeActionIcon.PURPOSE, HomeTarget.Route(NavRoute.Goals)),
    HomeQuickAction("peace_of_mind", "Peace of mind", HomeActionIcon.PEACE_OF_MIND, HomeTarget.Route(NavRoute.PeaceOfMind)),
    HomeQuickAction("relationship", "Relationship", HomeActionIcon.RELATIONSHIP, HomeTarget.Route(NavRoute.Contacts)),
)

/**
 * Resolves the distinct tinted tile palette for each pillar using the existing quick action tokens.
 */
fun paletteForHomeAction(icon: HomeActionIcon, colors: EverythingColors): QuickActionPalette =
    when (icon) {
        HomeActionIcon.HEALTH -> colors.quickHabits
        HomeActionIcon.PURPOSE -> colors.quickGoals
        HomeActionIcon.PEACE_OF_MIND -> colors.quickProjects
        HomeActionIcon.RELATIONSHIP -> colors.quickContacts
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
            HomeActionIcon.HEALTH -> {
                val pulse = Path().apply {
                    moveTo(pad, h * 0.54f)
                    lineTo(w * 0.28f, h * 0.54f)
                    lineTo(w * 0.40f, h * 0.26f)
                    lineTo(w * 0.56f, h * 0.74f)
                    lineTo(w * 0.68f, h * 0.46f)
                    lineTo(w * 0.76f, h * 0.54f)
                    lineTo(w - pad, h * 0.54f)
                }
                drawPath(path = pulse, color = color, style = stroke)
            }
            HomeActionIcon.PURPOSE -> {
                val center = Offset(w / 2f, h / 2f)
                val outer = (minOf(w, h) - pad * 2f) / 2f
                drawCircle(color = color, radius = outer, center = center, style = stroke)
                drawCircle(color = color, radius = outer * 0.52f, center = center, style = stroke)
                drawCircle(color = color, radius = strokeWidth * 0.9f, center = center)
            }
            HomeActionIcon.PEACE_OF_MIND -> {
                val wave1 = Path().apply {
                    moveTo(w * 0.14f, h * 0.40f)
                    quadraticTo(w * 0.32f, h * 0.24f, w * 0.50f, h * 0.40f)
                    quadraticTo(w * 0.68f, h * 0.56f, w * 0.86f, h * 0.40f)
                }
                val wave2 = Path().apply {
                    moveTo(w * 0.14f, h * 0.64f)
                    quadraticTo(w * 0.32f, h * 0.48f, w * 0.50f, h * 0.64f)
                    quadraticTo(w * 0.68f, h * 0.80f, w * 0.86f, h * 0.64f)
                }
                drawPath(path = wave1, color = color, style = stroke)
                drawPath(path = wave2, color = color, style = stroke)
            }
            HomeActionIcon.RELATIONSHIP -> {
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
