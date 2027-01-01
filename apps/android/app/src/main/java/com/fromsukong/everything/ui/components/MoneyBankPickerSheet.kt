package com.fromsukong.everything.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun MoneyBankAppsSheetContent(
    apps: List<BankAppEntry>,
    onToggle: (String, Boolean) -> Unit,
    onDone: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val suggested = apps.filter { it.suggested }
    val others = apps.filterNot { it.suggested }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "CHOOSE APPS",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Text(
            text = "Suggested bank apps are watched by default.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))

        if (apps.isEmpty()) {
            Text(
                text = "No launchable apps found.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (suggested.isNotEmpty()) {
                    PickerSectionLabel("SUGGESTED BANK APPS")
                    suggested.forEach { app ->
                        BankAppCheckRow(app = app, onToggle = onToggle)
                    }
                }
                if (others.isNotEmpty()) {
                    PickerSectionLabel("OTHER APPS")
                    others.forEach { app ->
                        BankAppCheckRow(app = app, onToggle = onToggle)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Done",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .clickable(onClick = onDone)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PickerSectionLabel(title: String) {
    val colors = EverythingThemeTokens.colors
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        color = colors.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun BankAppCheckRow(app: BankAppEntry, onToggle: (String, Boolean) -> Unit) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(app.packageName, !app.enabled) }
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = app.enabled,
            onCheckedChange = { onToggle(app.packageName, it) },
            colors = CheckboxDefaults.colors(
                checkedColor = colors.accent,
                uncheckedColor = colors.muted,
                checkmarkColor = colors.bg,
            ),
        )
        Text(
            text = app.label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
}
