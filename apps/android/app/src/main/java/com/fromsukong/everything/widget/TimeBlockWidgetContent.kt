package com.fromsukong.everything.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.semantics.testTag
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import com.fromsukong.everything.ui.DarkEverythingColors
import com.fromsukong.everything.ui.LightEverythingColors

internal object WidgetTestTags {
    const val ROOT = "time_block_widget_root"
    const val HEADLINE = "time_block_widget_headline"
    const val ADD_BUTTON = "time_block_widget_add"
    fun nextRow(index: Int): String = "time_block_widget_next_$index"
}

private val WidgetBg: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.sheet,
    night = DarkEverythingColors.sheet,
)
private val WidgetInk: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.ink,
    night = DarkEverythingColors.ink,
)
private val WidgetMuted: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.muted,
    night = DarkEverythingColors.muted,
)
private val WidgetLine: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.line,
    night = DarkEverythingColors.line,
)
private val WidgetAccent: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.accent,
    night = DarkEverythingColors.accent,
)
private val WidgetAccentSoft: GlanceColorProvider = ColorProvider(
    day = LightEverythingColors.accentSoft,
    night = DarkEverythingColors.accentSoft,
)

private fun barColorProvider(colorArgb: Int?): GlanceColorProvider =
    if (colorArgb != null) GlanceColorProvider(Color(colorArgb)) else WidgetAccent

@Composable
internal fun TimeBlockWidgetContent(
    state: TimeBlockWidgetState,
    maxNextRows: Int,
    openTimeAction: Action? = null,
    newBlockAction: Action? = null,
) {
    val visibleNext = state.nextItems.take(maxNextRows.coerceIn(0, WIDGET_MAX_NEXT_ITEMS))
    val rootMod = GlanceModifier
        .fillMaxSize()
        .appWidgetBackground()
        .cornerRadius(16.dp)
        .background(WidgetBg)
        .padding(horizontal = 14.dp, vertical = 12.dp)
        .semantics { testTag = WidgetTestTags.ROOT }
        .let { if (openTimeAction != null) it.clickable(openTimeAction) else it }

    Column(
        modifier = rootMod,
        verticalAlignment = Alignment.Top,
    ) {
        HeadlineRow(
            headline = state.headline,
            hasRowsBelow = visibleNext.isNotEmpty(),
            newBlockAction = newBlockAction,
        )

        if (visibleNext.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(WidgetLine),
            ) {}
            Spacer(modifier = GlanceModifier.height(6.dp))
            visibleNext.forEachIndexed { index, row ->
                NextItemRow(row = row, index = index)
            }
        }
    }
}

@Composable
private fun HeadlineRow(
    headline: WidgetHeadline,
    hasRowsBelow: Boolean,
    newBlockAction: Action?,
) {
    val headlineColor = when (headline) {
        is WidgetHeadline.Active, is WidgetHeadline.FreeUntil -> WidgetInk
        WidgetHeadline.NothingLeftToday, WidgetHeadline.EmptyDay -> WidgetMuted
    }
    val headlineWeight = if (headline is WidgetHeadline.Active) FontWeight.Bold else FontWeight.Medium
    val maxLines = if (hasRowsBelow) 1 else 2

    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (headline is WidgetHeadline.Active) {
            Box(
                modifier = GlanceModifier
                    .width(4.dp)
                    .height(26.dp)
                    .cornerRadius(2.dp)
                    .background(barColorProvider(headline.colorArgb)),
            ) {}
            Spacer(modifier = GlanceModifier.width(10.dp))
        }
        Text(
            text = headline.text,
            style = TextStyle(
                color = headlineColor,
                fontSize = 15.sp,
                fontWeight = headlineWeight,
            ),
            maxLines = maxLines,
            modifier = GlanceModifier
                .defaultWeight()
                .semantics { testTag = WidgetTestTags.HEADLINE },
        )
        Spacer(modifier = GlanceModifier.width(8.dp))
        val addMod = GlanceModifier
            .size(32.dp)
            .cornerRadius(16.dp)
            .background(WidgetAccentSoft)
            .semantics {
                testTag = WidgetTestTags.ADD_BUTTON
                contentDescription = "New time block"
            }
            .let { if (newBlockAction != null) it.clickable(newBlockAction) else it }
        Box(
            modifier = addMod,
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "+",
                style = TextStyle(
                    color = WidgetAccent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NextItemRow(row: TimeBlockWidgetRow, index: Int) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .semantics { testTag = WidgetTestTags.nextRow(index) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.timeLabel,
            style = TextStyle(
                color = WidgetMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
            ),
            maxLines = 1,
            modifier = GlanceModifier.width(44.dp),
        )
        Box(
            modifier = GlanceModifier
                .width(3.dp)
                .height(14.dp)
                .cornerRadius(2.dp)
                .background(barColorProvider(row.colorArgb)),
        ) {}
        Spacer(modifier = GlanceModifier.width(8.dp))
        Text(
            text = row.title,
            style = TextStyle(
                color = WidgetInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
            ),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
    }
}
