package com.fromsukong.everything.calendar

import android.content.Context
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Uploads calendar changes while the app is closed: Android starts this when the calendar
 * provider changes. A content trigger fires once, so every run queues the next one. The
 * periodic sync stays as the fallback for anything missed.
 */
class CalendarChangeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val reader = DeviceCalendarReader(applicationContext)
        if (!reader.hasPermission()) return Result.success()
        // Appended behind this run: REPLACE would cancel it and KEEP would queue nothing.
        enqueue(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)

        // Never retry or fail: the queued run waits for this one to succeed, and would fail
        // with it. Whatever was not sent goes with the next change or the periodic sync.
        try {
            runCatchingNonCancellation { TimeBlockWidgetUpdater.refresh(applicationContext) }
            upload(reader)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing is logged: a message could carry calendar names or titles.
        }
        return Result.success()
    }

    private suspend fun upload(reader: DeviceCalendarReader) {
        val config = ServerConfigStore(applicationContext).load()
        val api = EverythingApi()
        // The next trigger is only watching once this run ends, so read again after an
        // upload to pick up changes that landed meanwhile. An unchanged read sends nothing.
        var passes = 0
        do {
            val outcome = CalendarSyncRunner.syncFromContext(applicationContext, config, api, reader)
            passes += 1
        } while (outcome is CalendarSyncOutcome.Uploaded && passes < MAX_PASSES)
    }

    companion object {
        const val WORK_NAME = "everything_calendar_change_sync"
        const val UPDATE_DELAY_SECONDS = 5L
        const val MAX_DELAY_SECONDS = 60L
        private const val MAX_PASSES = 3

        /** Starts watching the calendar provider. Safe to call often; no permission, no work. */
        fun arm(context: Context) {
            if (!DeviceCalendarReader(context).hasPermission()) return
            enqueue(context, ExistingWorkPolicy.KEEP)
        }

        private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                .setTriggerContentUpdateDelay(UPDATE_DELAY_SECONDS, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(MAX_DELAY_SECONDS, TimeUnit.SECONDS)
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                policy,
                OneTimeWorkRequestBuilder<CalendarChangeWorker>()
                    .setConstraints(constraints)
                    .build(),
            )
        }
    }
}
