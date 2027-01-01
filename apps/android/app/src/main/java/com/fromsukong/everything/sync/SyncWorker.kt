package com.fromsukong.everything.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

data class SyncOutcome(
    val flushedCount: Int = 0,
    val shouldRetry: Boolean = false,
    val errorMessage: String? = null,
    val refreshedToday: Boolean = false,
)

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val outcome = syncNow(applicationContext)
        return if (outcome.shouldRetry) Result.retry() else Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "everything_periodic_sync"
        private const val ONE_TIME_WORK_NAME = "everything_one_time_sync"
        private const val PERIODIC_INTERVAL_MINUTES = 30L
        private const val BACKOFF_DELAY_SECONDS = 30L
        private const val MAX_BATCH_SIZE = 50

        private val syncMutex = Mutex()

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SyncWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun enqueueOneTime(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        /**
         * Pulls incremental Health Connect data into the Room outbox, flushes queued writes
         * to `everything-server`, and refreshes the read-only `/v1/today` snapshot.
         */
        suspend fun syncNow(
            context: Context,
            api: EverythingApi = EverythingApi(),
        ): SyncOutcome = syncMutex.withLock {
            val appContext = context.applicationContext
            val configStore = ServerConfigStore(appContext)
            val config = configStore.load()
            if (!config.isConfigured) {
                return SyncOutcome(errorMessage = null)
            }

            val dao = EverythingDatabase.getInstance(appContext).outboxDao()
            ingestHealthConnect(appContext, configStore, dao, config)

            val (flushedCount, shouldRetry, flushError) = flushOutbox(dao, api, config)
            val todayResult = api.fetchToday(config)
            val refreshedToday = todayResult.isSuccess
            var errorMessage = flushError
            var retryNeeded = shouldRetry

            todayResult.onSuccess { today ->
                val encoded = EverythingJson.encodeToString(today)
                dao.upsertSnapshot(
                    SnapshotEntity(
                        key = EverythingDatabase.SNAPSHOT_TODAY_KEY,
                        payloadJson = encoded,
                        fetchedAtMs = System.currentTimeMillis(),
                    ),
                )
            }.onFailure { err ->
                retryNeeded = true
                if (errorMessage == null) {
                    errorMessage = err.message ?: "Unable to reach server"
                }
            }

            SyncOutcome(
                flushedCount = flushedCount,
                shouldRetry = retryNeeded,
                errorMessage = errorMessage,
                refreshedToday = refreshedToday,
            )
        }

        private suspend fun ingestHealthConnect(
            context: Context,
            configStore: ServerConfigStore,
            dao: OutboxDao,
            config: ServerConfig,
        ) {
            val reader = HealthConnectReader(context)
            if (reader.availability() != HealthAvailability.AVAILABLE) return
            if (!reader.hasAllPermissions()) return

            val batch = reader.readIncremental(
                deviceId = config.deviceId,
                existingToken = configStore.getHealthChangesToken(),
            ).getOrNull() ?: return

            val nowMs = System.currentTimeMillis()
            batch.sleepItems.forEach { item ->
                dao.insertIgnore(
                    OutboxEntity(
                        idempotencyKey = item.idempotencyKey,
                        kind = OutboxKind.SLEEP_LOG,
                        payloadJson = EverythingJson.encodeToString(item.payload),
                        createdAtMs = nowMs,
                    ),
                )
            }
            batch.weightItems.forEach { item ->
                dao.insertIgnore(
                    OutboxEntity(
                        idempotencyKey = item.idempotencyKey,
                        kind = OutboxKind.WEIGHT_LOG,
                        payloadJson = EverythingJson.encodeToString(item.payload),
                        createdAtMs = nowMs,
                    ),
                )
            }
            // Advance the changes token only after items are durably queued in Room.
            if (!batch.nextChangesToken.isNullOrBlank()) {
                configStore.setHealthChangesToken(batch.nextChangesToken)
            }
        }

        private suspend fun flushOutbox(
            dao: OutboxDao,
            api: EverythingApi,
            config: ServerConfig,
        ): Triple<Int, Boolean, String?> {
            val pending = dao.listPending(MAX_BATCH_SIZE)
            var flushed = 0
            var shouldRetry = false
            var lastError: String? = null

            for (entry in pending) {
                val result = sendEntry(api, config, entry)
                result.onSuccess {
                    dao.deleteById(entry.id)
                    flushed += 1
                }.onFailure { err ->
                    if (entry.kind == OutboxKind.COMPLETE_TASK && err is HttpStatusException && err.isConflict) {
                        // Server is authoritative; drop stale complete and let /v1/today refresh state.
                        dao.deleteById(entry.id)
                    } else {
                        val message = (err.message ?: err::class.java.simpleName).take(240)
                        dao.recordFailure(entry.id, message)
                        lastError = message
                        if (err !is HttpStatusException || err.isRetryable) {
                            shouldRetry = true
                        }
                    }
                }
            }
            return Triple(flushed, shouldRetry, lastError)
        }

        private suspend fun sendEntry(
            api: EverythingApi,
            config: ServerConfig,
            entry: OutboxEntity,
        ): kotlin.Result<Unit> = when (entry.kind) {
            OutboxKind.CREATE_TASK -> runCatching {
                EverythingJson.decodeFromString<CreateTaskRequest>(entry.payloadJson)
            }.mapCatching { payload ->
                api.createTask(config, payload, entry.idempotencyKey).getOrThrow()
            }.map { Unit }

            OutboxKind.COMPLETE_TASK -> runCatching {
                EverythingJson.decodeFromString<CompleteTaskOutboxPayload>(entry.payloadJson)
            }.mapCatching { payload ->
                api.completeTask(
                    config = config,
                    taskId = payload.taskId,
                    expectedRev = payload.expectedRev,
                    idempotencyKey = entry.idempotencyKey,
                ).getOrThrow()
            }.map { Unit }

            OutboxKind.SLEEP_LOG -> runCatching {
                EverythingJson.decodeFromString<SleepLogRequest>(entry.payloadJson)
            }.mapCatching { payload ->
                api.postSleep(config, payload, entry.idempotencyKey).getOrThrow()
            }

            OutboxKind.WEIGHT_LOG -> runCatching {
                EverythingJson.decodeFromString<WeightLogRequest>(entry.payloadJson)
            }.mapCatching { payload ->
                api.postWeight(config, payload, entry.idempotencyKey).getOrThrow()
            }

            else -> kotlin.Result.failure(IllegalArgumentException("Unknown outbox kind: ${entry.kind}"))
        }
    }
}
