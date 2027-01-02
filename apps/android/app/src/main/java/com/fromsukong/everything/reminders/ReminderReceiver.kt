package com.fromsukong.everything.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fromsukong.everything.calendar.CalendarChangeWorker
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.tracking.TrackingService
import com.fromsukong.everything.ui.enqueueCompleteTask
import com.fromsukong.everything.ui.enqueueRescheduleTask
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val action = intent.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ReminderScheduler.ACTION_FIRE_REMINDER -> {
                        ReminderScheduler.handleAlarmFired(appContext, intent)
                    }

                    ReminderScheduler.ACTION_REMINDER_DONE -> {
                        val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                        val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 0)
                        val dao = EverythingDatabase.getInstance(appContext).outboxDao()
                        val configured = ServerConfigStore(appContext).load().isConfigured
                        val tasks = ReminderScheduler.loadCurrentTasks(appContext)
                        val task = tasks.firstOrNull { it.id == taskId }
                        if (task != null) {
                            enqueueCompleteTask(
                                dao = dao,
                                context = appContext,
                                isConfigured = configured,
                                task = task,
                                notBeforeMs = 0L,
                            )
                        }
                        ReminderScheduler.cancelNotification(appContext, notifId)
                        ReminderScheduler.rescheduleFromDatabase(appContext)
                    }

                    ReminderScheduler.ACTION_REMINDER_TOMORROW -> {
                        val taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                        val notifId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 0)
                        val dao = EverythingDatabase.getInstance(appContext).outboxDao()
                        val configured = ServerConfigStore(appContext).load().isConfigured
                        enqueueRescheduleTask(
                            dao = dao,
                            context = appContext,
                            isConfigured = configured,
                            taskId = taskId,
                            plannedDate = ReminderScheduler.tomorrowIsoBkk(),
                            setPlannedTime = false,
                            plannedTime = null,
                        )
                        ReminderScheduler.cancelNotification(appContext, notifId)
                        ReminderScheduler.rescheduleFromDatabase(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/** Restores alarms, location recording and the calendar watch after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ReminderScheduler.rescheduleFromDatabase(appContext)
                TrackingService.startIfEnabled(appContext)
                CalendarChangeWorker.arm(appContext)
                TimeBlockWidgetUpdater.refresh(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
