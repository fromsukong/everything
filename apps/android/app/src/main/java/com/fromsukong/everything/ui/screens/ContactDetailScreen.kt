package com.fromsukong.everything.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.formatDisplayDateOrNull
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.formatBirthdayCountdown
import com.fromsukong.everything.money.formatBirthdayDisplay
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.money.formatContactHistoryMeta
import com.fromsukong.everything.money.formatContactHistoryTitle
import com.fromsukong.everything.money.formatLastMetFigure
import com.fromsukong.everything.money.formatTogetherMinutes
import com.fromsukong.everything.ui.ContactDetailUiState
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.BackButton
import com.fromsukong.everything.ui.components.ContactAvatar
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.ModalDialog
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactDetailScreen(
    contact: ContactDto?,
    detail: ContactDetailUiState?,
    today: LocalDate,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onLoadDetail: (Boolean) -> Unit,
    onLogMeeting: (String?) -> Unit,
    onFetchPhoto: () -> Unit,
    onPickPhoto: (ContactDto, Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onRecordCashPayment: () -> Unit,
    onTheyPaidForMe: () -> Unit,
    photoCache: ContactPhotoCache? = null,
    photoCacheEpoch: Long = 0L,
    photoSupported: Boolean = true,
    photoUploading: Boolean = false,
    photoError: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    var showMeetingDialog by remember(contact?.id) { mutableStateOf(false) }
    var meetingNote by remember(contact?.id) { mutableStateOf("") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val current = contact
        if (uri != null && current != null) onPickPhoto(current, uri)
    }
    val launchPhotoPicker: () -> Unit = {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    LaunchedEffect(contact?.id) {
        if (contact != null) {
            onLoadDetail(false)
            onFetchPhoto()
        }
    }

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_contact_detail",
        header = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bg)
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(onClick = onBack)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Contact",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                if (contact != null) {
                    Text(
                        text = "Edit",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onEdit)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            }
        },
    ) {
        if (contact == null) {
            Text(
                text = "Contact not found",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ContactAvatar(
                    contact = contact,
                    cache = photoCache,
                    epoch = photoCacheEpoch,
                    size = 112.dp,
                    modifier = if (photoSupported && !photoUploading) {
                        Modifier.clip(RoundedCornerShape(999.dp)).clickable(role = Role.Button, onClick = launchPhotoPicker)
                    } else {
                        Modifier
                    },
                    initialsStyle = MaterialTheme.typography.headlineSmall,
                )
                if (photoSupported) {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (photoUploading) {
                        Text(
                            text = "Saving photo\u2026",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (contact.hasPhoto) "Change photo" else "Add photo",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button, onClick = launchPhotoPicker)
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                            if (contact.hasPhoto) {
                                Text(
                                    text = "Remove photo",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.muted,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button, onClick = onRemovePhoto)
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                photoError?.takeIf { it.isNotBlank() }?.let { err ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = contact.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                )
                formatBirthdayCountdown(contact.birthday, today)?.let { countdown ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.accentSoft)
                            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = countdown,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            val together = formatTogetherMinutes(contact.minutesTogether90d)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FigureCell(
                    label = "Last met",
                    value = formatLastMetFigure(contact.lastMetOn, today),
                    modifier = Modifier.weight(1f),
                )
                if (together != null) {
                    FigureCell(
                        label = "Together, 90 days",
                        value = together,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val aboutRows = buildList {
                contact.relationship?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Relationship" to it) }
                contact.howMet?.trim()?.takeIf { it.isNotEmpty() }?.let { add("How we met" to it) }
                contact.firstMetOn?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                    add("First met" to (formatDisplayDateOrNull(raw) ?: raw))
                }
                contact.birthday?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                    add("Birthday" to (formatBirthdayDisplay(raw) ?: raw))
                }
            }
            if (aboutRows.isNotEmpty()) {
                SectionHeader(title = "About")
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    aboutRows.forEachIndexed { index, (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                                modifier = Modifier.width(104.dp),
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (index != aboutRows.lastIndex) HairlineDivider()
                    }
                }
            }

            val note = contact.note?.trim()?.takeIf { it.isNotEmpty() }
            if (note != null) {
                SectionHeader(title = "Notes")
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }

            SectionHeader(title = "Money")
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(
                    text = formatContactBalanceStatus(contact.balanceSatang),
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        contact.balanceSatang > 0L -> colors.success
                        contact.balanceSatang < 0L -> colors.danger
                        else -> colors.muted
                    },
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DetailActionChip(label = "Record cash payment", onClick = onRecordCashPayment)
                    DetailActionChip(label = "They paid for me", onClick = onTheyPaidForMe)
                }
            }

            if (detail?.meetingsSupported != false) {
                Spacer(modifier = Modifier.height(14.dp))
                val savingMeeting = detail?.savingMeeting == true
                Button(
                    onClick = { showMeetingDialog = true },
                    enabled = !savingMeeting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                ) {
                    Text(
                        text = if (savingMeeting) "Saving\u2026" else "We met today",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                detail?.meetingError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }

            val entries = detail?.history.orEmpty()
            val historySupported = detail?.historySupported != false
            val historyError = detail?.historyError?.takeIf { historySupported && it.isNotBlank() }
            val showHistory = historySupported && (
                entries.isNotEmpty() ||
                    historyError != null ||
                    detail?.historyLoading == true
                )
            if (showHistory) {
                SectionHeader(title = "History")
                if (historyError != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = historyError,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warn,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Retry",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onLoadDetail(true) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                if (entries.isEmpty() && detail?.historyLoading == true && historyError == null) {
                    Text(
                        text = "Loading\u2026",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                } else {
                    entries.forEach { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = formatContactHistoryTitle(entry),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = formatContactHistoryMeta(entry),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HairlineDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showMeetingDialog && contact != null) {
        ModalDialog(
            onDismissRequest = { if (detail?.savingMeeting != true) showMeetingDialog = false },
            title = {
                Text(
                    text = "Log meeting",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
            },
            text = {
                OutlinedTextField(
                    value = meetingNote,
                    onValueChange = { meetingNote = it },
                    label = { Text("Note (optional)") },
                    singleLine = false,
                    minLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.line,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                        focusedLabelColor = colors.accent,
                        unfocusedLabelColor = colors.muted,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("meeting_note_field"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val note = meetingNote.trim().takeIf { it.isNotEmpty() }
                        meetingNote = ""
                        showMeetingDialog = false
                        onLogMeeting(note)
                    },
                    enabled = detail?.savingMeeting != true,
                ) {
                    Text("Save", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMeetingDialog = false }) {
                    Text("Cancel", color = colors.muted)
                }
            },
        )
    }
}

@Composable
private fun FigureCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.muted,
            maxLines = 2,
        )
        Text(
            text = value,
            style = figureTextStyle(value, MaterialTheme.typography.headlineSmall),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailActionChip(
    label: String,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.35f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.accent,
            maxLines = 1,
        )
    }
}
