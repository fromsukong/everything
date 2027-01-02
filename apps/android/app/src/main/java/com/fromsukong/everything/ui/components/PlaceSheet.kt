package com.fromsukong.everything.ui.components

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.places.PLACE_MAX_MAPS_URL_CHARS
import com.fromsukong.everything.places.PLACE_MAX_NAME_CHARS
import com.fromsukong.everything.places.PLACE_MAX_NOTE_CHARS
import com.fromsukong.everything.places.PLACE_MAX_RESIDENTS
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.PlaceResidentDto
import com.fromsukong.everything.places.PutPlaceRequest
import com.fromsukong.everything.places.formatCoordinates
import com.fromsukong.everything.places.isAllowedHttpUrl
import com.fromsukong.everything.places.isGoogleMapsShortLink
import com.fromsukong.everything.places.parseCoordinatesInput
import com.fromsukong.everything.places.parseGoogleMapsCoordinates
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.PlaceSheetState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceSheetContent(
    sheet: PlaceSheetState,
    contacts: List<ContactDto>,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto>,
    onSave: (PutPlaceRequest) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing

    var name by remember(sheet.id) { mutableStateOf(existing?.name.orEmpty()) }
    var mapsUrl by remember(sheet.id) { mutableStateOf(existing?.mapsUrl.orEmpty()) }
    var coordsText by remember(sheet.id) {
        mutableStateOf(formatCoordinates(existing?.lat, existing?.lng).orEmpty())
    }
    var note by remember(sheet.id) { mutableStateOf(existing?.note.orEmpty()) }
    var residents by remember(sheet.id) { mutableStateOf(existing?.residents.orEmpty()) }
    var linkHint by remember(sheet.id) { mutableStateOf<String?>(null) }
    var localError by remember(sheet.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(sheet.id) { mutableStateOf(false) }
    var showContactPicker by remember(sheet.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (existing == null) "Add place" else "Edit place",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))

        SheetTextField(
            value = name,
            onValueChange = { name = it; localError = null },
            label = "Name",
            placeholder = "Home, studio, café",
        )
        SheetTextField(
            value = mapsUrl,
            onValueChange = { next ->
                mapsUrl = next
                localError = null
                val parsed = parseGoogleMapsCoordinates(next)
                when {
                    parsed != null -> {
                        val formatted = formatCoordinates(parsed.first, parsed.second).orEmpty()
                        if (formatted.isNotEmpty()) {
                            coordsText = formatted
                            linkHint = "Coordinates filled from link."
                        }
                    }
                    isGoogleMapsShortLink(next) -> {
                        linkHint = "Short links aren't expanded. Paste coordinates if needed."
                    }
                    else -> linkHint = null
                }
            },
            label = "Google Maps link",
            placeholder = "https://www.google.com/maps/...",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        if (!linkHint.isNullOrBlank()) {
            Text(
                text = linkHint.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
        SheetTextField(
            value = coordsText,
            onValueChange = { coordsText = it; localError = null },
            label = "Coordinates (lat, lng)",
            placeholder = "13.756331, 100.501765",
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "WHO LIVES THERE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            residents.forEach { resident ->
                val chipShape = RoundedCornerShape(999.dp)
                Row(
                    modifier = Modifier
                        .clip(chipShape)
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.35f), chipShape)
                        .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = resident.name,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.accent,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable(enabled = !sheet.saving) {
                                residents = residents.filterNot { it.contactId == resident.contactId }
                            }
                            .padding(horizontal = 4.dp),
                    )
                }
            }
            if (residents.size < PLACE_MAX_RESIDENTS) {
                val addShape = RoundedCornerShape(999.dp)
                Box(
                    modifier = Modifier
                        .clip(addShape)
                        .background(Color.Transparent)
                        .border(1.dp, colors.line, addShape)
                        .clickable(enabled = !sheet.saving) { showContactPicker = true }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "+ Add",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.muted,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        SheetTextField(
            value = note,
            onValueChange = { note = it; localError = null },
            label = "Note (optional)",
            placeholder = "Gate code, parking, landmark",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
        )

        val err = localError ?: sheet.error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                val result = buildPutPlaceRequest(
                    existing = existing,
                    name = name,
                    mapsUrl = mapsUrl,
                    coordsText = coordsText,
                    note = note,
                    residents = residents,
                )
                result.onSuccess(onSave).onFailure { localError = it.message }
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else "Save place")
        }

        if (existing != null) {
            Spacer(modifier = Modifier.height(6.dp))
            if (!confirmDelete) {
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !sheet.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete place", color = colors.danger)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmDelete = false },
                        enabled = !sheet.saving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel", color = colors.muted)
                    }
                    Button(
                        onClick = onDelete,
                        enabled = !sheet.saving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.danger,
                            contentColor = colors.sheet,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Confirm delete")
                    }
                }
            }
        }
    }

    if (showContactPicker) {
        val excluded = residents.mapTo(HashSet()) { it.contactId }
        ContactPickerDialog(
            title = "Who lives here",
            contacts = contacts,
            excludedIds = excluded,
            showBalances = false,
            onCreateContact = onCreateContact,
            onSelect = { contact ->
                showContactPicker = false
                if (residents.none { it.contactId == contact.id }) {
                    residents = residents + PlaceResidentDto(contactId = contact.id, name = contact.name)
                }
            },
            onDismiss = { showContactPicker = false },
        )
    }
}

internal fun buildPutPlaceRequest(
    existing: PlaceDto?,
    name: String,
    mapsUrl: String,
    coordsText: String,
    note: String,
    residents: List<PlaceResidentDto>,
): Result<PutPlaceRequest> {
    val cleanName = name.trim()
    if (cleanName.isEmpty() || cleanName.length > PLACE_MAX_NAME_CHARS) {
        return Result.failure(IllegalArgumentException("Enter a place name."))
    }
    val cleanUrl = mapsUrl.trim()
    if (cleanUrl.isNotEmpty() && (cleanUrl.length > PLACE_MAX_MAPS_URL_CHARS || !isAllowedHttpUrl(cleanUrl))) {
        return Result.failure(IllegalArgumentException("Maps link must start with http:// or https://."))
    }
    val cleanCoords = coordsText.trim()
    val parsedCoords = if (cleanCoords.isEmpty()) {
        null
    } else {
        parseCoordinatesInput(cleanCoords)
            ?: return Result.failure(IllegalArgumentException("Enter coordinates as \"lat, lng\"."))
    }
    val cleanNote = note.trim()
    if (cleanNote.length > PLACE_MAX_NOTE_CHARS) {
        return Result.failure(IllegalArgumentException("Note is too long."))
    }

    val mapsUrlPatch = diffTextField(existing?.mapsUrl, cleanUrl)
    val notePatch = diffTextField(existing?.note, cleanNote)

    val existingFormatted = formatCoordinates(existing?.lat, existing?.lng).orEmpty()
    val latPatch: TriState<Double>
    val lngPatch: TriState<Double>
    when {
        parsedCoords == null && existing?.lat == null && existing?.lng == null -> {
            latPatch = TriState.Absent
            lngPatch = TriState.Absent
        }
        parsedCoords == null -> {
            latPatch = TriState.Clear
            lngPatch = TriState.Clear
        }
        existing != null && formatCoordinates(parsedCoords.first, parsedCoords.second) == existingFormatted -> {
            latPatch = TriState.Absent
            lngPatch = TriState.Absent
        }
        else -> {
            latPatch = TriState.Value(parsedCoords.first)
            lngPatch = TriState.Value(parsedCoords.second)
        }
    }

    val existingIds = existing?.residents?.map { it.contactId }?.distinct().orEmpty()
    val newIds = residents.map { it.contactId }.distinct()
    val contactIdsPatch = when {
        existing == null && newIds.isEmpty() -> TriState.Absent
        existing != null && newIds == existingIds -> TriState.Absent
        newIds.isEmpty() -> TriState.Clear
        else -> TriState.Value(newIds)
    }

    return Result.success(
        PutPlaceRequest(
            name = cleanName,
            mapsUrl = mapsUrlPatch,
            lat = latPatch,
            lng = lngPatch,
            note = notePatch,
            contactIds = contactIdsPatch,
        ),
    )
}

private fun diffTextField(oldRaw: String?, newClean: String): TriState<String> {
    val oldClean = oldRaw?.trim().orEmpty()
    return when {
        oldClean == newClean -> TriState.Absent
        newClean.isEmpty() -> TriState.Clear
        else -> TriState.Value(newClean)
    }
}
