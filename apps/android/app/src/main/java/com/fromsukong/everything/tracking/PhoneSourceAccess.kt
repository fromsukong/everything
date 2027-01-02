package com.fromsukong.everything.tracking

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.health.HealthAvailability

/** The sources under "Track my activity" that each need their own permission. */
enum class PhoneSource { HEALTH, CALLS, SMS, MEDIA }

enum class SourceAccess { ALLOWED, NOT_ALLOWED, UNAVAILABLE }

object PhoneSourceAccess {
    /** What tapping a row asks for. Health Connect has its own request, see [HealthActivityPermissions]. */
    fun runtimePermissions(source: PhoneSource): Array<String> = when (source) {
        PhoneSource.HEALTH -> emptyArray()
        PhoneSource.CALLS -> arrayOf(Manifest.permission.READ_CALL_LOG)
        PhoneSource.SMS -> arrayOf(Manifest.permission.READ_SMS)
        PhoneSource.MEDIA -> when {
            // Asking for the "selected photos" permission too is what lets a partial grant be told apart.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasCalls(context: Context): Boolean = isGranted(context, Manifest.permission.READ_CALL_LOG)

    fun hasSms(context: Context): Boolean = isGranted(context, Manifest.permission.READ_SMS)

    fun hasImages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun hasVideos(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    /** "Only some photos" leaves both of these denied, so it does not count. */
    fun hasMedia(context: Context): Boolean = hasImages(context) && hasVideos(context)

    fun hasMediaLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            isGranted(context, Manifest.permission.ACCESS_MEDIA_LOCATION)

    suspend fun health(gateway: HealthActivityGateway): SourceAccess {
        when (gateway.availability()) {
            HealthAvailability.UNAVAILABLE -> return SourceAccess.UNAVAILABLE
            HealthAvailability.UPDATE_REQUIRED -> return SourceAccess.NOT_ALLOWED
            HealthAvailability.AVAILABLE -> Unit
        }
        val allowed = runCatchingNonCancellation {
            HealthActivityPermissions.isAllowed(gateway.grantedPermissions(), gateway.isBackgroundReadSupported())
        }.getOrDefault(false)
        return if (allowed) SourceAccess.ALLOWED else SourceAccess.NOT_ALLOWED
    }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
