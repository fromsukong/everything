package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.UpcomingRelaxBlock
import com.fromsukong.everything.domain.computePeaceOfMindSummary
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.domain.formatRelaxDuration
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle

@Composable
fun PeaceOfMindScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onAddRelaxBlock: (relaxAreaId: String) -> Unit,
    onBlockClick: (PlanBlockDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val summary = computePeaceOfMindSummary(
        blocks = state.blocks,
        paraItems = state.paraItems,
        now = state.nowInstant,
        zone = BangkokZone,
    )
    val relaxArea = summary.relaxArea

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_peace_of_mind",
        header = {
            HeaderBar(
                leadingText = "Peace of mind",
                onBack = onBack,
                onAdd = if (relaxArea != null) {
                    { onAddRelaxBlock(relaxArea.id) }
                } else {
                    null
                },
                addContentDescription = "Add relax block",
            )
        },
    ) {
        if (relaxArea == null) {
            Text(
                text = "Add a \"Relax\" area to track peace of mind.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            )
        } else {
            val rawAccent = paraAccentArgbFor(relaxArea)
            val accentColor = Color(
                if (colors.isDark) ensureContrast(rawAccent, colors.bg.toArgb(), minRatio = 4.5) else rawAccent,
            )
            val durationText = formatRelaxDuration(summary.relaxedMinutesThisWeek)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = durationText,
                        style = figureTextStyle(durationText, MaterialTheme.typography.headlineLarge),
                        color = colors.ink,
                    )
                    Text(
                        text = "Relaxed this week",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                    )
                }

                Button(
                    onClick = { onAddRelaxBlock(relaxArea.id) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(text = "Add relax block")
                }
            }

            HairlineDivider()

            SectionHeader(title = "UPCOMING")
            if (summary.upcomingBlocks.isEmpty()) {
                Text(
                    text = "No upcoming relax blocks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                )
                HairlineDivider()
            } else {
                summary.upcomingBlocks.forEach { item ->
                    RelaxBlockRow(
                        item = item,
                        accentColor = accentColor,
                        onClick = { onBlockClick(item.block) },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun RelaxBlockRow(
    item: UpcomingRelaxBlock,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accentColor),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.block.title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${item.dayLabel} · ${item.timeRangeLabel}",
                style = figureTextStyle(item.timeRangeLabel, MaterialTheme.typography.bodySmall),
                color = colors.muted,
                maxLines = 1,
            )
        }
    }
    HairlineDivider()
}
