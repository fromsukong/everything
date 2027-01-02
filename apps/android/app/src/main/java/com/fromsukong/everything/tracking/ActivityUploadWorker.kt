package com.fromsukong.everything.tracking

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.runCatchingNonCancellation

/**
 * Collects the phone sources, then sends queued activity. Both run apart from
 * [com.fromsukong.everything.sync.SyncWorker], so neither delays money alerts or task edits.
 */
class ActivityUploadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val dao = EverythingDatabase.getInstance(applicationContext).trackedEventDao()
        // Not logged and not fatal: what could not be read is tried again on the next run.
        runCatchingNonCancellation { PhoneSourceCollector(applicationContext, dao).collect() }
        val result = ActivityUploader.uploadPending(
            api = EverythingApi(),
            config = ServerConfigStore(applicationContext).load(),
            dao = dao,
            prefs = TrackingPrefs(applicationContext),
        )
        if (result.moreRemaining) ActivityUploader.enqueueRemaining(applicationContext)
        // A failure leaves the rows queued; the next event or periodic sync tries again.
        return Result.success()
    }
}
