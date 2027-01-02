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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.GROCERY_TASK_TITLE
import com.fromsukong.everything.domain.findDateToken
import com.fromsukong.everything.domain.formatRelativeDateLabel
import com.fromsukong.everything.domain.parseChecklistDraft
import com.fromsukong.everything.domain.parseQuickCaptureDate
import com.fromsukong.everything.domain.parseSharedGroceryText
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.NewTaskInput
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickCaptureSheetContent(
    initialText: String,
    kind: CaptureKind,
    selectedParaItemId: String?,
    paraChoices: List<ParaItemDto>,
    today: LocalDate,
    onKindChange: (CaptureKind) -> Unit,
    onParaItemChange: (String?) -> Unit,
    onSubmitTask: (NewTaskInput) -> Boolean,
    onSubmitWeight: (rawWeight: String) -> Boolean,
    shared: Boolean = false,
    groceryListTitle: String = GROCERY_TASK_TITLE,
    error: String? = null,
    onSubmitGrocery: (List<String>) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    var draft by remember(initialText) { mutableStateOf(initialText) }
    var showParaMenu by remember { mutableStateOf(false) }
    var plannedDate by remember { mutableStateOf<String?>(null) }
    var plannedTime by remember { mutableStateOf<String?>(null) }
    var dueDate by remember { mutableStateOf<String?>(null) }
    var repeat by remember { mutableStateOf<String?>(null) }
    var notify by remember { mutableStateOf(true) }
    var groceryDraft by remember(initialText) {
        mutableStateOf(parseSharedGroceryText(initialText).joinToString("\n"))
    }

    val selectedParaItem = selectedParaItemId?.let { id -> paraChoices.firstOrNull { it.id == id } }
    val parsedChecklist = remember(draft, kind) {
        if (kind == CaptureKind.TASK) parseChecklistDraft(draft) else null
    }
    val parsedPreviewTitle = remember(parsedChecklist, today) {
        parsedChecklist?.let { parseQuickCaptureDate(it.title, today) }
    }
    val dateTransformation = remember(today, kind, colors.accent, colors.accentSoft) {
        if (kind == CaptureKind.TASK) {
            DateHighlightTransformation(
                today = today,
                highlightBg = colors.accentSoft,
                highlightFg = colors.accent,
            )
        } else {
            VisualTransformation.None
        }
    }

    val submit: () -> Unit = {
        val ok = when (kind) {
            // The sheet closes once the items are queued; until then the list stays as typed.
            CaptureKind.GROCERY -> {
                onSubmitGrocery(groceryDraft.lines())
                false
            }
            CaptureKind.TASK -> onSubmitTask(
                NewTaskInput(
                    rawText = draft,
                    paraItemId = selectedParaItemId,
                    plannedDate = plannedDate,
                    plannedTime = plannedTime,
                    dueDate = dueDate,
                    repeat = repeat,
                    notify = notify,
                ),
            )
            CaptureKind.WEIGHT -> onSubmitWeight(draft)
        }
        if (ok) {
            draft = ""
            plannedDate = null
            plannedTime = null
            dueDate = null
            repeat = null
            notify = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            if (kind == CaptureKind.GROCERY) {
                GroceryListEditor(
                    draft = groceryDraft,
                    onDraftChange = { groceryDraft = it },
                    listTitle = groceryListTitle,
                    error = error,
                )
            } else {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        color = colors.ink,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    visualTransformation = dateTransformation,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (kind == CaptureKind.WEIGHT) KeyboardType.Decimal else KeyboardType.Text,
                        imeAction = if (kind == CaptureKind.WEIGHT) ImeAction.Done else ImeAction.Default,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (kind == CaptureKind.WEIGHT) submit()
                        },
                    ),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (draft.isEmpty()) {
                                Text(
                                    text = if (kind == CaptureKind.TASK) {
                                        "Add a task… (or name: a, b, c)"
                                    } else {
                                        "Weight in kg (e.g. 71.8)"
                                    },
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        color = colors.muted,
                                        fontSize = 20.sp,
                                        lineHeight = 28.sp,
                                    ),
                                )
                            }
                            innerTextField()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .sheetTextInput(),
                )

                if (parsedChecklist != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bg)
                            .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = parsedPreviewTitle?.cleanTitle?.ifBlank { parsedChecklist.title } ?: parsedChecklist.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val previewSuffix = parsedPreviewTitle?.dueDate?.let { " · ${formatRelativeDateLabel(it, today)}" }.orEmpty()
                            Text(
                                text = "${parsedChecklist.items.size} items$previewSuffix",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accent,
                            )
                        }
                        parsedChecklist.items.forEach { item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .border(1.2.dp, colors.muted, CircleShape),
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val options = if (shared) {
                listOf(CaptureKind.TASK, CaptureKind.GROCERY)
            } else {
                listOf(CaptureKind.TASK, CaptureKind.WEIGHT)
            }
            options.forEach { option ->
                val active = option == kind
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (active) colors.accentSoft else Color.Transparent)
                        .then(
                            if (active) Modifier else Modifier.border(1.dp, colors.line, shape),
                        )
                        .clickable { onKindChange(option) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) colors.accent else colors.ink,
                    )
                }
            }
        }

        if (kind == CaptureKind.TASK) {
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box {
                    TaskMetaChip(
                        label = selectedParaItem?.title ?: "Project or area",
                        active = selectedParaItem != null,
                        showChevron = true,
                        leading = {
                            SpaceDot(
                                color = selectedParaItem?.let { Color(paraAccentArgbFor(it)) } ?: colors.muted,
                                size = 8.dp,
                            )
                        },
                        onClick = { showParaMenu = true },
                    )
                    DropdownMenu(
                        expanded = showParaMenu,
                        onDismissRequest = { showParaMenu = false },
                        containerColor = colors.sheet,
                    ) {
                        DropdownMenuItem(
                            text = { Text("None", color = colors.ink) },
                            onClick = {
                                onParaItemChange(null)
                                showParaMenu = false
                            },
                        )
                        paraChoices.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SpaceDot(color = Color(paraAccentArgbFor(item)), size = 8.dp)
                                        Text(item.title, color = colors.ink)
                                    }
                                },
                                onClick = {
                                    onParaItemChange(item.id)
                                    showParaMenu = false
                                },
                            )
                        }
                    }
                }

                DateChipPicker(
                    prefix = "Plan",
                    selectedIso = plannedDate,
                    today = today,
                    onSelect = { picked ->
                        plannedDate = picked
                        if (picked == null) repeat = null
                    },
                )

                DateChipPicker(
                    prefix = "Deadline",
                    selectedIso = dueDate,
                    today = today,
                    onSelect = { dueDate = it },
                )

                TimeChipPicker(
                    selectedTime = plannedTime,
                    onSelect = { plannedTime = it },
                )

                RepeatChipPicker(
                    selectedRepeat = repeat,
                    onSelect = { picked ->
                        repeat = picked
                        if (picked != null && plannedDate == null) {
                            plannedDate = today.toString()
                        }
                    },
                )

                TaskMetaChip(
                    label = "No alert",
                    active = !notify,
                    onClick = { notify = !notify },
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            AddSquareButton(
                onClick = submit,
                isUpArrow = true,
                enabled = if (kind == CaptureKind.GROCERY) groceryDraft.isNotBlank() else draft.isNotBlank(),
                contentDescriptionText = "Save capture",
            )
        }
    }
}

class DateHighlightTransformation(
    private val today: LocalDate,
    private val highlightBg: Color,
    private val highlightFg: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val titleEnd = parseChecklistDraft(raw)?.let { raw.indexOf(':') } ?: raw.length
        val match = findDateToken(raw.substring(0, titleEnd), today)
            ?: return TransformedText(text, OffsetMapping.Identity)

        val builder = AnnotatedString.Builder(text)
        builder.addStyle(
            style = SpanStyle(
                color = highlightFg,
                background = highlightBg,
            ),
            start = match.startIndex,
            end = match.endIndexExclusive,
        )
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}
