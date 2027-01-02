package com.fromsukong.everything.money

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.screens.HairlineField

class StatementImportActivity : ComponentActivity() {
    private val viewModel: StatementImportViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val referrerUri = runCatching { referrer }.getOrNull()
        val sourcePackage = referrerUri
            ?.takeIf { it.scheme == "android-app" }
            ?.authority
            ?.takeIf { it.isNotBlank() }
        viewModel.start(extractUri(intent), sourcePackage)
        setContent {
            EverythingTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                StatementImportScreen(
                    state = state,
                    onConfirm = viewModel::confirm,
                    onSubmitPassword = viewModel::submitPassword,
                    onDone = { finish() },
                )
            }
        }
    }

    private fun extractUri(intent: Intent?): Uri? {
        if (intent == null) return null
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        return stream
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: intent.data
    }
}

@Composable
fun StatementImportScreen(
    state: StatementImportUiState,
    onConfirm: () -> Unit,
    onSubmitPassword: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    var password by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Import statement",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(16.dp))
        when (state) {
            StatementImportUiState.Loading -> {
                Text(
                    text = "Reading statement…",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Checking the PDF.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }

            is StatementImportUiState.Confirm -> {
                Text(
                    text = "Import this PDF?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = state.filename,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Its text is saved on this phone and uploaded to your server.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Spacer(modifier = Modifier.height(20.dp))
                ImportPillButton(label = "Import", onClick = onConfirm)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.muted,
                    modifier = Modifier
                        .clickable(onClick = onDone)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }

            is StatementImportUiState.NeedsPassword -> {
                Text(
                    text = "Enter the PDF password",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "This statement is password-protected.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Spacer(modifier = Modifier.height(20.dp))
                HairlineField(
                    label = "PDF PASSWORD",
                    value = password,
                    placeholder = "Password",
                    onValueChange = { password = it },
                    isPassword = true,
                    keyboardType = KeyboardType.Password,
                )
                if (state.wrongPassword) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = StatementImport.WRONG_PASSWORD_MESSAGE,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                ImportPillButton(label = "Open") { onSubmitPassword(password) }
            }

            is StatementImportUiState.Saved -> {
                Text(
                    text = "Saved. ${state.pageCount} pages queued.",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "It will upload when the server is reachable.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Spacer(modifier = Modifier.height(20.dp))
                ImportPillButton(label = "Done", onClick = onDone)
            }

            is StatementImportUiState.Error -> {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(20.dp))
                ImportPillButton(label = "Close", onClick = onDone)
            }
        }
    }
}

@Composable
private fun ImportPillButton(label: String, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.bg,
        )
    }
}
