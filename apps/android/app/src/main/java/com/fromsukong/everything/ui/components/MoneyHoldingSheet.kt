package com.fromsukong.everything.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.HoldingInput
import com.fromsukong.everything.money.defaultHoldingAsOf
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.HoldingSheetState
import java.time.LocalDate

@Composable
fun MoneyHoldingSheetContent(
    sheet: HoldingSheetState,
    today: LocalDate,
    onSave: (HoldingInput) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing
    var asset by remember(sheet.id) { mutableStateOf(existing?.asset.orEmpty()) }
    var place by remember(sheet.id) { mutableStateOf(existing?.place.orEmpty()) }
    var quantity by remember(sheet.id) { mutableStateOf(existing?.quantity.orEmpty()) }
    var typedAsOf by remember(sheet.id) { mutableStateOf<String?>(null) }
    var confirmRemove by remember(sheet.id) { mutableStateOf(false) }
    val asOf = typedAsOf ?: defaultHoldingAsOf(existing, quantity, today)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (existing == null) "New holding" else "Edit holding",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))
        HoldingField(
            value = asset,
            onValueChange = { asset = it },
            label = "Asset",
            placeholder = "THB, BTC, ETH",
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        )
        HoldingField(
            value = place,
            onValueChange = { place = it },
            label = "Where it is",
            placeholder = "Bank, wallet, drawer",
        )
        HoldingField(
            value = quantity,
            onValueChange = { quantity = it },
            label = "Quantity",
            placeholder = "0",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        DateSelectorField(
            label = "As of",
            selectedIso = asOf,
            today = today,
            optional = false,
            onSelect = { picked ->
                if (picked != null) typedAsOf = picked
            },
        )
        if (asOf != today.toString()) {
            TextButton(onClick = { typedAsOf = today.toString() }) {
                Text("Use today", color = colors.accent)
            }
        }

        sheet.error?.let {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = colors.warn)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = { onSave(HoldingInput(asset, place, quantity, asOf)) },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else "Save holding")
        }
        if (existing != null) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = { if (confirmRemove) onRemove() else confirmRemove = true },
                enabled = !sheet.saving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(if (confirmRemove) "Tap again to remove" else "Remove holding", color = colors.warn)
            }
        }
    }
}

@Composable
private fun HoldingField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = EverythingThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = keyboard,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.line,
            focusedTextColor = colors.ink,
            unfocusedTextColor = colors.ink,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}
