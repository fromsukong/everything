package com.fromsukong.everything.money

import android.app.Notification
import android.content.ComponentName
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.TrackedEventDao
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.NotificationDeduper
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingRules
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

/**
 * Captures notifications from selected bank/wallet apps into the Room outbox,
 * and (when activity tracking is enabled) records notifications from all other
 * apps into `tracked_events`. Never logs titles, text, package names, or labels.
 */
class NotificationCaptureService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val deduper = NotificationDeduper()
    private val appLabelCache = ConcurrentHashMap<String, String>()
    private lateinit var selection: CaptureSelection
    private lateinit var dao: OutboxDao
    private lateinit var trackedEventDao: TrackedEventDao
    private lateinit var trackingPrefs: TrackingPrefs

    override fun onCreate() {
        super.onCreate()
        val db = EverythingDatabase.getInstance(applicationContext)
        selection = CaptureSelection(this)
        dao = db.outboxDao()
        trackedEventDao = db.trackedEventDao()
        trackingPrefs = TrackingPrefs(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        active.forEach(::handlePosted)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        runCatching {
            requestRebind(ComponentName(this, NotificationCaptureService::class.java))
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        handlePosted(sbn)
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val snapshot = NotificationSnapshot(
            packageName = packageName,
            key = sbn.key,
            flags = notification.flags,
            notificationWhen = notification.`when`,
            postTime = sbn.postTime,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            textLines = extractTextLines(extras),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
        if (selection.isWatching(packageName)) {
            handleMoneyNotification(snapshot)
        }
        if (trackingPrefs.isEnabled()) {
            handleTrackedNotification(snapshot, notification.category)
        }
    }

    private fun handleMoneyNotification(snapshot: NotificationSnapshot) {
        val captured = CaptureRules.capture(snapshot, this.packageName) ?: return
        val item = MoneyNotificationItem(
            externalId = captured.externalId,
            packageName = captured.packageName,
            postedAt = captured.postedAt,
            title = captured.title,
            text = captured.text,
        )
        scope.launch {
            runCatching {
                dao.insertIgnore(
                    OutboxEntity(
                        idempotencyKey = "money:${captured.externalId}",
                        kind = OutboxKind.MONEY_NOTIFICATION,
                        payloadJson = EverythingJson.encodeToString(item),
                        createdAtMs = System.currentTimeMillis(),
                    ),
                )
            }
            SyncWorker.enqueueOneTime(applicationContext)
        }
    }

    private fun handleTrackedNotification(snapshot: NotificationSnapshot, category: String?) {
        // A reconnect redelivers what is still showing, including what arrived while tracking was off.
        if (snapshot.postTime in 1 until trackingPrefs.getResumedAtMs()) return
        val event = TrackingRules.buildNotificationEvent(
            snapshot = snapshot,
            ownPackage = this.packageName,
            category = category,
            labelForPackage = ::resolveAppLabel,
            deduper = deduper,
        ) ?: return
        scope.launch {
            runCatching { trackedEventDao.record(event) }
            runCatching { ActivityUploader.enqueueThrottled(applicationContext) }
        }
    }

    private fun resolveAppLabel(pkg: String): String =
        appLabelCache.getOrPut(pkg) {
            runCatching {
                val info = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(pkg).ifBlank { pkg }
        }

    @Suppress("DEPRECATION")
    private fun extractTextLines(extras: Bundle): List<String>? {
        val raw = extras.get(Notification.EXTRA_TEXT_LINES) ?: return null
        return when (raw) {
            is Array<*> -> raw.map { it?.toString().orEmpty() }
            is Iterable<*> -> raw.map { it?.toString().orEmpty() }
            else -> null
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
