package com.fromsukong.everything.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.habits.NfcLinkStatus
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.NfcLinkSheetState

@Composable
fun NfcLinkSheetContent(
    sheet: NfcLinkSheetState,
    onOpenNfcSettings: () -> Unit,
    onTryAgain: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Link a tag · ${sheet.habit.name}",
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            textAlign = TextAlign.Center,
        )

        when (val status = sheet.status) {
            NfcLinkStatus.Scanning -> {
                Text(
                    text = "Hold the back of your phone against the NFC tag.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "If the tag cannot be written, its built-in ID will be used instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                )
                TextButton(onClick = onDone) {
                    Text("Cancel", color = colors.muted)
                }
            }
            NfcLinkStatus.Writing -> {
                CircularProgressIndicator(
                    color = colors.accent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = "Saving to tag… keep holding still.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                )
            }
            is NfcLinkStatus.Success -> {
                CheckGlyph(color = colors.accent, modifier = Modifier.size(28.dp))
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onDone,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Done")
                }
            }
            is NfcLinkStatus.Error -> {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.warn,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(2.dp))
                if (status.openNfcSettings) {
                    Button(
                        onClick = onOpenNfcSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Open NFC settings")
                    }
                    TextButton(onClick = onTryAgain) {
                        Text("Check again", color = colors.accent)
                    }
                } else {
                    Button(
                        onClick = onTryAgain,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Try again")
                    }
                }
                TextButton(onClick = onDone) {
                    Text("Close", color = colors.muted)
                }
            }
        }
    }
}
