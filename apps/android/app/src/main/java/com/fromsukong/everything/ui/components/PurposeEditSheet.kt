package com.fromsukong.everything.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.profile.PROFILE_MAX_PURPOSE_CHARS
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.buildPurposePatch
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun PurposeEditSheetContent(
    profile: ProfileViewDto?,
    saving: Boolean,
    error: String?,
    onSave: (PutProfileRequest) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var draft by remember(profile?.purpose) { mutableStateOf(profile?.purpose.orEmpty()) }
    var localError by remember { mutableStateOf<String?>(null) }
    val charCount = draft.replace("\r\n", "\n").trim().length

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = "Life purpose",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "A few lines on what matters most to you.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(10.dp))

        SheetTextField(
            value = draft,
            onValueChange = {
                draft = it
                localError = null
            },
            label = "Purpose",
            placeholder = "Write a few lines…",
            singleLine = false,
            minLines = 3,
            maxLines = 8,
        )

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$charCount / $PROFILE_MAX_PURPOSE_CHARS",
                style = MaterialTheme.typography.labelSmall,
                color = if (charCount > PROFILE_MAX_PURPOSE_CHARS) colors.danger else colors.muted,
            )
        }

        val err = localError ?: error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = {
                val normalized = draft.replace("\r\n", "\n").trim()
                if (normalized.length > PROFILE_MAX_PURPOSE_CHARS) {
                    localError = "Keep it under $PROFILE_MAX_PURPOSE_CHARS characters."
                } else {
                    onSave(buildPurposePatch(profile, draft))
                }
            },
            enabled = !saving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (saving) "Saving…" else "Save purpose")
        }
    }
}
