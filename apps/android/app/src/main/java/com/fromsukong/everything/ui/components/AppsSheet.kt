package com.fromsukong.everything.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun SheetOverlayFrame(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(onClick = onDismiss)
            .statusBarsPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(colors.sheet)
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            SheetGrabHandle()
            content()
        }
    }
}

@Composable
fun AppsSheetContent(
    activeDestination: AppDestination,
    pinnedSlot1: AppDestination,
    pinnedSlot2: AppDestination,
    onSelectApp: (AppDestination) -> Unit,
    onPinToSlot: (slotIndex: Int, destination: AppDestination) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var pinCandidate by remember { mutableStateOf<AppDestination?>(null) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = "PINNED",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            listOf(pinnedSlot1, pinnedSlot2).forEachIndexed { idx, app ->
                AppRow(
                    app = app,
                    selected = activeDestination == app,
                    trailingLabel = "Slot ${idx + 1}",
                    onClick = { onSelectApp(app) },
                    onLongClick = { pinCandidate = app },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "ALL",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            AppDestination.entries.forEach { app ->
                val slotTag = when (app) {
                    AppDestination.TODAY -> "Fixed"
                    pinnedSlot1 -> "Pinned · 1"
                    pinnedSlot2 -> "Pinned · 2"
                    else -> null
                }
                AppRow(
                    app = app,
                    selected = activeDestination == app,
                    trailingLabel = slotTag,
                    onClick = { onSelectApp(app) },
                    onLongClick = if (app == AppDestination.TODAY) null else {
                        { pinCandidate = app }
                    },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }

            Text(
                text = "Long-press an app to change the two pinned slots.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        val candidate = pinCandidate
        if (candidate != null) {
            HairlineDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bg)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Pin ${candidate.label} to", style = MaterialTheme.typography.labelLarge, color = colors.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PinSlotPill("Left (${pinnedSlot1.label})") {
                        onPinToSlot(0, candidate)
                        pinCandidate = null
                    }
                    PinSlotPill("Right (${pinnedSlot2.label})") {
                        onPinToSlot(1, candidate)
                        pinCandidate = null
                    }
                }
            }
        }

        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Settings", style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            Text("Server · Calendars", style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(
    app: AppDestination,
    selected: Boolean,
    trailingLabel: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = app.label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.accent else colors.ink,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!trailingLabel.isNullOrBlank()) {
                Text(trailingLabel, style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
            if (selected) {
                CheckGlyph(color = colors.accent)
            }
        }
    }
}

@Composable
private fun PinSlotPill(
    label: String,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.accentSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.accent)
    }
}
