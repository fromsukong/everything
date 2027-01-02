package com.fromsukong.everything.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.formatCoordinates
import com.fromsukong.everything.places.safeMapOpenUri
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar

@Composable
fun PlacesScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onAddPlace: () -> Unit,
    onEditPlace: (PlaceDto) -> Unit,
    onCopyLink: (String) -> Unit,
    onCopyCoordinates: (String) -> Unit,
    onOpenInMaps: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val places = state.places.items
    val error = state.places.error

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_places",
        header = {
            HeaderBar(
                leadingText = "Places",
                onBack = onBack,
                onAdd = onAddPlace,
                addContentDescription = "Add place",
            )
        },
    ) {
        if (!error.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onRefresh)
                        .padding(vertical = 4.dp),
                )
            }
            HairlineDivider()
        }

        if (places.isEmpty()) {
            if (error.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (state.places.loading) "Loading…" else "No places yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    if (!state.places.loading) {
                        Text(
                            text = "Save addresses, Google Maps links, and who lives there.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                        )
                        Text(
                            text = "Add your first place",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier
                                .clickable(role = Role.Button, onClick = onAddPlace)
                                .padding(vertical = 4.dp),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                places.forEach { place ->
                    PlaceCard(
                        place = place,
                        onClick = { onEditPlace(place) },
                        onCopyLink = onCopyLink,
                        onCopyCoordinates = onCopyCoordinates,
                        onOpenInMaps = onOpenInMaps,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceCard(
    place: PlaceDto,
    onClick: () -> Unit,
    onCopyLink: (String) -> Unit,
    onCopyCoordinates: (String) -> Unit,
    onOpenInMaps: (String) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val coordsText = formatCoordinates(place.lat, place.lng)
    val mapLink = place.mapsUrl?.trim()?.takeIf { it.isNotEmpty() }
    val safeOpenUri = safeMapOpenUri(mapLink, place.lat, place.lng)
    val residentNames = place.residents.map { it.name.trim() }.filter { it.isNotEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = place.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (residentNames.isNotEmpty()) {
                Text(
                    text = residentNames.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            place.note?.trim()?.takeIf { it.isNotEmpty() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (mapLink != null || coordsText != null || safeOpenUri != null) {
            HairlineDivider()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (mapLink != null) {
                    PlaceActionPill(
                        label = "Copy link",
                        onClick = { onCopyLink(mapLink) },
                    )
                }
                if (coordsText != null) {
                    PlaceActionPill(
                        label = "Copy coordinates",
                        onClick = { onCopyCoordinates(coordsText) },
                    )
                }
                if (safeOpenUri != null) {
                    PlaceActionPill(
                        label = "Open in Maps",
                        isAccent = true,
                        onClick = { onOpenInMaps(safeOpenUri) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceActionPill(
    label: String,
    isAccent: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (isAccent) colors.accentSoft else colors.bg)
            .border(1.dp, if (isAccent) colors.accent.copy(alpha = 0.35f) else colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = if (isAccent) colors.accent else colors.ink,
            maxLines = 1,
        )
    }
}
