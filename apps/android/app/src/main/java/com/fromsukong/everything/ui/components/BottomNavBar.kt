package com.fromsukong.everything.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun BottomNavBar(
    activeDestination: AppDestination,
    pinnedSlot1: AppDestination,
    pinnedSlot2: AppDestination,
    appsSheetOpen: Boolean,
    onNavigate: (AppDestination) -> Unit,
    onOpenCapture: () -> Unit,
    onOpenApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val appsActive = appsSheetOpen ||
        (activeDestination != AppDestination.TODAY &&
            activeDestination != pinnedSlot1 &&
            activeDestination != pinnedSlot2)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.bg)
            .navigationBarsPadding(),
    ) {
        HairlineDivider(modifier = Modifier.align(Alignment.TopCenter))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            NavTextTab(
                label = AppDestination.TODAY.label,
                selected = !appsSheetOpen && activeDestination == AppDestination.TODAY,
                onClick = { onNavigate(AppDestination.TODAY) },
                modifier = Modifier.weight(1f),
            )
            NavTextTab(
                label = pinnedSlot1.label,
                selected = !appsSheetOpen && activeDestination == pinnedSlot1,
                onClick = { onNavigate(pinnedSlot1) },
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                AddSquareButton(onClick = onOpenCapture)
            }
            NavTextTab(
                label = pinnedSlot2.label,
                selected = !appsSheetOpen && activeDestination == pinnedSlot2,
                onClick = { onNavigate(pinnedSlot2) },
                modifier = Modifier.weight(1f),
            )
            NavTextTab(
                label = "Apps",
                selected = appsActive,
                onClick = onOpenApps,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NavTextTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) colors.accentSoft else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) colors.accent else colors.muted,
                maxLines = 1,
                softWrap = false,
            )
        }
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
