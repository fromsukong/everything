package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar

@Composable
fun MoneyScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding(),
    ) {
        HeaderBar(
            leadingText = "Money",
            selectedSpace = state.selectedSpace,
            onOpenSpaces = onOpenSpaces,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "No statement yet",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Spending stays blank until you import a statement.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(modifier = Modifier.height(18.dp))
        HairlineDivider()
    }
}
