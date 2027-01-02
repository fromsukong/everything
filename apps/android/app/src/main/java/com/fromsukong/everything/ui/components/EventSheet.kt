package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.EventPersonDto
import com.fromsukong.everything.calendar.EventRemoveKind
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.buildEventRemoveConfirmationCopy
import com.fromsukong.everything.calendar.canRemoveCalendarEvent
import com.fromsukong.everything.calendar.formatEventDateTimeRange
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.ui.EventSheetState
import com.fromsukong.everything.ui.EverythingThemeTokens

@Composable
fun EventSheetContent(
    sheet: EventSheetState,
    onOpenInCalendarApp: () -> Unit,
    onRequestRemove: () -> Unit,
    onScopeChange: (EventRemoveScope) -> Unit,
    onCancelRemove: () -> Unit,
    onConfirmRemove: () -> Unit,
    showPeopleRow: Boolean = false,
    people: List<EventPersonDto> = emptyList(),
    contacts: List<ContactDto> = emptyList(),
    peopleSaving: Boolean = false,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto> = { _, _ ->
        Result.failure(IllegalStateException("Not available"))
    },
    onAddPerson: (ContactDto) -> Unit = {},
    onRemovePerson: (contactId: String) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val event = sheet.event
    val calendarName = event.calendarName.ifBlank { sheet.calendar?.displayName ?: "Calendar" }
    val canRemove = canRemoveCalendarEvent(sheet.calendar)
    val details = sheet.removalDetails
    val isConfirming = details != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (isConfirming) "REMOVE EVENT" else "EVENT",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )

        Text(
            text = event.title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        Text(
            text = formatEventDateTimeRange(event, BangkokZone),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SpaceDot(color = Color(event.color), size = 9.dp)
            Text(
                text = calendarName,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (details != null) {
            Spacer(modifier = Modifier.height(2.dp))
            if (details.kind == EventRemoveKind.REPEATING || details.kind == EventRemoveKind.MODIFIED_OCCURRENCE) {
                EventRemoveScopeToggle(
                    scope = sheet.removeScope,
                    onSelect = onScopeChange,
                )
            }
            val copy = buildEventRemoveConfirmationCopy(details, sheet.removeScope)
            Text(
                text = copy.message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
            )
            copy.guestWarning?.let { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.warn,
                )
            }
            copy.outlookHint?.let { hint ->
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }
        } else {
            sheet.writePermissionDeniedMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                )
            }
            if (!canRemove) {
                Text(
                    text = "Read-only calendar",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }
            if (showPeopleRow) {
                Spacer(modifier = Modifier.height(2.dp))
                EventPeopleRow(
                    people = people,
                    contacts = contacts,
                    saving = peopleSaving,
                    onCreateContact = onCreateContact,
                    onAddPerson = onAddPerson,
                    onRemovePerson = onRemovePerson,
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (details != null) {
                val copy = buildEventRemoveConfirmationCopy(details, sheet.removeScope)
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.muted,
                    modifier = Modifier
                        .clickable(enabled = !sheet.isRemoving, onClick = onCancelRemove)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
                Text(
                    text = copy.confirmLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (sheet.isRemoving) colors.muted else colors.warn,
                    modifier = Modifier
                        .clickable(enabled = !sheet.isRemoving, onClick = onConfirmRemove)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            } else {
                if (canRemove) {
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (sheet.isLoadingDetails) colors.muted else colors.warn,
                        modifier = Modifier
                            .clickable(enabled = !sheet.isLoadingDetails, onClick = onRequestRemove)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Text(
                    text = "Open in calendar app",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(onClick = onOpenInCalendarApp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun EventRemoveScopeToggle(
    scope: EventRemoveScope,
    onSelect: (EventRemoveScope) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Row(modifier = Modifier.clip(shape).border(1.dp, colors.line, shape)) {
        EventRemoveScope.entries.forEach { entry ->
            val active = scope == entry
            Box(
                modifier = Modifier
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(entry) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (active) colors.accent else colors.muted,
                )
            }
        }
    }
}
