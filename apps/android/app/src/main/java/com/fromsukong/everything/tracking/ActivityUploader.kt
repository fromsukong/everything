package com.fromsukong.everything.tracking

import android.content.Context
import androidx.work.BackoffPolicy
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
import com.fromsukong.everything.sync.SyncWorker
import java.util.concurrent.TimeUnit

data class ActivityUploadResult(
    val uploadedCount: Int = 0,
    val serverNotReady: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Uploads queued [com.fromsukong.everything.data.TrackedEventEntity] rows oldest-first in batches.
 * Never throws or logs payloads; failures leave rows queued.
 */
object ActivityUploader {
    const val ACTIVITY_UPLOAD_WORK_NAME = "everything_activity_upload"
    private const val BACKOFF_DELAY_SECONDS = 30L

    fun enqueueThrottled(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val appContext = context.applicationContext
        if (!ServerConfigStore(appContext).load().isConfigured) return
        val prefs = TrackingPrefs(appContext)
        val lastActivityMs = maxOf(prefs.getLastUploadAttemptMs(), prefs.getLastUploadEnqueuedMs())
        val elapsed = (nowMs - lastActivityMs).coerceAtLeast(0L)
        val delayMs = (TrackingRules.ACTIVITY_UPLOAD_THROTTLE_MS - elapsed).coerceAtLeast(0L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_DELAY_SECONDS,
                TimeUnit.SECONDS,
            )
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            ACTIVITY_UPLOAD_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
        prefs.setLastUploadEnqueuedMs(nowMs)
    }

    suspend fun uploadPending(
        api: EverythingApi,
        config: ServerConfig,
        dao: TrackedEventDao,
        prefs: TrackingPrefs,
        nowMs: Long = System.currentTimeMillis(),
    ): ActivityUploadResult {
        if (!config.isConfigured) return ActivityUploadResult()
        var uploaded = 0
        var anyAttempted = false

        while (true) {
            val rows = dao.listOldest(TrackingRules.MAX_BATCH_EVENTS)
            if (rows.isEmpty()) break
            anyAttempted = true
            val batch = TrackingRules.buildActivityBatch(config.deviceId, rows)
            if (batch.invalidIds.isNotEmpty()) {
                dao.deleteByIds(batch.invalidIds)
            }
            if (batch.sentIds.isEmpty()) continue

            val result = api.postActivityBatch(config, batch.json)
            if (result.isSuccess) {
                dao.deleteByIds(batch.sentIds)
                uploaded += batch.sentIds.size
                prefs.setServerNotReady(false)
                prefs.setLastSentAtMs(nowMs)
            } else {
                val err = result.exceptionOrNull()
                val notReady = err is HttpStatusException && (err.code == 404 || err.code == 403)
                if (notReady) {
                    prefs.setServerNotReady(true)
                }
                prefs.setLastUploadAttemptMs(nowMs)
                return ActivityUploadResult(
                    uploadedCount = uploaded,
                    serverNotReady = notReady,
                    failed = true,
                )
            }
        }

        if (anyAttempted) {
            prefs.setLastUploadAttemptMs(nowMs)
        }
        return ActivityUploadResult(uploadedCount = uploaded)
    }
}
