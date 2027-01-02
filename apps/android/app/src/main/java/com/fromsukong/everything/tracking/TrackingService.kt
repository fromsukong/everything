package com.fromsukong.everything.tracking

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.fromsukong.everything.MainActivity
import com.fromsukong.everything.R
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.TrackedEventEntity
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground location service recording coordinates locally into Room.
 * Never logs coordinates.
 */
class TrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient
    private var updatesRequested = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val locations = result.locations
            if (locations.isEmpty()) return
            val battery = readBatteryState(applicationContext)
            val dao = EverythingDatabase.getInstance(applicationContext).trackedEventDao()
            val events = locations.map { loc -> toTrackedEvent(loc, battery) }
            scope.launch {
                runCatching { dao.recordAll(events) }
                runCatching { ActivityUploader.enqueueThrottled(applicationContext) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = TrackingPrefs(this)
        if (!prefs.isEnabled() || !TrackingStatusHelper.hasForegroundLocation(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val started = startForegroundSafely()
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        requestLocationUpdatesIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (updatesRequested) {
            runCatching { fusedClient.removeLocationUpdates(locationCallback) }
            updatesRequested = false
        }
        scope.cancel()
        isRunning = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Activity tracking",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing notification while location recording is active."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_everything)
            .setContentTitle("Recording your location")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun startForegroundSafely(): Boolean {
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Covers ForegroundServiceStartNotAllowedException on API 31+.
                false
            } else {
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdatesIfNeeded() {
        if (updatesRequested) return
        if (!TrackingStatusHelper.hasForegroundLocation(this)) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_INTERVAL_MS)
            .setMinUpdateDistanceMeters(MIN_DISTANCE_METERS)
            .setMaxUpdateDelayMillis(MAX_UPDATE_DELAY_MS)
            .build()
        try {
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            updatesRequested = true
        } catch (_: SecurityException) {
            stopSelf()
        }
    }

    private fun toTrackedEvent(location: Location, battery: BatteryState): TrackedEventEntity {
        val occurredAtMs = if (location.time > 0L) location.time else System.currentTimeMillis()
        val payload = TrackingRules.buildLocationPayload(
            lat = location.latitude,
            lon = location.longitude,
            accuracyM = location.accuracy.toDouble(),
            altitudeM = if (location.hasAltitude()) location.altitude else null,
            speedMps = if (location.hasSpeed()) location.speed.toDouble() else null,
            bearingDeg = if (location.hasBearing()) location.bearing.toDouble() else null,
            batteryPct = battery.pct,
            charging = battery.charging,
        )
        return TrackedEventEntity(
            id = UUID.randomUUID().toString(),
            kind = TrackingRules.KIND_LOCATION,
            occurredAtMs = occurredAtMs,
            payload = payload,
        )
    }

    private data class BatteryState(
        val pct: Int?,
        val charging: Boolean?,
    )

    private fun readBatteryState(context: Context): BatteryState {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return BatteryState(null, null)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING,
            BatteryManager.BATTERY_STATUS_FULL,
            -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING,
            BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            -> false
            else -> null
        }
        return BatteryState(pct = pct, charging = charging)
    }

    companion object {
        private const val CHANNEL_ID = "activity_tracking"
        private const val NOTIFICATION_ID = 41001
        private const val INTERVAL_MS = 60_000L
        private const val MIN_INTERVAL_MS = 30_000L
        private const val MIN_DISTANCE_METERS = 20f
        private const val MAX_UPDATE_DELAY_MS = 120_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startIfEnabled(context: Context) {
            val appContext = context.applicationContext
            if (!TrackingPrefs(appContext).isEnabled()) return
            if (!TrackingStatusHelper.hasForegroundLocation(appContext)) return
            if (isRunning) return
            val intent = Intent(appContext, TrackingService::class.java)
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (_: SecurityException) {
                // Missing runtime permission; never crash.
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    return
                }
                return
            } catch (_: RuntimeException) {
                return
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, TrackingService::class.java))
            }
        }
    }
}
