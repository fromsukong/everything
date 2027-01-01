package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CaptureTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.US)

@Composable
fun MoneyScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onChooseApps: () -> Unit,
    onImportStatement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val watchingCount = state.moneyApps.count { it.enabled }
    val headline = when {
        !state.moneyAccessGranted -> "Notification access is off"
        watchingCount == 1 -> "Watching 1 app"
        watchingCount > 1 -> "Watching $watchingCount apps"
        state.moneyApps.none { it.suggested } -> "No bank apps found"
        else -> "Not watching any app"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        HeaderBar(
            leadingText = "Money",
            selectedSpace = state.selectedSpace,
            onOpenSpaces = onOpenSpaces,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = headline,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (!state.moneyAccessGranted) {
            QuietActionRow(
                label = "Allow notification access",
                action = "Open",
                onClick = onOpenNotificationAccessSettings,
            )
        }
        QuietActionRow(
            label = "Choose apps",
            action = "Choose",
            onClick = onChooseApps,
        )
        QuietActionRow(
            label = "Import statement",
            action = "Import",
            onClick = onImportStatement,
        )

        SectionHeader(title = "CAPTURED")
        MoneyStatRow(label = "Notifications", value = state.moneySummary?.notificationCount?.toString() ?: "—")
        MoneyStatRow(label = "Statements", value = state.moneySummary?.statementCount?.toString() ?: "—")
        MoneyStatRow(label = "Last capture", value = formatLastCapture(state.moneySummary))
        MoneyStatRow(label = "Pending upload", value = state.pendingOutboxCount.toString())

        Text(
            text = "Totals appear after statements are parsed.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun MoneyStatRow(label: String, value: String) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
        )
    }
    HairlineDivider()
}

internal fun formatLastCapture(summary: MoneySummaryDto?): String {
    val latest = listOfNotNull(summary?.lastNotificationAt, summary?.lastStatementAt)
        .mapNotNull { runCatching { Instant.parse(it.trim()) }.getOrNull() }
        .maxOrNull()
        ?: return "—"
    return CaptureTimeFormatter.format(latest.atZone(BangkokZone))
}
