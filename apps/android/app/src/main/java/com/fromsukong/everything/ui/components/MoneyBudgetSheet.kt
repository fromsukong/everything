package com.fromsukong.everything.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun MoneyBudgetSheetContent(
    spaceLabel: String,
    currentBudgetSatang: Long?,
    isSaving: Boolean,
    errorMessage: String?,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var rawAmount by remember(currentBudgetSatang) {
        mutableStateOf(
            currentBudgetSatang?.takeIf { it > 0L }?.let { satang ->
                val baht = satang / 100L
                val rem = satang % 100L
                if (rem == 0L) baht.toString() else "$baht.${rem.toString().padStart(2, '0')}"
            }.orEmpty(),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = "Monthly budget",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = spaceLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = rawAmount,
            onValueChange = { rawAmount = it },
            label = { Text("Amount (Baht)") },
            placeholder = { Text("e.g. 25000") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.line,
                focusedTextColor = colors.ink,
                unfocusedTextColor = colors.ink,
                focusedLabelColor = colors.accent,
                unfocusedLabelColor = colors.muted,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Enter 0 to remove the budget.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = { onSave(rawAmount) },
            enabled = !isSaving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (isSaving) "Saving…" else "Save budget")
        }
        if (currentBudgetSatang != null && currentBudgetSatang > 0L) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onRemove,
                enabled = !isSaving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Remove budget", color = colors.warn)
            }
        }
    }
}
