package com.fromsukong.everything.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ServerConfig

@Composable
fun SettingsDialog(
    initialConfig: ServerConfig,
    isTestingConnection: Boolean,
    connectionTestStatus: String?,
    onDismiss: () -> Unit,
    onTestConnection: (String) -> Unit,
    onSave: (baseUrl: String, token: String, deviceId: String) -> String?,
    onClearCredentials: () -> Unit,
) {
    var baseUrl by remember(initialConfig.baseUrl) { mutableStateOf(initialConfig.baseUrl) }
    var bearerToken by remember(initialConfig.bearerToken) { mutableStateOf(initialConfig.bearerToken) }
    var deviceId by remember(initialConfig.deviceId) { mutableStateOf(initialConfig.deviceId) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server Settings") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        validationError = null
                    },
                    label = { Text("Tailscale Server URL") },
                    placeholder = { Text("https://<node>.<tailnet>.ts.net") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bearerToken,
                    onValueChange = {
                        bearerToken = it
                        validationError = null
                    },
                    label = { Text("Scoped Bearer Token") },
                    placeholder = { Text("ev_...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = deviceId,
                    onValueChange = { deviceId = it },
                    label = { Text("Device ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        enabled = !isTestingConnection && baseUrl.isNotBlank(),
                        onClick = { onTestConnection(baseUrl) },
                    ) {
                        if (isTestingConnection) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Text("Test /health")
                        }
                    }
                    if (!connectionTestStatus.isNullOrBlank()) {
                        Text(
                            text = connectionTestStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "Stored privately on-device with backups disabled. Use a least-privilege token over Tailscale HTTPS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initialConfig.isConfigured) {
                    TextButton(onClick = onClearCredentials) {
                        Text("Clear", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val error = onSave(baseUrl, bearerToken, deviceId)
                    validationError = error
                },
            ) {
                Text("Save")
            }
        },
    )
}
