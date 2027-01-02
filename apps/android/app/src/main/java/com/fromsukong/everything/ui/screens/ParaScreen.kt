package com.fromsukong.everything.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.periods.computeProjectPeriodSummary
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceInitialBadge
import androidx.compose.ui.graphics.toArgb

private val ParaTypeOrder = listOf(
    "project" to "Projects",
    "area" to "Areas",
    "resource" to "Resources",
    "archive" to "Archive",
)

@Composable
fun ParaScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onEditParaItem: ((ParaItemDto) -> Unit)? = null,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val bgArgb = colors.bg.toArgb()
    val groups = ParaTypeOrder.mapNotNull { (typeKey, label) ->
        val matching = state.paraItems.filter { it.type.equals(typeKey, ignoreCase = true) }
        if (matching.isEmpty()) null else label to matching
    }

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_projects",
        header = {
            HeaderBar(
                leadingText = "PARA",
                selectedSpace = state.effectiveSpace,
                selectedProject = state.selectedProject,
                onOpenSpaces = onOpenSpaces,
                onBack = onBack,
            )
        },
    ) {
        if (groups.isEmpty()) {
            Text(
                text = "No PARA items synced yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            groups.forEach { (sectionLabel, items) ->
                SectionHeader(title = sectionLabel)
                items.forEach { item ->
                    val isProject = item.type.equals("project", ignoreCase = true)
                    val isArea = item.type.equals("area", ignoreCase = true)
                    val isEditable = (isProject || isArea) && onEditParaItem != null
                    val rawAccent = paraAccentArgbFor(item)
                    val accentColor = Color(
                        if (colors.isDark) ensureContrast(rawAccent, bgArgb, minRatio = 4.5) else rawAccent,
                    )
                    val thumbnailBytes = if (item.hasImage) state.paraThumbnails[item.id] else null
                    val thumbnailBitmap = remember(thumbnailBytes) {
                        thumbnailBytes?.let { bytes ->
                            runCatching {
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                    }
                    val period = if (isProject) {
                        computeProjectPeriodSummary(item.startDate, item.targetDate, today)
                    } else {
                        null
                    }
                    val rowModifier = if (isEditable) {
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onEditParaItem?.invoke(item) }
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Row(
                        modifier = rowModifier.padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(if (period != null) 44.dp else 28.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(accentColor),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (thumbnailBitmap != null) {
                                    Image(
                                        bitmap = thumbnailBitmap,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(7.dp)),
                                    )
                                } else {
                                    SpaceInitialBadge(
                                        label = item.title,
                                        color = accentColor,
                                        size = 28.dp,
                                    )
                                }
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!item.status.equals("active", ignoreCase = true)) {
                                    Text(
                                        text = item.status.lowercase(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.muted,
                                    )
                                } else if (period?.daysLeftLabel != null) {
                                    Text(
                                        text = period.daysLeftLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (period.overdue) colors.warn else colors.muted,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (period != null) {
                                Column(
                                    modifier = Modifier.padding(start = 40.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = period.rangeLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!item.status.equals("active", ignoreCase = true) && period.daysLeftLabel != null) {
                                            Text(
                                                text = period.daysLeftLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (period.overdue) colors.warn else colors.muted,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (period.elapsedFraction != null) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(colors.line),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(period.elapsedFraction)
                                                    .fillMaxHeight()
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (period.overdue) colors.warn else accentColor),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HairlineDivider()
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
