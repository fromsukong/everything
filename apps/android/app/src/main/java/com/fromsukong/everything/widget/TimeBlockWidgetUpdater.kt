package com.fromsukong.everything.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fromsukong.everything.data.runCatchingNonCancellation
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

class TimeBlockWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimeBlockWidget()

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        TimeBlockWidgetUpdater.cancelBoundary(context)
    }
}

/**
 * Refreshes the widget at the next start/end/midnight boundary without any exact-alarm permission.
 */
class TimeBlockWidgetWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        TimeBlockWidgetUpdater.refresh(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    }
}

object TimeBlockWidgetUpdater {
    const val BOUNDARY_WORK_NAME = "everything_time_block_widget_boundary"

    suspend fun refresh(context: Context) {
        val appContext = context.applicationContext
        runCatchingNonCancellation {
            val ids = GlanceAppWidgetManager(appContext).getGlanceIds(TimeBlockWidget::class.java)
            if (ids.isEmpty()) {
                cancelBoundary(appContext)
                return@runCatchingNonCancellation
            }
            TimeBlockWidget().updateAll(appContext)
        }
    }

    fun scheduleNextBoundary(
        context: Context,
        nextBoundaryEpochMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val delayMs = widgetBoundaryDelayMs(nextBoundaryEpochMs, nowMs)
        if (delayMs == null) {
            cancelBoundary(context)
            return
        }
        val request = OneTimeWorkRequestBuilder<TimeBlockWidgetWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                BOUNDARY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    fun cancelBoundary(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(BOUNDARY_WORK_NAME)
        }
    }
}
