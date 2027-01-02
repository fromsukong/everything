package com.fromsukong.everything.tracking

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TrackedEventDao
import java.util.concurrent.TimeUnit

data class ActivityUploadResult(
    val uploadedCount: Int = 0,
    val serverNotReady: Boolean = false,
    val failed: Boolean = false,
    /** The run reached its batch cap and rows are still queued. */
    val moreRemaining: Boolean = false,
)

/**
 * Queues [ActivityUploadWorker] and uploads queued [com.fromsukong.everything.data.TrackedEventEntity]
 * rows oldest-first in batches. Never logs payloads; failures leave rows queued.
 */
object ActivityUploader {
    const val ACTIVITY_UPLOAD_WORK_NAME = "everything_activity_upload"

    /** Event trigger: waits out the rest of the throttle window. */
    fun enqueueThrottled(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        if (!mayEnqueue(appContext, nowMs)) return
        val prefs = TrackingPrefs(appContext)
        val lastActivityMs = maxOf(prefs.getLastUploadAttemptMs(), prefs.getLastUploadEnqueuedMs())
        val elapsed = (nowMs - lastActivityMs).coerceAtLeast(0L)
        val delayMs = (TrackingRules.ACTIVITY_UPLOAD_THROTTLE_MS - elapsed).coerceAtLeast(0L)
        enqueue(appContext, delayMs, ExistingWorkPolicy.KEEP)
        prefs.setLastUploadEnqueuedMs(nowMs)
    }

    /** Periodic sync and new settings: no delay, unless a run is already queued. */
    fun enqueueNow(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        if (!mayEnqueue(appContext, nowMs)) return
        enqueue(appContext, 0L, ExistingWorkPolicy.KEEP)
    }

    /** The worker's follow-up for a backlog. Appended, so the running request does not swallow it. */
    fun enqueueRemaining(context: Context) {
        enqueue(context.applicationContext, 0L, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun mayEnqueue(context: Context, nowMs: Long): Boolean =
        ServerConfigStore(context).load().isConfigured && !TrackingPrefs(context).isUploadBackingOff(nowMs)

    private fun enqueue(context: Context, delayMs: Long, policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<ActivityUploadWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ACTIVITY_UPLOAD_WORK_NAME, policy, request)
    }

    /** Sends at most [TrackingRules.MAX_BATCHES_PER_RUN] batches, and nothing while backing off. */
    suspend fun uploadPending(
        api: EverythingApi,
        config: ServerConfig,
        dao: TrackedEventDao,
        prefs: TrackingPrefs,
        nowMs: Long = System.currentTimeMillis(),
    ): ActivityUploadResult {
        if (!config.isConfigured) return ActivityUploadResult()
        if (prefs.isUploadBackingOff(nowMs)) return ActivityUploadResult(serverNotReady = true)
        var uploaded = 0
        var batches = 0

        while (batches < TrackingRules.MAX_BATCHES_PER_RUN) {
            val rows = dao.listOldest(TrackingRules.MAX_BATCH_EVENTS)
            if (rows.isEmpty()) break
            batches += 1
            val batch = TrackingRules.buildActivityBatch(config.deviceId, rows)
            if (batch.invalidIds.isNotEmpty()) {
                dao.deleteByIds(batch.invalidIds)
            }
            if (batch.sentIds.isEmpty()) continue

            val result = api.postActivityBatch(config, batch.json)
            if (result.isSuccess) {
                // Status first: the screen re-reads it when the queued count changes.
                prefs.setServerNotReady(false)
                prefs.setLastSentAtMs(nowMs)
                dao.deleteByIds(batch.sentIds)
                uploaded += batch.sentIds.size
            } else {
                val err = result.exceptionOrNull()
                val notReady = err is HttpStatusException && (err.code == 404 || err.code == 403)
                if (notReady) {
                    prefs.setServerNotReady(true, nowMs)
                }
                prefs.setLastUploadAttemptMs(nowMs)
                return ActivityUploadResult(
                    uploadedCount = uploaded,
                    serverNotReady = notReady,
                    failed = true,
                )
            }
        }

        if (batches > 0) {
            prefs.setLastUploadAttemptMs(nowMs)
        }
        return ActivityUploadResult(
            uploadedCount = uploaded,
            moreRemaining = batches >= TrackingRules.MAX_BATCHES_PER_RUN && dao.count() > 0,
        )
    }
}
