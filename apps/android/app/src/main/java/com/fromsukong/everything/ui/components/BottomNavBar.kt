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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.NavRoute

@Composable
fun BottomNavBar(
    activeRoot: NavRoute,
    onHome: () -> Unit,
    onTime: () -> Unit,
    onAdd: () -> Unit,
    onMoney: () -> Unit,
    onAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val isHome = activeRoot == NavRoute.Home
    val isTime = activeRoot == NavRoute.Time
    val isMoney = activeRoot == NavRoute.Money
    val isAccount = activeRoot == NavRoute.Account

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
                .padding(horizontal = 4.dp),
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

            BottomNavTab(
                label = "Time",
                isSelected = isTime,
                onClick = onTime,
                modifier = Modifier.weight(1f),
            ) { tint ->
                TimeNavGlyph(color = tint, filled = isTime)
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                AddSquareButton(
                    onClick = onAdd,
                    contentDescriptionText = "Quick capture",
                    modifier = Modifier
                        .size(width = 50.dp, height = 40.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            }

            BottomNavTab(
                label = "Money",
                isSelected = isMoney,
                onClick = onMoney,
                modifier = Modifier.weight(1f),
            ) { tint ->
                MoneyNavGlyph(color = tint, filled = isMoney)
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
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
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
private fun TimeNavGlyph(
    color: Color,
    filled: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(21.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.85.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val center = Offset(w * 0.50f, h * 0.50f)
        val radius = w * 0.36f
        if (filled) {
            drawCircle(color = color.copy(alpha = 0.16f), radius = radius, center = center)
        }
        drawCircle(color = color, radius = radius, center = center, style = stroke)
        val hands = Path().apply {
            moveTo(w * 0.50f, h * 0.30f)
            lineTo(w * 0.50f, h * 0.52f)
            lineTo(w * 0.66f, h * 0.60f)
        }
        drawPath(path = hands, color = color, style = stroke)
    }
}

@Composable
private fun MoneyNavGlyph(
    color: Color,
    filled: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(21.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.85.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val topLeft = Offset(w * 0.14f, h * 0.24f)
        val rectSize = Size(w * 0.72f, h * 0.52f)
        val corner = CornerRadius(w * 0.12f, w * 0.12f)
        if (filled) {
            drawRoundRect(color = color.copy(alpha = 0.16f), topLeft = topLeft, size = rectSize, cornerRadius = corner)
        }
        drawRoundRect(color = color, topLeft = topLeft, size = rectSize, cornerRadius = corner, style = stroke)
        drawLine(
            color = color,
            start = Offset(w * 0.14f, h * 0.42f),
            end = Offset(w * 0.86f, h * 0.42f),
            strokeWidth = strokeWidth,
        )
        drawCircle(
            color = color,
            radius = w * 0.06f,
            center = Offset(w * 0.68f, h * 0.59f),
        )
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
