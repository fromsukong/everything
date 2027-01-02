package com.fromsukong.everything.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

const val HEADER_SCROLL_DIVIDER_TAG = "header_scroll_divider"

@Composable
fun BackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.sheet)
            .border(1.dp, colors.line, CircleShape)
            .semantics { contentDescription = "Back" }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ChevronLeftGlyph(color = colors.ink)
    }
}

@Composable
fun HeaderScrollDivider(
    isScrolled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(if (isScrolled) colors.line else Color.Transparent)
            .then(if (isScrolled) Modifier.testTag(HEADER_SCROLL_DIVIDER_TAG) else Modifier),
    )
}

@Composable
fun FixedHeaderScaffold(
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    containerModifier: Modifier = Modifier,
    contentTestTag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val isScrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .then(containerModifier),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bg),
        ) {
            header()
            HeaderScrollDivider(isScrolled = isScrolled)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(if (contentTestTag != null) Modifier.testTag(contentTestTag) else Modifier)
                .verticalScroll(scrollState),
            content = content,
        )
    }
}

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
            .background(colors.bg)
            .padding(
                start = if (onBack != null) 16.dp else 20.dp,
                end = if (onAdd != null) 12.dp else 20.dp,
                top = 10.dp,
                bottom = 10.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (onBack != null) {
                BackButton(onClick = onBack)
                Spacer(modifier = Modifier.width(12.dp))
            }
            Text(
                text = leadingText,
                style = MaterialTheme.typography.titleMedium,
                color = if (onBack != null) colors.ink else colors.muted,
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
                    Spacer(modifier = Modifier.width(if (selectedSpace != null && onOpenSpaces != null) 6.dp else 8.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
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
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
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
