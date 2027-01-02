package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.ui.EverythingThemeTokens

/** The items of a shared grocery list, one per line, to correct before saving. */
@Composable
internal fun GroceryListEditor(
    draft: String,
    onDraftChange: (String) -> Unit,
    listTitle: String,
    error: String?,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 30.sp)
    val count = draft.lines().count { it.isNotBlank() }

    Column(modifier = Modifier.fillMaxWidth()) {
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            textStyle = textStyle.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(colors.bg)
                        .border(1.dp, colors.line, shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    if (draft.isEmpty()) {
                        Text(text = "One item per line", style = textStyle, color = colors.muted)
                    }
                    innerTextField()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .testTag("grocery-items")
                .sheetTextInput(),
        )
        Text(
            text = "$count ${if (count == 1) "item" else "items"} · adds to $listTitle",
            style = MaterialTheme.typography.labelSmall,
            color = colors.accent,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (error != null) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.warn,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
