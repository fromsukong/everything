package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider

@Composable
fun FirstRunScreen(
    initialConfig: ServerConfig,
    isTestingConnection: Boolean,
    connectionTestStatus: String?,
    onTestConnection: (String) -> Unit,
    onSave: (baseUrl: String, token: String, deviceId: String) -> String?,
) {
    val colors = EverythingThemeTokens.colors
    var baseUrl by remember(initialConfig.baseUrl) { mutableStateOf(initialConfig.baseUrl) }
    var bearerToken by remember(initialConfig.bearerToken) { mutableStateOf(initialConfig.bearerToken) }
    var deviceId by remember(initialConfig.deviceId) { mutableStateOf(initialConfig.deviceId) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Text(
            text = "everything",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Connect your server",
            style = MaterialTheme.typography.headlineLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Enter your Tailscale HTTPS URL and a scoped bearer token to load your tasks, spaces, and health data.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )

        Spacer(modifier = Modifier.height(32.dp))

        HairlineField(
            label = "SERVER URL",
            value = baseUrl,
            placeholder = "https://<node>.<tailnet>.ts.net",
            onValueChange = {
                baseUrl = it
                validationError = null
            },
            keyboardType = KeyboardType.Uri,
        )
        Spacer(modifier = Modifier.height(18.dp))
        HairlineField(
            label = "SCOPED BEARER TOKEN",
            value = bearerToken,
            placeholder = "ev_...",
            onValueChange = {
                bearerToken = it
                validationError = null
            },
            isPassword = true,
        )
        Spacer(modifier = Modifier.height(18.dp))
        HairlineField(
            label = "DEVICE ID",
            value = deviceId,
            placeholder = "android-phone",
            onValueChange = { deviceId = it },
        )

        if (!validationError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = validationError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }

        if (!connectionTestStatus.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = connectionTestStatus,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }

        Spacer(modifier = Modifier.height(28.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !isTestingConnection && baseUrl.isNotBlank()) {
                        onTestConnection(baseUrl)
                    }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
            ) {
                if (isTestingConnection) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = "Test /health",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (baseUrl.isNotBlank()) colors.accent else colors.muted,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primary)
                    .clickable {
                        validationError = onSave(baseUrl, bearerToken, deviceId)
                    }
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "Connect",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onPrimary,
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "Stored privately on this device with backups disabled.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )
    }
}

@Composable
fun HairlineField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val colors = EverythingThemeTokens.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            decorationBox = { inner ->
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.muted.copy(alpha = 0.65f),
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        )
        HairlineDivider()
    }
}
