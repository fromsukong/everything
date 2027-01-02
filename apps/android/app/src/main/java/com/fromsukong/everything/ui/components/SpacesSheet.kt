package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

@Composable
fun SpacesSheetContent(
    projects: List<ParaItemDto>,
    selectedSpaceId: String?,
    onSelectSpace: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "SPACES",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectSpace(null) }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(colors.line),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink,
                    )
                }
                Text(
                    text = "All spaces",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                if (selectedSpaceId == null) {
                    CheckGlyph(color = colors.accent)
                }
            }

            projects.forEach { project ->
                HairlineDivider(modifier = Modifier.padding(horizontal = 20.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSpace(project.id) }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SpaceInitialBadge(
                        label = project.title,
                        color = spaceColorFor(project.id),
                    )
                    Text(
                        text = project.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    if (selectedSpaceId == project.id) {
                        CheckGlyph(color = colors.accent)
                    }
                }
            }

            if (projects.isEmpty()) {
                Text(
                    text = "No active projects synced yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
    }
}
