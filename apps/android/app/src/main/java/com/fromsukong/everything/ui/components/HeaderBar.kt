package com.fromsukong.everything.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

@Composable
fun HeaderBar(
    leadingText: String,
    selectedSpace: SpaceSelection? = null,
    selectedProject: ParaItemDto? = null,
    onOpenSpaces: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
    addContentDescription: String = "Add",
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (onBack != null) 8.dp else 20.dp,
                end = if (onAdd != null) 8.dp else 20.dp,
                top = if (onBack != null || onAdd != null) 6.dp else 14.dp,
                bottom = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { contentDescription = "Back" }
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    BackArrowGlyph(color = colors.ink)
                }
                Spacer(modifier = Modifier.width(2.dp))
            }
            Text(
                text = leadingText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if ((selectedSpace != null && onOpenSpaces != null) || onAdd != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectedSpace != null && onOpenSpaces != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    SpacesChip(
                        selectedSpace = selectedSpace,
                        selectedProject = selectedProject,
                        onClick = onOpenSpaces,
                    )
                }
                if (onAdd != null) {
                    Spacer(modifier = Modifier.width(if (selectedSpace != null && onOpenSpaces != null) 4.dp else 8.dp))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .semantics { contentDescription = addContentDescription }
                            .clickable(role = Role.Button, onClick = onAdd),
                        contentAlignment = Alignment.Center,
                    ) {
                        PlusGlyph(color = colors.accent)
                    }
                }
            }
        }
    }
}

@Composable
fun SpacesChip(
    selectedSpace: SpaceSelection,
    selectedProject: ParaItemDto?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    val label = when (selectedSpace) {
        SpaceSelection.Personal -> "Life"
        SpaceSelection.All -> "All"
        is SpaceSelection.Project -> selectedProject?.title ?: "Life"
    }
    Row(
        modifier = modifier
            .clip(shape)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectedSpace is SpaceSelection.Project && selectedProject != null) {
            SpaceDot(color = spaceColorFor(selectedProject.id), size = 7.dp)
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(6.dp))
        ChevronDownGlyph(color = colors.ink)
    }
}
