package com.fromsukong.everything.health

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.time.TimeRangeFilter
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.data.runCatchingNonCancellation
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

enum class HealthAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE,
}

data class HealthPermissionState(
    val sleepGranted: Boolean = false,
    val weightGranted: Boolean = false,
    val backgroundSupported: Boolean = false,
    val backgroundGranted: Boolean = false,
) {
    val anyGranted: Boolean get() = sleepGranted || weightGranted
    val allGranted: Boolean get() = sleepGranted && weightGranted
}

data class SleepSyncItem(
    val externalId: String,
    val idempotencyKey: String,
    val payload: SleepLogRequest,
)

data class WeightSyncItem(
    val externalId: String,
    val idempotencyKey: String,
    val payload: WeightLogRequest,
)

data class HealthSyncBatch(
    val sleepItems: List<SleepSyncItem> = emptyList(),
    val weightItems: List<WeightSyncItem> = emptyList(),
    val deletedSleepIds: List<String> = emptyList(),
    val deletedWeightIds: List<String> = emptyList(),
    val nextSleepChangesToken: String? = null,
    val nextWeightChangesToken: String? = null,
    val sleepError: String? = null,
    val weightError: String? = null,
) {
    val combinedError: String?
        get() = listOfNotNull(
            sleepError?.let { "Sleep read failed: $it" },
            weightError?.let { "Weight read failed: $it" },
        ).joinToString(" · ").ifEmpty { null }
}

interface HealthConnectGateway {
    fun availability(): HealthAvailability
    suspend fun getGrantedPermissions(): Set<String>
    fun isBackgroundReadSupported(): Boolean
    suspend fun getChangesToken(recordType: KClass<out Record>): String
    suspend fun getChanges(token: String): ChangesResponse
    suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T>
}

private class AndroidHealthConnectGateway(
    context: Context,
) : HealthConnectGateway {
    private val appContext = context.applicationContext

    override fun availability(): HealthAvailability =
        when (HealthConnectClient.getSdkStatus(appContext)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
            else -> HealthAvailability.UNAVAILABLE
        }

    override suspend fun getGrantedPermissions(): Set<String> {
        val client = requireClient()
        return client.permissionController.getGrantedPermissions()
    }

    override fun isBackgroundReadSupported(): Boolean {
        val client = getClientOrNull() ?: return false
        return runCatchingNonCancellation {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
    }

    override suspend fun getChangesToken(recordType: KClass<out Record>): String =
        requireClient().getChangesToken(ChangesTokenRequest(recordTypes = setOf(recordType)))

    override suspend fun getChanges(token: String): ChangesResponse =
        requireClient().getChanges(token)

    override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T> =
        requireClient().readRecords(request)

    private fun getClientOrNull(): HealthConnectClient? {
        if (availability() != HealthAvailability.AVAILABLE) return null
        return runCatchingNonCancellation { HealthConnectClient.getOrCreate(appContext) }.getOrNull()
    }

    private fun requireClient(): HealthConnectClient =
        getClientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
}

open class HealthConnectReader(
    private val gateway: HealthConnectGateway,
    private val clock: () -> Instant = Instant::now,
) {
    constructor(context: Context) : this(AndroidHealthConnectGateway(context))

    open fun availability(): HealthAvailability = gateway.availability()

    open suspend fun permissionState(): Result<HealthPermissionState> = runCatchingNonCancellation {
        if (availability() != HealthAvailability.AVAILABLE) {
            return@runCatchingNonCancellation HealthPermissionState()
        }
        val granted = gateway.getGrantedPermissions()
        val bgSupported = gateway.isBackgroundReadSupported()
        HealthPermissionState(
            sleepGranted = SLEEP_PERMISSION in granted,
            weightGranted = WEIGHT_PERMISSION in granted,
            backgroundSupported = bgSupported,
            backgroundGranted = bgSupported && BACKGROUND_READ_PERMISSION in granted,
        )
    }

    suspend fun hasAllPermissions(): Boolean =
        permissionState().getOrNull()?.allGranted == true

    fun requestablePermissions(): Set<String> =
        if (availability() == HealthAvailability.AVAILABLE && gateway.isBackgroundReadSupported()) {
            REQUIRED_PERMISSIONS + BACKGROUND_READ_PERMISSION
        } else {
            REQUIRED_PERMISSIONS
        }

    fun settingsIntent(): Intent =
        Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

    /**
     * Reads sleep sessions and weight entries independently using separate Health Connect
     * changes tokens. Falls back to a 30-day window on first run or token expiry.
     * Read errors are captured per record type rather than swallowed.
     */
    open suspend fun readIncremental(
        deviceId: String,
        existingSleepToken: String?,
        existingWeightToken: String?,
        lookbackDays: Long = DEFAULT_LOOKBACK_DAYS,
    ): Result<HealthSyncBatch> = runCatchingNonCancellation {
        if (availability() != HealthAvailability.AVAILABLE) {
            return@runCatchingNonCancellation HealthSyncBatch(
                nextSleepChangesToken = existingSleepToken,
                nextWeightChangesToken = existingWeightToken,
            )
        }
        val granted = gateway.getGrantedPermissions()
        val sleepGranted = SLEEP_PERMISSION in granted
        val weightGranted = WEIGHT_PERMISSION in granted

        val sleepResult = if (sleepGranted) {
            runCatchingNonCancellation {
                readTypeIncremental(
                    recordType = SleepSessionRecord::class,
                    existingToken = existingSleepToken,
                    lookbackDays = lookbackDays,
                    mapUpsert = { record ->
                        (record as? SleepSessionRecord)?.let { sleepRecordToSyncItem(it, deviceId) }
                    },
                )
            }
        } else {
            null
        }

        val weightResult = if (weightGranted) {
            runCatchingNonCancellation {
                readTypeIncremental(
                    recordType = WeightRecord::class,
                    existingToken = existingWeightToken,
                    lookbackDays = lookbackDays,
                    mapUpsert = { record ->
                        (record as? WeightRecord)?.let { weightRecordToSyncItem(it, deviceId) }
                    },
                )
            }
        } else {
            null
        }

        val sleepData = sleepResult?.getOrNull()
        val weightData = weightResult?.getOrNull()

        HealthSyncBatch(
            sleepItems = sleepData?.upserts.orEmpty(),
            weightItems = weightData?.upserts.orEmpty(),
            deletedSleepIds = sleepData?.deletedIds.orEmpty(),
            deletedWeightIds = weightData?.deletedIds.orEmpty(),
            nextSleepChangesToken = if (sleepData != null) sleepData.nextToken else existingSleepToken,
            nextWeightChangesToken = if (weightData != null) weightData.nextToken else existingWeightToken,
            sleepError = sleepResult?.exceptionOrNull()?.let { it.message ?: it::class.java.simpleName },
            weightError = weightResult?.exceptionOrNull()?.let { it.message ?: it::class.java.simpleName },
        )
    }

    private data class TypeBatch<T>(
        val upserts: List<T>,
        val deletedIds: List<String>,
        val nextToken: String,
    )

    private suspend fun <R : Record, T> readTypeIncremental(
        recordType: KClass<R>,
        existingToken: String?,
        lookbackDays: Long,
        mapUpsert: (Record) -> T?,
    ): TypeBatch<T> {
        if (!existingToken.isNullOrBlank()) {
            val incremental = readFromChangesToken(existingToken, mapUpsert)
            if (incremental != null) return incremental
        }
        return readWindow(recordType, lookbackDays, mapUpsert)
    }

    private suspend fun <T> readFromChangesToken(
        initialToken: String,
        mapUpsert: (Record) -> T?,
    ): TypeBatch<T>? {
        // Changes arrive oldest first, so the latest one for a record id wins.
        val upserts = mutableListOf<Pair<String, T>>()
        val deletedIds = linkedSetOf<String>()
        var token = initialToken

        do {
            val response = gateway.getChanges(token)
            if (response.changesTokenExpired) return null
            for (change in response.changes) {
                when (change) {
                    is UpsertionChange -> mapUpsert(change.record)?.let { item ->
                        val id = change.record.metadata.id.trim()
                        deletedIds.remove(id)
                        upserts.add(id to item)
                    }
                    is DeletionChange -> {
                        val id = change.recordId.trim()
                        if (id.isNotEmpty()) {
                            upserts.removeAll { it.first == id }
                            deletedIds.add(id)
                        }
                    }
                }
            }
            token = response.nextChangesToken
        } while (response.hasMore)

        return TypeBatch(
            upserts = upserts.map { it.second },
            deletedIds = deletedIds.toList(),
            nextToken = token,
        )
    }

    private suspend fun <R : Record, T> readWindow(
        recordType: KClass<R>,
        lookbackDays: Long,
        mapUpsert: (Record) -> T?,
    ): TypeBatch<T> {
        // Acquire the token before reading so changes arriving mid-read are captured next sync.
        val nextToken = gateway.getChangesToken(recordType)
        val now = clock()
        val windowStart = now.minus(Duration.ofDays(lookbackDays.coerceIn(1L, 90L)))
        val range = TimeRangeFilter.between(windowStart, now)

        val upserts = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = gateway.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = range,
                    pageToken = pageToken,
                ),
            )
            response.records.forEach { record -> mapUpsert(record)?.let(upserts::add) }
            pageToken = response.pageToken
        } while (pageToken != null)

        return TypeBatch(
            upserts = upserts,
            deletedIds = emptyList(),
            nextToken = nextToken,
        )
    }

    companion object {
        const val DEFAULT_LOOKBACK_DAYS = 30L
        const val SOURCE_HEALTH_CONNECT = "health_connect"

        val SLEEP_PERMISSION: String = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val WEIGHT_PERMISSION: String = HealthPermission.getReadPermission(WeightRecord::class)
        val BACKGROUND_READ_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

        val REQUIRED_PERMISSIONS: Set<String> = setOf(
            SLEEP_PERMISSION,
            WEIGHT_PERMISSION,
        )

        fun sleepIdempotencyKey(externalId: String): String = "hc:sleep:$externalId"
        fun weightIdempotencyKey(externalId: String): String = "hc:weight:$externalId"
        fun deleteSleepIdempotencyKey(externalId: String): String = "hc:delete:sleep:$externalId"
        fun deleteWeightIdempotencyKey(externalId: String): String = "hc:delete:weight:$externalId"

        internal fun sleepRecordToSyncItem(record: SleepSessionRecord, deviceId: String): SleepSyncItem {
            val externalId = record.metadata.id.trim().ifEmpty { "${record.startTime}_${record.endTime}" }
            return SleepSyncItem(
                externalId = externalId,
                idempotencyKey = sleepIdempotencyKey(externalId),
                payload = SleepLogRequest(
                    deviceId = deviceId,
                    externalId = externalId,
                    startIso = record.startTime.toString(),
                    endIso = record.endTime.toString(),
                    awakeMinutes = computeAwakeMinutes(record.stages),
                    deepMinutes = computeStageMinutes(record.stages, SleepSessionRecord.STAGE_TYPE_DEEP),
                    remMinutes = computeStageMinutes(record.stages, SleepSessionRecord.STAGE_TYPE_REM),
                    source = SOURCE_HEALTH_CONNECT,
                ),
            )
        }

        internal fun weightRecordToSyncItem(record: WeightRecord, deviceId: String): WeightSyncItem {
            val externalId = record.metadata.id.trim().ifEmpty { record.time.toString() }
            return WeightSyncItem(
                externalId = externalId,
                idempotencyKey = weightIdempotencyKey(externalId),
                payload = WeightLogRequest(
                    deviceId = deviceId,
                    externalId = externalId,
                    valueNum = record.weight.inKilograms,
                    unit = "kg",
                    measuredAt = record.time.toString(),
                    source = SOURCE_HEALTH_CONNECT,
                ),
            )
        }

        internal fun computeAwakeMinutes(stages: List<SleepSessionRecord.Stage>): Int? {
            if (stages.isEmpty()) return null
            val total = stages
                .filter {
                    it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_OUT_OF_BED
                }
                .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0L) }
            return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        internal fun computeStageMinutes(stages: List<SleepSessionRecord.Stage>, stageType: Int): Int? {
            if (stages.isEmpty()) return null
            val total = stages
                .filter { it.stage == stageType }
                .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0L) }
            return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
    }
}
