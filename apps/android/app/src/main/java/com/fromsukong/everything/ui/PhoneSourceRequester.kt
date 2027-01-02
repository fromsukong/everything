package com.fromsukong.everything.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.health.connect.client.PermissionController
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.tracking.AndroidHealthActivityGateway
import com.fromsukong.everything.tracking.HealthActivityPermissions
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.tracking.PhoneSourceAccess
import com.fromsukong.everything.tracking.TrackingPrefs

private const val HEALTH_CONNECT_STORE_URI = "market://details?id=com.google.android.apps.healthdata"

/**
 * Returns what tapping a source's row in Settings does. This is the only place these permissions
 * are asked for. When Android will no longer show its dialog, the matching settings page opens.
 */
@Composable
internal fun ComponentActivity.rememberPhoneSourceRequester(
    onResult: () -> Unit,
    openAppDetails: () -> Unit,
): (PhoneSource) -> Unit {
    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { onResult() }
    val healthLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { onResult() }

    return { source ->
        val prefs = TrackingPrefs(this)
        if (source == PhoneSource.HEALTH) {
            val gateway = AndroidHealthActivityGateway(this)
            when (gateway.availability()) {
                HealthAvailability.AVAILABLE -> if (prefs.getHealthActivityRequestCount() < 2) {
                    prefs.countHealthActivityRequest()
                    healthLauncher.launch(
                        HealthActivityPermissions.requestable(gateway.isBackgroundReadSupported()),
                    )
                } else {
                    runCatching { startActivity(HealthConnectReader(this).settingsIntent()) }
                        .onFailure { openAppDetails() }
                }
                HealthAvailability.UPDATE_REQUIRED -> {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(HEALTH_CONNECT_STORE_URI))) }
                }
                HealthAvailability.UNAVAILABLE -> Unit
            }
        } else {
            val permissions = PhoneSourceAccess.runtimePermissions(source)
            val canPrompt = !prefs.hasRequestedSource(source) ||
                permissions.any { shouldShowRequestPermissionRationale(it) }
            if (canPrompt) {
                prefs.markRequestedSource(source)
                runtimeLauncher.launch(permissions)
            } else {
                openAppDetails()
            }
        }
    }
}
