package com.fromsukong.everything.habits

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.CheckGlyph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Translucent confirmation overlay launched when tapping a linked `everything://nfc/<id>` tag.
 * Validates the URI strictly, records the activity event even when background tracking is off,
 * displays `<habit name> done`, and closes itself without opening the main app.
 */
class NfcTapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tagId = extractTagId(intent)
        if (tagId == null) {
            finish()
            return
        }

        var message by mutableStateOf<String?>(null)
        lifecycleScope.launch {
            val outcome = NfcTapRecorder.recordTagTap(applicationContext, tagId)
            if (!outcome.accepted) {
                finish()
                return@launch
            }
            message = outcome.message
        }

        setContent {
            EverythingTheme {
                val colors = EverythingThemeTokens.colors
                val shown = message
                LaunchedEffect(shown) {
                    if (shown != null) {
                        delay(AUTO_DISMISS_MS)
                        finish()
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { finish() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (shown != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.sheet)
                                .border(1.dp, colors.line, RoundedCornerShape(16.dp))
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CheckGlyph(color = colors.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = shown,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun extractTagId(intent: Intent?): String? {
        if (intent == null) return null
        val action = intent.action
        if (action != NfcAdapter.ACTION_NDEF_DISCOVERED && action != Intent.ACTION_VIEW) {
            return null
        }
        return parseNfcUri(intent.data?.toString())
    }

    companion object {
        private const val AUTO_DISMISS_MS = 1_500L
    }
}
