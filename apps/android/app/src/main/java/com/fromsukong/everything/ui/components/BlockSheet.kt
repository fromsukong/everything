package com.fromsukong.everything.ui.components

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRepeat
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.calendar.defaultEventCalendarId
import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.clampLengthMinutes
import com.fromsukong.everything.domain.isQuickLengthPreset
import com.fromsukong.everything.domain.parseBkkDateTime
import com.fromsukong.everything.domain.parseBlockRepeatRule
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.domain.stepLengthMinutes
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.ui.BlockSheetMode
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SheetTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockSheetContent(
    sheet: BlockSheetState,
    openTasks: List<TaskDto>,
    paraChoices: List<ParaItemDto>,
    today: LocalDate,
    onSave: (BlockEditScope, BlockDraft) -> Unit,
    onRemove: (BlockEditScope) -> Unit,
    writableCalendars: List<DeviceCalendarInfo> = emptyList(),
    rememberedCalendarId: Long? = null,
    onModeSelect: (BlockSheetMode) -> Unit = {},
    onCreateEvent: (NewCalendarEventDraft) -> Unit = {},
    contacts: List<ContactDto> = emptyList(),
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto> = { _, _ ->
        Result.failure(IllegalStateException("Not available"))
    },
    places: List<PlaceDto> = emptyList(),
    placesSupported: Boolean = true,
    onOpenInMaps: (String) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing
    val isEditing = existing != null
    val isEventMode = !isEditing && sheet.mode == BlockSheetMode.EVENT
    val isRepeatingExisting = existing != null && parseBlockRepeatRule(existing.repeat) != null
    val hasSeriesStart = !existing?.seriesStartIso.isNullOrBlank()

    val draftKey = sheet.initialDraft
    val initialDuration = clampLengthMinutes(draftKey.durationMinutes)
    val initialOffStepMinute = remember(existing?.id, draftKey) {
        (initialDuration % 60).takeIf { it % 5 != 0 }
    }
    var scope by remember(existing?.id, existing?.date) { mutableStateOf(BlockEditScope.THIS_DAY) }
    var title by remember(existing?.id, draftKey) { mutableStateOf(draftKey.title) }
    var taskId by remember(existing?.id, draftKey) { mutableStateOf(draftKey.taskId) }
    var paraItemId by remember(existing?.id, draftKey) { mutableStateOf(draftKey.paraItemId) }
    var date by remember(existing?.id, draftKey) { mutableStateOf(draftKey.date) }
    var startTime by remember(existing?.id, draftKey) { mutableStateOf(draftKey.startTime) }
    var durationMinutes by remember(existing?.id, draftKey) { mutableIntStateOf(initialDuration) }
    var customLengthExpanded by remember(existing?.id, draftKey) {
        mutableStateOf(!isQuickLengthPreset(initialDuration))
    }
    var showStartPicker by remember { mutableStateOf(false) }
    var repeat by remember(existing?.id, draftKey) { mutableStateOf(parseBlockRepeatRule(draftKey.repeat)) }
    val initialRepeatUntil = remember(existing?.id, draftKey) {
        (draftKey.repeatUntil as? TriState.Value)?.value?.trim()?.takeIf { it.length >= 10 }?.take(10)
            ?: existing?.repeatUntil?.trim()?.takeIf { it.length >= 10 }?.take(10)
    }
    var repeatUntil by remember(existing?.id, draftKey) { mutableStateOf(initialRepeatUntil) }
    var showRepeatEndPicker by remember { mutableStateOf(false) }
    val initialPlaceId = remember(existing?.id, draftKey) {
        (draftKey.placeId as? TriState.Value)?.value?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.place?.id?.trim()?.takeIf { it.isNotEmpty() }
    }
    var selectedPlaceId by remember(existing?.id, draftKey) { mutableStateOf(initialPlaceId) }
    var selectedCalendarId by remember(existing?.id, draftKey, writableCalendars, rememberedCalendarId) {
        mutableStateOf(defaultEventCalendarId(writableCalendars, rememberedCalendarId))
    }
    var showTaskPicker by remember { mutableStateOf(false) }
    var showRemoveChoice by remember(existing?.id, existing?.date) { mutableStateOf(false) }
    var contactIds by remember(existing?.id, draftKey) {
        mutableStateOf(draftKey.contactIds.ifEmpty { existing?.people?.map { it.contactId }.orEmpty() })
    }
    var addedContactNames by remember(existing?.id, draftKey) { mutableStateOf(emptyMap<String, String>()) }
    val blockPeople = contactIds.map { contactId ->
        val name = contacts.firstOrNull { it.id == contactId }?.name
            ?: addedContactNames[contactId]
            ?: existing?.people?.firstOrNull { it.contactId == contactId }?.name
            ?: ""
        BlockPersonDto(contactId = contactId, name = name)
    }

    val isEveryTimeEdit = !isEventMode && isRepeatingExisting && scope == BlockEditScope.EVERY_TIME
    val isThisDayEdit = !isEventMode && isRepeatingExisting && scope == BlockEditScope.THIS_DAY
    val canEditTime = isEventMode || !isEveryTimeEdit || hasSeriesStart
    val effectiveSeriesStartDate = remember(existing, date, repeat, isEveryTimeEdit) {
        if (isEveryTimeEdit && repeat == parseBlockRepeatRule(existing?.repeat)) {
            existing?.seriesStartIso?.takeIf { it.isNotBlank() }?.let(::parseBkkDateTime)?.toLocalDate() ?: date
        } else {
            date
        }
    }
    val parsedRepeatUntil = parseIsoDateOrNull(repeatUntil)
    val repeatEndInvalid = !isEventMode && !isThisDayEdit && repeat != null &&
        parsedRepeatUntil != null && parsedRepeatUntil.isBefore(effectiveSeriesStartDate)
    val canSave = title.trim().isNotEmpty() && (!isEventMode || selectedCalendarId != null) && !repeatEndInvalid

    val openStartPicker: () -> Unit = {
        showStartPicker = true
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = when {
                    isEditing -> "EDIT BLOCK"
                    isEventMode -> "NEW EVENT"
                    else -> "NEW BLOCK"
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )

            if (!isEditing) {
                BlockModeToggle(mode = sheet.mode, onSelect = onModeSelect)
                sheet.writePermissionDeniedMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                }
            }

            if (isRepeatingExisting) {
                BlockScopeToggle(scope = scope, onSelect = { scope = it })
            }

            BasicTextField(
                value = title,
                onValueChange = { title = it },
                textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (title.isEmpty()) {
                            Text(
                                text = if (isEventMode) "Event title" else "What are you blocking time for?",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.muted,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.fillMaxWidth().sheetTextInput(),
            )

            if (!isEventMode && openTasks.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TaskMetaChip(
                        label = if (taskId != null) "Task linked" else "Pick task",
                        active = taskId != null || showTaskPicker,
                        showChevron = true,
                        onClick = { showTaskPicker = !showTaskPicker },
                    )
                    if (taskId != null) {
                        Text(
                            text = "Unlink",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                            modifier = Modifier.clickable { taskId = null },
                        )
                    }
                }
                if (showTaskPicker) {
                    BlockTaskPickerList(
                        openTasks = openTasks,
                        selectedTaskId = taskId,
                        onPick = { picked ->
                            title = picked.title
                            taskId = picked.id
                            paraItemId = picked.paraItemId
                            showTaskPicker = false
                        },
                    )
                }
            }

            if (!isEventMode) {
                BlockWithPeopleRow(
                    people = blockPeople,
                    contacts = contacts,
                    onCreateContact = onCreateContact,
                    onAddPerson = { contact ->
                        if (contact.id !in contactIds) {
                            contactIds = contactIds + contact.id
                            addedContactNames = addedContactNames + (contact.id to contact.name)
                        }
                    },
                    onRemovePerson = { contactId ->
                        contactIds = contactIds.filterNot { it == contactId }
                        addedContactNames = addedContactNames - contactId
                    },
                )
            }

            if (!isEventMode && (placesSupported || places.isNotEmpty() || existing?.place != null)) {
                BlockPlaceRow(
                    places = places,
                    selectedPlaceId = selectedPlaceId,
                    fallbackPlace = existing?.place,
                    onSelectPlace = { selectedPlaceId = it },
                    onOpenInMaps = onOpenInMaps,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isEveryTimeEdit) {
                    DateChipPicker(
                        prefix = "Date",
                        selectedIso = date.toString(),
                        today = today,
                        onSelect = { raw ->
                            raw?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }?.let { nextDate ->
                                date = nextDate
                                val curUntil = parseIsoDateOrNull(repeatUntil)
                                if (curUntil != null && curUntil.isBefore(nextDate)) {
                                    repeatUntil = nextDate.toString()
                                }
                            }
                        },
                    )
                }
                if (canEditTime) {
                    TaskMetaChip(
                        label = startTime.format(SheetTimeFmt),
                        active = true,
                        onClick = openStartPicker,
                    )
                }
                if (isEventMode) {
                    CalendarChipPicker(
                        calendars = writableCalendars,
                        selectedCalendarId = selectedCalendarId,
                        onSelect = { selectedCalendarId = it },
                    )
                } else {
                    BlockParaChipPicker(
                        paraChoices = paraChoices,
                        selectedParaId = paraItemId,
                        onSelect = { paraItemId = it },
                    )
                }
            }

            if (isEventMode && writableCalendars.isEmpty()) {
                Text(
                    text = "No writable calendar in this space.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }

            if (canEditTime) {
                BlockLengthSection(
                    date = date,
                    startTime = startTime,
                    durationMinutes = durationMinutes,
                    customExpanded = customLengthExpanded,
                    preservedOffStepMinute = initialOffStepMinute,
                    onSelectPreset = { preset ->
                        durationMinutes = clampLengthMinutes(preset)
                        customLengthExpanded = false
                    },
                    onToggleCustom = {
                        customLengthExpanded = !customLengthExpanded
                    },
                    onDurationChange = { next ->
                        durationMinutes = clampLengthMinutes(next)
                    },
                    onStep = { delta ->
                        durationMinutes = stepLengthMinutes(durationMinutes, delta)
                    },
                )
            } else {
                Text(
                    text = "Time edits are unavailable for this series (missing series start).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }

            if (!isThisDayEdit) {
                BlockRepeatRow(
                    selected = repeat,
                    onSelect = { next ->
                        repeat = next
                        if (next == null) {
                            repeatUntil = null
                        }
                    },
                )
                if (!isEventMode && repeat != null) {
                    BlockRepeatEndsRow(
                        repeatUntilIso = repeatUntil,
                        minDate = effectiveSeriesStartDate,
                        onSelectNever = { repeatUntil = null },
                        onPickDate = { showRepeatEndPicker = true },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HairlineDivider()
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isEditing) {
                Text(
                    text = "Remove",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.warn,
                    modifier = Modifier
                        .clickable {
                            if (isRepeatingExisting) {
                                showRemoveChoice = true
                            } else {
                                onRemove(scope)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }
            Text(
                text = "Save",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (canSave) colors.accent else colors.muted,
                modifier = Modifier
                    .clickable(enabled = canSave) {
                        val finalDuration = clampLengthMinutes(durationMinutes)
                        if (isEventMode) {
                            val calId = selectedCalendarId ?: return@clickable
                            onCreateEvent(
                                NewCalendarEventDraft(
                                    title = title.trim(),
                                    date = date,
                                    startTime = startTime,
                                    durationMinutes = finalDuration,
                                    repeat = EventRepeat.fromWireValue(repeat),
                                    calendarId = calId,
                                ),
                            )
                        } else {
                            val effectiveRepeat = if (isThisDayEdit) null else repeat
                            val currentRepeatUntil = repeatUntil
                            val currentPlaceId = selectedPlaceId
                            val repeatUntilPatch: TriState<String> = when {
                                isThisDayEdit -> TriState.Absent
                                effectiveRepeat == null -> {
                                    if (initialRepeatUntil != null) TriState.Clear else TriState.Absent
                                }
                                currentRepeatUntil == initialRepeatUntil -> TriState.Absent
                                currentRepeatUntil == null -> TriState.Clear
                                else -> TriState.Value(currentRepeatUntil)
                            }
                            val placeIdPatch: TriState<String> = when {
                                currentPlaceId == initialPlaceId -> TriState.Absent
                                currentPlaceId == null -> TriState.Clear
                                else -> TriState.Value(currentPlaceId)
                            }
                            onSave(
                                scope,
                                BlockDraft(
                                    title = title.trim(),
                                    taskId = taskId,
                                    paraItemId = paraItemId,
                                    date = date,
                                    startTime = startTime,
                                    durationMinutes = finalDuration,
                                    repeat = effectiveRepeat,
                                    contactIds = contactIds,
                                    repeatUntil = repeatUntilPatch,
                                    placeId = placeIdPatch,
                                ),
                            )
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    if (showStartPicker) {
        Time24WheelDialog(
            title = "Start time",
            initialTime = startTime,
            onDismiss = { showStartPicker = false },
            onConfirm = { picked ->
                startTime = picked
                showStartPicker = false
            },
        )
    }

    if (showRepeatEndPicker) {
        val currentUntil = parseIsoDateOrNull(repeatUntil)
        val initialPick = if (currentUntil != null && !currentUntil.isBefore(effectiveSeriesStartDate)) {
            currentUntil
        } else {
            effectiveSeriesStartDate.plusDays(7)
        }
        MondayFirstDatePickerDialog(
            initialDate = initialPick,
            minDate = effectiveSeriesStartDate,
            onDismiss = { showRepeatEndPicker = false },
            onConfirm = { picked ->
                repeatUntil = picked.toString()
                showRepeatEndPicker = false
            },
            onClear = if (repeatUntil != null) {
                {
                    repeatUntil = null
                    showRepeatEndPicker = false
                }
            } else {
                null
            },
        )
    }

    if (showRemoveChoice) {
        AlertDialog(
            onDismissRequest = { showRemoveChoice = false },
            containerColor = colors.sheet,
            titleContentColor = colors.ink,
            title = {
                Text(
                    text = "Remove repeating block?",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
            },
            text = {
                Text(
                    text = "Choose which days to remove.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Only this day",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable {
                                showRemoveChoice = false
                                onRemove(BlockEditScope.THIS_DAY)
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                    Text(
                        text = "All days",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.warn,
                        modifier = Modifier
                            .clickable {
                                showRemoveChoice = false
                                onRemove(BlockEditScope.EVERY_TIME)
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            },
            dismissButton = {
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.muted,
                    modifier = Modifier
                        .clickable { showRemoveChoice = false }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            },
        )
    }
}
