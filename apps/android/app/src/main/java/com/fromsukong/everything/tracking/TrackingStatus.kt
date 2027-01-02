package com.fromsukong.everything.tracking

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fromsukong.everything.reminders.ReminderScheduler

data class TrackingStatus(
    val enabled: Boolean = false,
    val locationForegroundGranted: Boolean = false,
    val locationBackgroundGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val notificationAccessGranted: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val waitingCount: Int = 0,
    val lastSentAtMs: Long? = null,
    val serverNotReady: Boolean = false,
    val healthAccess: SourceAccess = SourceAccess.NOT_ALLOWED,
    val callsGranted: Boolean = false,
    val smsGranted: Boolean = false,
    val mediaGranted: Boolean = false,
) {
    val locationAllTimeGranted: Boolean
        get() = locationForegroundGranted && locationBackgroundGranted
}

object TrackingStatusHelper {
    /** Precise location. Android's "Approximate" choice grants only coarse, which does not count. */
    fun hasForegroundLocation(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocation(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isBatteryUnrestricted(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
        }.getOrDefault(AppOpsManager.MODE_DEFAULT)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasNotificationAccess(context: Context): Boolean =
        runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)

    /** Health Connect answers asynchronously, so the caller passes the last answer in. */
    fun read(
        context: Context,
        prefs: TrackingPrefs,
        waitingCount: Int,
        healthAccess: SourceAccess = SourceAccess.NOT_ALLOWED,
    ): TrackingStatus =
        TrackingStatus(
            enabled = prefs.isEnabled(),
            locationForegroundGranted = hasForegroundLocation(context),
            locationBackgroundGranted = hasBackgroundLocation(context),
            batteryUnrestricted = isBatteryUnrestricted(context),
            usageAccessGranted = hasUsageAccess(context),
            notificationAccessGranted = hasNotificationAccess(context),
            postNotificationsGranted = ReminderScheduler.hasNotificationPermission(context),
            waitingCount = waitingCount,
            lastSentAtMs = prefs.getLastSentAtMs(),
            serverNotReady = prefs.isServerNotReady(),
            healthAccess = healthAccess,
            callsGranted = PhoneSourceAccess.hasCalls(context),
            smsGranted = PhoneSourceAccess.hasSms(context),
            mediaGranted = PhoneSourceAccess.hasMedia(context),
        )
}
