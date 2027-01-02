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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import com.fromsukong.everything.domain.findDateToken
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor
import java.time.LocalDate

@Composable
fun QuickCaptureSheetContent(
    initialText: String,
    kind: CaptureKind,
    selectedSpaceId: String?,
    spaces: List<ParaItemDto>,
    today: LocalDate,
    onKindChange: (CaptureKind) -> Unit,
    onSpaceChange: (String?) -> Unit,
    onSubmitTask: (rawText: String, spaceId: String?) -> Boolean,
    onSubmitWeight: (rawWeight: String) -> Boolean,
) {
    val colors = EverythingThemeTokens.colors
    var draft by remember(initialText) { mutableStateOf(initialText) }
    var showSpaceMenu by remember { mutableStateOf(false) }

    val selectedSpace = selectedSpaceId?.let { id -> spaces.firstOrNull { it.id == id } }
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
            CaptureKind.TASK -> onSubmitTask(draft, selectedSpaceId)
            CaptureKind.WEIGHT -> onSubmitWeight(draft)
        }
        if (ok) draft = ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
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
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (draft.isEmpty()) {
                            Text(
                                text = if (kind == CaptureKind.TASK) {
                                    "Add a task…"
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
                    .padding(vertical = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureKind.entries.forEach { option ->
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

        Spacer(modifier = Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (kind == CaptureKind.TASK) {
                Box {
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .clip(shape)
                            .border(1.dp, colors.line, shape)
                            .clickable { showSpaceMenu = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SpaceDot(
                            color = selectedSpace?.let { spaceColorFor(it.id) } ?: colors.muted,
                            size = 8.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = selectedSpace?.title ?: "No space",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        ChevronDownGlyph(color = colors.ink)
                    }
                    DropdownMenu(
                        expanded = showSpaceMenu,
                        onDismissRequest = { showSpaceMenu = false },
                        containerColor = colors.sheet,
                    ) {
                        DropdownMenuItem(
                            text = { Text("No space", color = colors.ink) },
                            onClick = {
                                onSpaceChange(null)
                                showSpaceMenu = false
                            },
                        )
                        spaces.forEach { space ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SpaceDot(color = spaceColorFor(space.id), size = 8.dp)
                                        Text(space.title, color = colors.ink)
                                    }
                                },
                                onClick = {
                                    onSpaceChange(space.id)
                                    showSpaceMenu = false
                                },
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            AddSquareButton(
                onClick = submit,
                isUpArrow = true,
                enabled = draft.isNotBlank(),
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
        val match = findDateToken(text.text, today)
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
