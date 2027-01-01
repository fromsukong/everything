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
import com.fromsukong.everything.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

/** Captures notifications from selected bank/wallet apps into the Room outbox. */
class NotificationCaptureService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var selection: CaptureSelection
    private lateinit var dao: OutboxDao

    override fun onCreate() {
        super.onCreate()
        selection = CaptureSelection(this)
        dao = EverythingDatabase.getInstance(applicationContext).outboxDao()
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
        if (!selection.isWatching(packageName)) return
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
