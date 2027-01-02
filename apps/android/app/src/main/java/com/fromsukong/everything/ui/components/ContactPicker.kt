package com.fromsukong.everything.ui.components

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.money.oweErrorMessage
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.figureTextStyle
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * Launches Android's system contact picker via ACTION_PICK without requiring READ_CONTACTS.
 * Reads only the selected contact's display name and never logs it.
 */
@Composable
fun rememberPhoneContactNamePicker(
    onNamePicked: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val name = runCatching {
            val projection = arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
        if (!name.isNullOrBlank()) {
            onNamePicked(name)
        }
    }
    return {
        val intent = Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)
        runCatching { launcher.launch(intent) }
    }
}

@Composable
fun ContactPickerDialog(
    title: String = "Choose person",
    contacts: List<ContactDto>,
    excludedIds: Set<String> = emptySet(),
    showBalances: Boolean = true,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto>,
    onSelect: (ContactDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val scope = rememberCoroutineScope()
    var newName by remember { mutableStateOf("") }
    var draftId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submitName(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || creating) {
            if (trimmed.isEmpty()) error = "Enter a name."
            return
        }
        val existing = contacts.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        if (existing != null) {
            onSelect(existing)
            return
        }
        creating = true
        error = null
        scope.launch {
            val res = onCreateContact(trimmed, draftId)
            creating = false
            res.onSuccess { created ->
                draftId = UUID.randomUUID().toString()
                newName = ""
                onSelect(created)
            }.onFailure { err ->
                newName = trimmed
                error = err.message?.takeIf { err is IllegalArgumentException } ?: oweErrorMessage(err)
            }
        }
    }

    val launchPhonePicker = rememberPhoneContactNamePicker { pickedName ->
        submitName(pickedName)
    }

    val visibleContacts = remember(contacts, excludedIds) {
        contacts.filterNot { it.id in excludedIds }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheet,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (visibleContacts.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        visibleContacts.forEach { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !creating) { onSelect(contact) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (showBalances && contact.balanceSatang != 0L) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val balanceText = formatContactBalanceStatus(contact.balanceSatang)
                                    Text(
                                        text = balanceText,
                                        style = figureTextStyle(balanceText, MaterialTheme.typography.bodySmall),
                                        color = if (contact.balanceSatang > 0L) colors.accent else colors.warn,
                                        maxLines = 1,
                                    )
                                }
                            }
                            HairlineDivider()
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text(
                    text = "NEW PERSON",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = {
                            newName = it
                            error = null
                        },
                        placeholder = { Text("Name") },
                        singleLine = true,
                        enabled = !creating,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.line,
                            focusedTextColor = colors.ink,
                            unfocusedTextColor = colors.ink,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { submitName(newName) },
                        enabled = !creating,
                    ) {
                        Text(
                            text = if (creating) "…" else "Add",
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                TextButton(
                    onClick = launchPhonePicker,
                    enabled = !creating,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(text = "From phone", color = colors.accent)
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = colors.muted)
            }
        },
    )
}
