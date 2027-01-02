package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun BottomNavBar(
    activeDestination: AppDestination,
    onHome: () -> Unit,
    onAdd: () -> Unit,
    onAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val isHome = activeDestination == AppDestination.TODAY
    val isAccount = activeDestination == AppDestination.ACCOUNT

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.sheet)
            .navigationBarsPadding(),
    ) {
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BottomNavTab(
                label = "Home",
                isSelected = isHome,
                onClick = onHome,
                modifier = Modifier.weight(1f),
            ) { tint ->
                HomeNavGlyph(color = tint, filled = isHome)
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                AddSquareButton(
                    onClick = onAdd,
                    contentDescriptionText = "Quick capture",
                    modifier = Modifier
                        .size(width = 56.dp, height = 42.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
            }

            BottomNavTab(
                label = "Account",
                isSelected = isAccount,
                onClick = onAccount,
                modifier = Modifier.weight(1f),
            ) { tint ->
                AccountNavGlyph(color = tint, filled = isAccount)
            }
        }
    }
}

@Composable
private fun BottomNavTab(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val tint = if (isSelected) colors.accent else colors.muted
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .height(56.dp)
            .semantics {
                selected = isSelected
                contentDescription = label
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        icon(tint)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun HomeNavGlyph(
    color: Color,
    filled: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(21.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.85.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val house = Path().apply {
            moveTo(w * 0.14f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.48f)
            lineTo(w * 0.86f, h * 0.86f)
            lineTo(w * 0.60f, h * 0.86f)
            lineTo(w * 0.60f, h * 0.60f)
            lineTo(w * 0.40f, h * 0.60f)
            lineTo(w * 0.40f, h * 0.86f)
            lineTo(w * 0.14f, h * 0.86f)
            close()
        }
        if (filled) {
            drawPath(path = house, color = color.copy(alpha = 0.16f))
        }
        drawPath(path = house, color = color, style = stroke)
    }
}

@Composable
private fun AccountNavGlyph(
    color: Color,
    filled: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(21.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.85.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val headCenter = Offset(w * 0.50f, h * 0.34f)
        val headRadius = w * 0.18f
        val body = Path().apply {
            moveTo(w * 0.18f, h * 0.84f)
            quadraticTo(w * 0.22f, h * 0.58f, w * 0.50f, h * 0.58f)
            quadraticTo(w * 0.78f, h * 0.58f, w * 0.82f, h * 0.84f)
        }
        if (filled) {
            drawCircle(color = color.copy(alpha = 0.16f), radius = headRadius, center = headCenter)
            val fillBody = Path().apply {
                addPath(body)
                close()
            }
            drawPath(path = fillBody, color = color.copy(alpha = 0.16f))
        }
        drawCircle(color = color, radius = headRadius, center = headCenter, style = stroke)
        drawPath(path = body, color = color, style = stroke)
    }
}
