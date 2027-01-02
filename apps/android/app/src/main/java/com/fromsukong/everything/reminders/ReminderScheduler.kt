package com.fromsukong.everything.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fromsukong.everything.MainActivity
import com.fromsukong.everything.R
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.domain.applyPendingOutboxToTasks
import com.fromsukong.everything.domain.isTaskClosed
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.domain.taskDeadlineDate
import com.fromsukong.everything.domain.taskPlannedDate
import com.fromsukong.everything.ui.SNAPSHOT_TASKS_KEY
import java.time.Instant
import kotlinx.coroutines.flow.first

object ReminderScheduler {
    const val CHANNEL_ID = "task_reminders"
    const val ACTION_FIRE_REMINDER = "com.fromsukong.everything.ACTION_FIRE_REMINDER"
    const val ACTION_REMINDER_DONE = "com.fromsukong.everything.ACTION_REMINDER_DONE"
    const val ACTION_REMINDER_TOMORROW = "com.fromsukong.everything.ACTION_REMINDER_TOMORROW"
    const val ACTION_OPEN_TASK = "com.fromsukong.everything.ACTION_OPEN_TASK"

    const val EXTRA_ALARM_KEY = "alarm_key"
    const val EXTRA_TASK_ID = "task_id"
    const val EXTRA_REMINDER_KIND = "reminder_kind"
    const val EXTRA_TARGET_DATE = "target_date"
    const val EXTRA_TARGET_TIME = "target_time"
    const val EXTRA_NOTIFICATION_ID = "notification_id"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_task_reminders),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_task_reminders_desc)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val appContext = context.applicationContext
        val runtimeGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        return runtimeGranted && NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    suspend fun rescheduleFromDatabase(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appContext = context.applicationContext
        val tasks = loadCurrentTasks(appContext)
        rescheduleAll(appContext, tasks, nowMs)
    }

    fun rescheduleAll(
        context: Context,
        tasks: List<TaskDto>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val store = ReminderStore(appContext)
        val delivered = store.loadDeliveredKeys()
        val previous = store.loadScheduled()
        val next = planReminders(
            tasks,
            nowMs = nowMs,
            deliveredKeys = delivered,
            zone = BangkokZone,
            scheduledKeys = previous.mapTo(HashSet()) { it.key },
        )
        val nextKeys = next.mapTo(HashSet()) { it.key }
        val openTaskIds = tasks
            .asSequence()
            .filterNot(::isTaskClosed)
            .filterNot(::isTaskGitHubSynced)
            .mapTo(HashSet()) { it.id }

        val nm = NotificationManagerCompat.from(appContext)
        previous.forEach { old ->
            if (old.key !in nextKeys) {
                alarmManager.cancel(alarmPendingIntent(appContext, old))
                if (old.taskId !in openTaskIds) {
                    nm.cancel(notificationIdFor(old.taskId, old.kind))
                }
            }
        }

        // Also cancel any active reminder notifications for tasks that are now done/removed.
        tasks.filter(::isTaskClosed).forEach { closed ->
            nm.cancel(notificationIdFor(closed.id, ReminderKind.PLAN))
            nm.cancel(notificationIdFor(closed.id, ReminderKind.DEADLINE))
        }

        next.forEach { alarm ->
            val pi = alarmPendingIntent(appContext, alarm)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alarm.triggerAtMs, pi)
        }
        store.saveScheduled(next)
    }

    suspend fun handleAlarmFired(
        context: Context,
        intent: Intent,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val appContext = context.applicationContext
        val key = intent.getStringExtra(EXTRA_ALARM_KEY) ?: return
        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
        val kindName = intent.getStringExtra(EXTRA_REMINDER_KIND) ?: return
        val kind = runCatching { ReminderKind.valueOf(kindName) }.getOrNull() ?: return
        val targetDate = intent.getStringExtra(EXTRA_TARGET_DATE) ?: return
        val targetTime = intent.getStringExtra(EXTRA_TARGET_TIME) ?: return

        val store = ReminderStore(appContext)
        if (key in store.loadDeliveredKeys()) return

        val tasks = loadCurrentTasks(appContext)
        val task = tasks.firstOrNull { it.id == taskId } ?: return
        if (isTaskClosed(task) || isTaskGitHubSynced(task)) return

        val stillMatches = when (kind) {
            ReminderKind.PLAN -> {
                val expectedDate = taskPlannedDate(task, BangkokZone)?.toString()
                val expectedTime = formatHhMm(
                    parseReminderTime(task.plannedTime)
                        ?: java.time.LocalTime.of(DEFAULT_PLAN_REMINDER_HOUR, DEFAULT_PLAN_REMINDER_MINUTE),
                )
                task.notify && expectedDate == targetDate && expectedTime == targetTime
            }
            ReminderKind.DEADLINE -> {
                val expectedDate = taskDeadlineDate(task, BangkokZone)?.toString()
                expectedDate == targetDate && isTodayInZone(targetDate, nowMs, BangkokZone)
            }
        }
        if (!stillMatches) return
        if (!hasNotificationPermission(appContext)) return

        ensureChannel(appContext)
        val notifId = notificationIdFor(task.id, kind)
        val openTaskIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_TASK
            putExtra(EXTRA_TASK_ID, task.id)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openTaskPi = PendingIntent.getActivity(
            appContext,
            stableRequestCode("open|$key"),
            openTaskIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_everything)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openTaskPi)

        when (kind) {
            ReminderKind.PLAN -> {
                val doneIntent = Intent(appContext, ReminderReceiver::class.java).apply {
                    action = ACTION_REMINDER_DONE
                    putExtra(EXTRA_TASK_ID, task.id)
                    putExtra(EXTRA_NOTIFICATION_ID, notifId)
                }
                val donePi = PendingIntent.getBroadcast(
                    appContext,
                    stableRequestCode("done|$key"),
                    doneIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

                val tomorrowIntent = Intent(appContext, ReminderReceiver::class.java).apply {
                    action = ACTION_REMINDER_TOMORROW
                    putExtra(EXTRA_TASK_ID, task.id)
                    putExtra(EXTRA_NOTIFICATION_ID, notifId)
                }
                val tomorrowPi = PendingIntent.getBroadcast(
                    appContext,
                    stableRequestCode("tomorrow|$key"),
                    tomorrowIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

                builder
                    .setContentTitle(appContext.getString(R.string.notification_plan_title, task.title))
                    .addAction(0, appContext.getString(R.string.notification_action_done), donePi)
                    .addAction(0, appContext.getString(R.string.notification_action_tomorrow), tomorrowPi)
                    .addAction(0, appContext.getString(R.string.notification_action_pick_day), openTaskPi)
            }

            ReminderKind.DEADLINE -> {
                builder.setContentTitle(appContext.getString(R.string.notification_deadline_title, task.title))
            }
        }

        // Record before notifying so rapid duplicate triggers never post twice.
        store.markDelivered(key)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(appContext).notify(notifId, builder.build())
            } catch (_: SecurityException) {
                // Permission revoked concurrently; ignore silently.
            }
        }
    }

    internal suspend fun loadCurrentTasks(context: Context): List<TaskDto> {
        val dao = EverythingDatabase.getInstance(context.applicationContext).outboxDao()
        val tasksSnap = dao.getSnapshot(SNAPSHOT_TASKS_KEY)
        val baseTasks = tasksSnap?.let {
            runCatching { EverythingJson.decodeFromString<TasksListResponse>(it.payloadJson).tasks }.getOrNull()
        } ?: dao.getSnapshot(EverythingDatabase.SNAPSHOT_TODAY_KEY)?.let {
            runCatching { EverythingJson.decodeFromString<TodayResponse>(it.payloadJson).topTasks }.getOrNull()
        }.orEmpty()
        val pending = dao.observePendingRows().first()
        return applyPendingOutboxToTasks(baseTasks, pending)
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        if (notificationId != 0) {
            NotificationManagerCompat.from(context.applicationContext).cancel(notificationId)
        }
    }

    fun tomorrowIsoBkk(nowMs: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMs).atZone(BangkokZone).toLocalDate().plusDays(1).toString()

    private fun alarmPendingIntent(context: Context, alarm: PlannedAlarm): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_ALARM_KEY, alarm.key)
            putExtra(EXTRA_TASK_ID, alarm.taskId)
            putExtra(EXTRA_REMINDER_KIND, alarm.kind.name)
            putExtra(EXTRA_TARGET_DATE, alarm.targetDate)
            putExtra(EXTRA_TARGET_TIME, alarm.targetTime)
        }
        return PendingIntent.getBroadcast(
            context,
            stableRequestCode(alarm.key),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun notificationIdFor(taskId: String, kind: ReminderKind): Int =
        stableRequestCode("notif|$taskId|${kind.name}")

    private fun stableRequestCode(key: String): Int =
        (key.hashCode() and 0x7FFFFFFF).coerceAtLeast(1)
}
