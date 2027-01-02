package com.fromsukong.everything.tracking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfigStore

/**
 * Sends queued activity apart from [com.fromsukong.everything.sync.SyncWorker], so a large backlog
 * never delays money alerts or task edits.
 */
class ActivityUploadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val result = ActivityUploader.uploadPending(
            api = EverythingApi(),
            config = ServerConfigStore(applicationContext).load(),
            dao = EverythingDatabase.getInstance(applicationContext).trackedEventDao(),
            prefs = TrackingPrefs(applicationContext),
        )
        if (result.moreRemaining) ActivityUploader.enqueueRemaining(applicationContext)
        // A failure leaves the rows queued; the next event or periodic sync tries again.
        return Result.success()
    }
}
