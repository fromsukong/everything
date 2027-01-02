package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceInitialBadge
import com.fromsukong.everything.ui.spaceColorFor

private val ParaTypeOrder = listOf(
    "project" to "Projects",
    "area" to "Areas",
    "resource" to "Resources",
    "archive" to "Archive",
)

@Composable
fun ParaScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onAddTask: (() -> Unit)? = null,
) {
    val colors = EverythingThemeTokens.colors
    val groups = ParaTypeOrder.mapNotNull { (typeKey, label) ->
        val matching = state.paraItems.filter { it.type.equals(typeKey, ignoreCase = true) }
        if (matching.isEmpty()) null else label to matching
    }

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_projects",
        header = {
            HeaderBar(
                leadingText = "PARA",
                selectedSpace = state.effectiveSpace,
                selectedProject = state.selectedProject,
                onOpenSpaces = onOpenSpaces,
                onBack = onBack,
                onAdd = onAddTask,
                addContentDescription = "New task",
            )
        },
    ) {

        if (groups.isEmpty()) {
            Text(
                text = "No PARA items synced yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            groups.forEach { (sectionLabel, items) ->
                SectionHeader(title = sectionLabel)
                items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SpaceInitialBadge(
                            label = item.title,
                            color = spaceColorFor(item.id),
                            size = 24.dp,
                        )
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!item.status.equals("active", ignoreCase = true)) {
                            Text(
                                text = item.status.lowercase(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                            )
                        }
                    }
                    HairlineDivider()
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
