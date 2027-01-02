package com.fromsukong.everything.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = leadingText,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            maxLines = 1,
        )
        if (selectedSpace != null && onOpenSpaces != null) {
            Spacer(modifier = Modifier.width(12.dp))
            SpacesChip(
                selectedSpace = selectedSpace,
                selectedProject = selectedProject,
                onClick = onOpenSpaces,
            )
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
        SpaceSelection.Personal -> "Personal"
        SpaceSelection.All -> "All"
        is SpaceSelection.Project -> selectedProject?.title ?: "Personal"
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
