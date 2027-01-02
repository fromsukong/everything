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
import androidx.work.workDataOf
import com.fromsukong.everything.calendar.CalendarChangeWorker
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.data.AddTaskItemOutboxPayload
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.DeleteHealthOutboxPayload
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.RemoveTaskItemOutboxPayload
import com.fromsukong.everything.data.RescheduleTaskOutboxPayload
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SetTaskItemDoneOutboxPayload
import com.fromsukong.everything.data.SkipBlockOutboxPayload
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TrackedEventDao
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingService
import com.fromsukong.everything.tracking.UsageCollector
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.MoneyNotificationItem
import com.fromsukong.everything.money.MoneyStatementOutboxPayload
import com.fromsukong.everything.money.PostMoneyNotificationsRequest
import com.fromsukong.everything.money.StatementImport
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.ui.SNAPSHOT_TASKS_KEY
import com.fromsukong.everything.ui.refreshBlocksSnapshot
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

data class SyncOutcome(
    val flushedCount: Int = 0,
    val shouldRetry: Boolean = false,
    val authFailed: Boolean = false,
    val errorMessage: String? = null,
    val healthError: String? = null,
    val refreshedToday: Boolean = false,
    val refreshedLists: Boolean = false,
)

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            // Re-arms the calendar watch if it was ever lost.
            runCatchingNonCancellation { CalendarChangeWorker.arm(applicationContext) }
            val isPeriodic = inputData.getBoolean(KEY_REFRESH_LISTS, false)
            val outcome = syncNow(applicationContext, forceRefreshLists = isPeriodic)
            if (outcome.shouldRetry) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "everything_periodic_sync"
        const val ONE_TIME_WORK_NAME = "everything_one_time_sync"
        const val DELAYED_COMPLETE_WORK_NAME = "everything_delayed_complete_sync"
        const val KEY_REFRESH_LISTS = "refresh_lists"
        private const val PERIODIC_INTERVAL_MINUTES = 30L
        private const val BACKOFF_DELAY_SECONDS = 30L
        private const val MAX_BATCH_SIZE = 50
        private const val MONEY_DEFER_MS = 6L * 60L * 60L * 1000L

        private val syncMutex = Mutex()

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SyncWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES,
            )
                .setInputData(workDataOf(KEY_REFRESH_LISTS to true))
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
            // Never cancel an in-flight sync run; append a follow-up run so new rows still flush.
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun enqueueDelayedComplete(context: Context, delayMs: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_SECONDS,
                    TimeUnit.SECONDS,
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                DELAYED_COMPLETE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        /**
         * Pulls incremental Health Connect data into the Room outbox, flushes queued writes
         * to `everything-server` in order, and refreshes the read-only `/v1/today` snapshot.
         */
        suspend fun syncNow(
            context: Context,
            api: EverythingApi = EverythingApi(),
            dao: OutboxDao = EverythingDatabase.getInstance(context.applicationContext).outboxDao(),
            configStore: ServerConfigStore = ServerConfigStore(context.applicationContext),
            healthReader: HealthConnectReader = HealthConnectReader(context.applicationContext),
            nowMs: Long = System.currentTimeMillis(),
            forceRefreshLists: Boolean = false,
            trackedEventDao: TrackedEventDao = EverythingDatabase.getInstance(context.applicationContext).trackedEventDao(),
        ): SyncOutcome = syncMutex.withLock {
            val trackingPrefs = TrackingPrefs(context.applicationContext)
            runCatchingNonCancellation { TrackingService.startIfEnabled(context.applicationContext) }
            if (forceRefreshLists) {
                runCatchingNonCancellation {
                    UsageCollector.collectIfGranted(context.applicationContext, trackedEventDao, trackingPrefs, nowMs)
                }
            }

            val config = configStore.load()
            if (!config.isConfigured) {
                return SyncOutcome()
            }

            // Activity has its own worker, which also collects, so neither holds this mutex.
            if (forceRefreshLists) {
                runCatchingNonCancellation {
                    if (trackingPrefs.isEnabled() || trackedEventDao.count() > 0) {
                        ActivityUploader.enqueueNow(context.applicationContext, nowMs)
                    }
                }
            }

            val healthError = ingestHealthConnect(healthReader, configStore, dao, config, nowMs)
            val flush = flushOutbox(
                dao = dao,
                api = api,
                config = config,
                nowMs = nowMs,
                filesDir = context.applicationContext.filesDir,
            )

            if (flush.authFailed) {
                return SyncOutcome(
                    flushedCount = flush.flushed,
                    shouldRetry = false,
                    authFailed = true,
                    errorMessage = flush.lastError,
                    healthError = healthError,
                    refreshedToday = false,
                )
            }

            if (flush.shouldRetry) {
                return SyncOutcome(
                    flushedCount = flush.flushed,
                    shouldRetry = true,
                    authFailed = false,
                    errorMessage = flush.lastError,
                    healthError = healthError,
                    refreshedToday = false,
                )
            }

            val todayResult = api.fetchToday(config)
            var refreshedToday = false
            var authFailed = false
            var retryNeeded = false
            var errorMessage = flush.lastError

            todayResult.onSuccess { today ->
                refreshedToday = true
                val encoded = EverythingJson.encodeToString(today)
                dao.upsertSnapshot(
                    SnapshotEntity(
                        key = EverythingDatabase.SNAPSHOT_TODAY_KEY,
                        payloadJson = encoded,
                        fetchedAtMs = nowMs,
                    ),
                )
            }.onFailure { err ->
                if (err is HttpStatusException && err.isAuthError) {
                    authFailed = true
                    errorMessage = authErrorMessage(err.code)
                } else {
                    retryNeeded = true
                    if (errorMessage == null) {
                        errorMessage = err.message ?: "Unable to reach server"
                    }
                }
            }

            val shouldRefreshLists = forceRefreshLists || flush.sentTaskOrBlock
            var refreshedLists = false
            if (!authFailed && shouldRefreshLists) {
                refreshedLists = refreshTasksAndBlocksSnapshots(api, dao, config, nowMs)
            }

            if (refreshedToday || refreshedLists) {
                runCatchingNonCancellation { ReminderScheduler.rescheduleFromDatabase(context, nowMs, dao) }
            }

            if (!authFailed && forceRefreshLists) {
                runCatchingNonCancellation {
                    CalendarSyncRunner.syncFromContext(context, config, api, nowMs = nowMs)
                }
            }

            if (refreshedToday || refreshedLists) {
                runCatchingNonCancellation { TimeBlockWidgetUpdater.refresh(context) }
            }

            SyncOutcome(
                flushedCount = flush.flushed,
                shouldRetry = retryNeeded,
                authFailed = authFailed,
                errorMessage = errorMessage,
                healthError = healthError,
                refreshedToday = refreshedToday,
                refreshedLists = refreshedLists,
            )
        }

        private fun isTaskOrBlockOutboxKind(kind: String): Boolean =
            kind == OutboxKind.CREATE_TASK ||
                kind == OutboxKind.COMPLETE_TASK ||
                kind == OutboxKind.RESCHEDULE_TASK ||
                kind == OutboxKind.PATCH_TASK ||
                kind == OutboxKind.ADD_TASK_ITEM ||
                kind == OutboxKind.SET_TASK_ITEM_DONE ||
                kind == OutboxKind.REMOVE_TASK_ITEM ||
                kind == OutboxKind.CREATE_BLOCK ||
                kind == OutboxKind.PATCH_BLOCK ||
                kind == OutboxKind.REMOVE_BLOCK ||
                kind == OutboxKind.SKIP_BLOCK

        /**
         * Best-effort refresh of tasks and blocks snapshots. Any failure is ignored so
         * background sync of today/health/money is never marked failed.
         */
        private suspend fun refreshTasksAndBlocksSnapshots(
            api: EverythingApi,
            dao: OutboxDao,
            config: ServerConfig,
            nowMs: Long,
        ): Boolean {
            var anyRefreshed = false
            runCatchingNonCancellation {
                api.listTasks(config, limit = 200).onSuccess { res ->
                    dao.upsertSnapshot(
                        SnapshotEntity(SNAPSHOT_TASKS_KEY, EverythingJson.encodeToString(res), nowMs),
                    )
                    anyRefreshed = true
                }
            }
            runCatchingNonCancellation {
                if (refreshBlocksSnapshot(api, dao, config, nowMs)) {
                    anyRefreshed = true
                }
            }
            return anyRefreshed
        }

        private suspend fun ingestHealthConnect(
            reader: HealthConnectReader,
            configStore: ServerConfigStore,
            dao: OutboxDao,
            config: ServerConfig,
            nowMs: Long,
        ): String? {
            if (reader.availability() != HealthAvailability.AVAILABLE) return null
            val perms = reader.permissionState().getOrElse { err ->
                return "Health Connect permission check failed: ${err.message ?: err::class.java.simpleName}"
            }
            if (!perms.anyGranted) return null

            val batch = reader.readIncremental(
                deviceId = config.deviceId,
                existingSleepToken = configStore.getHealthSleepChangesToken(),
                existingWeightToken = configStore.getHealthWeightChangesToken(),
            ).getOrElse { err ->
                return "Health Connect read failed: ${err.message ?: err::class.java.simpleName}"
            }

            batch.sleepItems.forEach { item ->
                dao.deleteByIdempotencyKey(HealthConnectReader.deleteSleepIdempotencyKey(item.externalId))
                dao.upsertByIdempotencyKey(
                    OutboxEntity(
                        idempotencyKey = item.idempotencyKey,
                        kind = OutboxKind.SLEEP_LOG,
                        payloadJson = EverythingJson.encodeToString(item.payload),
                        createdAtMs = nowMs,
                    ),
                )
            }
            batch.deletedSleepIds.forEach { externalId ->
                dao.deleteByIdempotencyKey(HealthConnectReader.sleepIdempotencyKey(externalId))
                dao.upsertByIdempotencyKey(
                    OutboxEntity(
                        idempotencyKey = HealthConnectReader.deleteSleepIdempotencyKey(externalId),
                        kind = OutboxKind.DELETE_HEALTH,
                        payloadJson = EverythingJson.encodeToString(
                            DeleteHealthOutboxPayload(
                                externalId = externalId,
                                deleteSleep = true,
                                deleteWeight = false,
                            ),
                        ),
                        createdAtMs = nowMs,
                    ),
                )
            }

            batch.weightItems.forEach { item ->
                dao.deleteByIdempotencyKey(HealthConnectReader.deleteWeightIdempotencyKey(item.externalId))
                dao.upsertByIdempotencyKey(
                    OutboxEntity(
                        idempotencyKey = item.idempotencyKey,
                        kind = OutboxKind.WEIGHT_LOG,
                        payloadJson = EverythingJson.encodeToString(item.payload),
                        createdAtMs = nowMs,
                    ),
                )
            }
            batch.deletedWeightIds.forEach { externalId ->
                dao.deleteByIdempotencyKey(HealthConnectReader.weightIdempotencyKey(externalId))
                dao.upsertByIdempotencyKey(
                    OutboxEntity(
                        idempotencyKey = HealthConnectReader.deleteWeightIdempotencyKey(externalId),
                        kind = OutboxKind.DELETE_HEALTH,
                        payloadJson = EverythingJson.encodeToString(
                            DeleteHealthOutboxPayload(
                                externalId = externalId,
                                deleteSleep = false,
                                deleteWeight = true,
                            ),
                        ),
                        createdAtMs = nowMs,
                    ),
                )
            }

            // Advance each changes token independently, only after its items are durably queued.
            if (batch.sleepError == null && !batch.nextSleepChangesToken.isNullOrBlank()) {
                configStore.setHealthSleepChangesToken(batch.nextSleepChangesToken)
            }
            if (batch.weightError == null && !batch.nextWeightChangesToken.isNullOrBlank()) {
                configStore.setHealthWeightChangesToken(batch.nextWeightChangesToken)
            }
            return batch.combinedError
        }

        private data class FlushResult(
            val flushed: Int,
            val shouldRetry: Boolean,
            val authFailed: Boolean,
            val lastError: String?,
            val sentTaskOrBlock: Boolean,
        )

        private suspend fun flushOutbox(
            dao: OutboxDao,
            api: EverythingApi,
            config: ServerConfig,
            nowMs: Long,
            filesDir: File,
        ): FlushResult {
            val pending = dao.listPending(nowMs = nowMs, limit = MAX_BATCH_SIZE)
            var flushed = 0
            var shouldRetry = false
            var authFailed = false
            var lastError: String? = null
            var sentTaskOrBlock = false

            for (entry in pending) {
                val isMoney = entry.kind == OutboxKind.MONEY_NOTIFICATION ||
                    entry.kind == OutboxKind.MONEY_STATEMENT
                val result = sendEntry(api, config, entry, filesDir)
                result.onSuccess {
                    dao.deleteById(entry.id)
                    if (entry.kind == OutboxKind.MONEY_STATEMENT) {
                        statementSha(entry)?.let { sha -> StatementImport.deleteStoredStatement(filesDir, sha) }
                    }
                    flushed += 1
                    if (isTaskOrBlockOutboxKind(entry.kind)) {
                        sentTaskOrBlock = true
                    }
                }.onFailure { err ->
                    when {
                        entry.kind == OutboxKind.COMPLETE_TASK &&
                            err is HttpStatusException &&
                            (err.isNotFound || err.isConflict) -> {
                            // Task was deleted or archived on server; drop silently.
                            dao.deleteById(entry.id)
                            sentTaskOrBlock = true
                        }

                        (entry.kind == OutboxKind.PATCH_BLOCK ||
                            entry.kind == OutboxKind.REMOVE_BLOCK ||
                            entry.kind == OutboxKind.SKIP_BLOCK) &&
                            err is HttpStatusException &&
                            err.isNotFound -> {
                            // Block was deleted on server; drop silently.
                            dao.deleteById(entry.id)
                            sentTaskOrBlock = true
                        }

                        isMoney && err is HttpStatusException && err.code == 403 -> {
                            dao.deferRow(entry.id, nowMs + MONEY_DEFER_MS, "Server token lacks write:money")
                        }

                        isMoney && err is HttpStatusException && err.code == 404 -> {
                            dao.deferRow(entry.id, nowMs + MONEY_DEFER_MS, "Server has no money API")
                        }

                        err is HttpStatusException && err.isAuthError -> {
                            val message = authErrorMessage(err.code)
                            dao.recordLastError(entry.id, message)
                            authFailed = true
                            lastError = message
                            shouldRetry = false
                        }

                        (err is HttpStatusException && err.isPermanentClientError) ||
                            err is SerializationException ||
                            err is IllegalArgumentException -> {
                            val message = outboxError(entry, err, permanent = true)
                            dao.markDead(entry.id, message)
                        }

                        else -> {
                            val message = outboxError(entry, err, permanent = false)
                            dao.recordFailure(entry.id, message)
                            lastError = message
                            shouldRetry = true
                        }
                    }
                }
                if (authFailed || shouldRetry) {
                    // Preserve strict FIFO ordering on transient errors and stop immediately on auth errors.
                    break
                }
            }
            return FlushResult(flushed, shouldRetry, authFailed, lastError, sentTaskOrBlock)
        }

        private fun statementSha(entry: OutboxEntity): String? =
            runCatching {
                EverythingJson.decodeFromString<MoneyStatementOutboxPayload>(entry.payloadJson).sha256
            }.getOrNull()

        private fun outboxError(entry: OutboxEntity, err: Throwable, permanent: Boolean): String {
            val isMoney = entry.kind == OutboxKind.MONEY_NOTIFICATION ||
                entry.kind == OutboxKind.MONEY_STATEMENT
            if (!isMoney) {
                return (err.message ?: err::class.java.simpleName).take(240)
            }
            return when (err) {
                is HttpStatusException ->
                    if (permanent) "Money request rejected (HTTP ${err.code})" else "Money request failed (HTTP ${err.code})"
                is SerializationException, is IllegalArgumentException -> "Money payload rejected"
                else -> if (permanent) "Money request rejected" else "Money sync failed; will retry"
            }
        }

        private suspend fun sendEntry(
            api: EverythingApi,
            config: ServerConfig,
            entry: OutboxEntity,
            filesDir: File,
        ): kotlin.Result<Unit> = runCatchingNonCancellation {
            when (entry.kind) {
                OutboxKind.CREATE_TASK -> {
                    val payload = EverythingJson.decodeFromString<CreateTaskRequest>(entry.payloadJson)
                    api.createTask(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.COMPLETE_TASK -> {
                    val payload = EverythingJson.decodeFromString<CompleteTaskOutboxPayload>(entry.payloadJson)
                    api.completeTask(
                        config = config,
                        taskId = payload.taskId,
                        idempotencyKey = entry.idempotencyKey,
                    ).getOrThrow()
                }

                OutboxKind.RESCHEDULE_TASK -> {
                    val payload = EverythingJson.decodeFromString<RescheduleTaskOutboxPayload>(entry.payloadJson)
                    api.rescheduleTask(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.PATCH_TASK -> {
                    val payload = EverythingJson.decodeFromString<PatchTaskOutboxPayload>(entry.payloadJson)
                    val initialRev = payload.expectedRev
                        ?: api.getTask(config, payload.taskId).getOrThrow().task.rev
                    val firstAttempt = api.patchTask(config, payload, initialRev, entry.idempotencyKey)
                    if (firstAttempt.isFailure && (firstAttempt.exceptionOrNull() as? HttpStatusException)?.isConflict == true) {
                        // Refetch latest task revision and retry the PATCH once.
                        val latestRev = api.getTask(config, payload.taskId).getOrThrow().task.rev
                        api.patchTask(config, payload, latestRev, entry.idempotencyKey).getOrThrow()
                    } else {
                        firstAttempt.getOrThrow()
                    }
                }

                OutboxKind.ADD_TASK_ITEM -> {
                    val payload = EverythingJson.decodeFromString<AddTaskItemOutboxPayload>(entry.payloadJson)
                    api.addTaskItem(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.SET_TASK_ITEM_DONE -> {
                    val payload = EverythingJson.decodeFromString<SetTaskItemDoneOutboxPayload>(entry.payloadJson)
                    api.setTaskItemDone(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.REMOVE_TASK_ITEM -> {
                    val payload = EverythingJson.decodeFromString<RemoveTaskItemOutboxPayload>(entry.payloadJson)
                    api.removeTaskItem(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.CREATE_BLOCK -> {
                    val payload = EverythingJson.decodeFromString<CreateBlockRequest>(entry.payloadJson)
                    api.createBlock(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.PATCH_BLOCK -> {
                    val payload = EverythingJson.decodeFromString<PatchBlockOutboxPayload>(entry.payloadJson)
                    api.patchBlock(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.REMOVE_BLOCK -> {
                    val payload = EverythingJson.decodeFromString<RemoveBlockOutboxPayload>(entry.payloadJson)
                    api.removeBlock(config, payload.blockId, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.SKIP_BLOCK -> {
                    val payload = EverythingJson.decodeFromString<SkipBlockOutboxPayload>(entry.payloadJson)
                    api.skipBlock(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.SLEEP_LOG -> {
                    val payload = EverythingJson.decodeFromString<SleepLogRequest>(entry.payloadJson)
                        .copy(deviceId = config.deviceId)
                    api.postSleep(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.WEIGHT_LOG -> {
                    val payload = EverythingJson.decodeFromString<WeightLogRequest>(entry.payloadJson)
                        .copy(deviceId = config.deviceId)
                    api.postWeight(config, payload, entry.idempotencyKey).getOrThrow()
                }

                OutboxKind.DELETE_HEALTH -> {
                    val payload = EverythingJson.decodeFromString<DeleteHealthOutboxPayload>(entry.payloadJson)
                    if (payload.deleteSleep) {
                        api.deleteSleep(config, config.deviceId, payload.externalId).getOrThrow()
                    }
                    if (payload.deleteWeight) {
                        api.deleteWeight(config, config.deviceId, payload.externalId).getOrThrow()
                    }
                }

                OutboxKind.MONEY_NOTIFICATION -> {
                    val item = EverythingJson.decodeFromString<MoneyNotificationItem>(entry.payloadJson)
                    api.postMoneyNotifications(
                        config = config,
                        payload = PostMoneyNotificationsRequest(
                            deviceId = config.deviceId,
                            items = listOf(item),
                        ),
                        idempotencyKey = entry.idempotencyKey,
                    ).getOrThrow()
                }

                OutboxKind.MONEY_STATEMENT -> {
                    val ref = EverythingJson.decodeFromString<MoneyStatementOutboxPayload>(entry.payloadJson)
                    if (!StatementImport.isValidSha256(ref.sha256)) {
                        throw IllegalArgumentException("Invalid statement reference")
                    }
                    val stored = StatementImport.readStoredRequest(filesDir, ref.sha256)
                        ?: throw IllegalArgumentException("Statement file missing")
                    api.postMoneyStatement(
                        config = config,
                        payload = stored.copy(deviceId = config.deviceId),
                        idempotencyKey = entry.idempotencyKey,
                    ).getOrThrow()
                }

                else -> throw IllegalArgumentException("Unknown outbox kind: ${entry.kind}")
            }
            Unit
        }

        private fun authErrorMessage(code: Int): String =
            "Check your server token (HTTP $code)"
    }
}
