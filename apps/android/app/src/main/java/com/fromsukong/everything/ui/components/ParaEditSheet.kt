package com.fromsukong.everything.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.para.ParaColorSwatches
import com.fromsukong.everything.para.normalizeHexColor
import com.fromsukong.everything.para.parseParaColorOrNull
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.ParaEditSheetState
import com.fromsukong.everything.ui.spaceColorFor
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParaEditSheetContent(
    sheet: ParaEditSheetState,
    thumbnailBytes: ByteArray?,
    periods: LifePeriodsDto?,
    today: LocalDate,
    onPickImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onSave: (startPatch: DatePatch, targetPatch: DatePatch, colorPatch: ColorPatch) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val item = sheet.item
    val isProject = item.type.equals("project", ignoreCase = true)
    var selectedColor by remember(item.id, item.color) { mutableStateOf(normalizeHexColor(item.color)) }
    var startDate by remember(item.id, item.startDate) { mutableStateOf(item.startDate?.takeIf { it.isNotBlank() }) }
    var targetDate by remember(item.id, item.targetDate) { mutableStateOf(item.targetDate?.takeIf { it.isNotBlank() }) }
    var localError by remember(item.id) { mutableStateOf<String?>(null) }

    val previewAccent = remember(selectedColor, item.id) {
        parseParaColorOrNull(selectedColor)?.let(::Color)
    } ?: spaceColorFor(item.id)
    val thumbnailBitmap = remember(thumbnailBytes) {
        thumbnailBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (isProject) "PROJECT" else "AREA",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text("IMAGE", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (thumbnailBitmap != null) {
                Image(
                    bitmap = thumbnailBitmap,
                    contentDescription = "Project image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp)),
                )
            } else {
                SpaceInitialBadge(
                    label = item.title,
                    color = previewAccent,
                    size = 56.dp,
                )
            }
            OutlinedButton(
                onClick = { onPickImage(item.id) },
                enabled = !sheet.uploadingImage && !sheet.saving,
            ) {
                Text(
                    text = when {
                        sheet.uploadingImage -> "Uploading…"
                        item.hasImage -> "Change image"
                        else -> "Choose image"
                    },
                    color = colors.ink,
                )
            }
            if (item.hasImage) {
                TextButton(
                    onClick = { onRemoveImage(item.id) },
                    enabled = !sheet.uploadingImage && !sheet.saving,
                ) {
                    Text("Remove", color = colors.muted)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("COLOUR", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ParaColorSwatches.forEach { swatch ->
                val isSelected = selectedColor == swatch.hex
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) colors.ink else colors.line,
                            shape = CircleShape,
                        )
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(Color(swatch.argb))
                        .clickable(role = Role.RadioButton) {
                            selectedColor = swatch.hex
                            localError = null
                        }
                        .semantics { contentDescription = swatch.name },
                )
            }
            if (selectedColor != null) {
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.bg)
                        .border(1.dp, colors.line, RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button) {
                            selectedColor = null
                            localError = null
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Default",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                    )
                }
            }
        }

        if (isProject) {
            ByWhenChooser(
                startDate = startDate,
                targetDate = targetDate,
                periods = periods,
                today = today,
                onChange = { nextStart, nextTarget ->
                    startDate = nextStart
                    targetDate = nextTarget
                    localError = null
                },
            )

            Spacer(modifier = Modifier.height(8.dp))
            DateSelectorField(
                label = "Start date (optional)",
                selectedIso = startDate,
                today = today,
                optional = true,
                onSelect = { picked ->
                    startDate = picked
                    localError = null
                },
            )
        }

        val errMsg = localError ?: sheet.error
        if (!errMsg.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = errMsg,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                val colorPatch = ColorPatch.diff(item.color, selectedColor)
                if (isProject) {
                    val parsedStart = parseIsoDateOrNull(startDate)
                    val parsedTarget = parseIsoDateOrNull(targetDate)
                    if (parsedStart != null && parsedTarget != null && parsedTarget.isBefore(parsedStart)) {
                        localError = "Target date must be on or after start date."
                        return@Button
                    }
                    val startPatch = DatePatch.diff(item.startDate, parsedStart?.toString())
                    val targetPatch = DatePatch.diff(item.targetDate, parsedTarget?.toString())
                    onSave(startPatch, targetPatch, colorPatch)
                } else {
                    onSave(DatePatch.Keep, DatePatch.Keep, colorPatch)
                }
            },
            enabled = !sheet.saving && !sheet.uploadingImage,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else if (isProject) "Save project" else "Save area")
        }
    }
}
