package com.fromsukong.everything.health

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.WeightLogRequest
import java.time.Duration
import java.time.Instant

enum class HealthAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE,
}

data class SleepSyncItem(
    val idempotencyKey: String,
    val payload: SleepLogRequest,
)

data class WeightSyncItem(
    val idempotencyKey: String,
    val payload: WeightLogRequest,
)

data class HealthSyncBatch(
    val sleepItems: List<SleepSyncItem>,
    val weightItems: List<WeightSyncItem>,
    val nextChangesToken: String?,
)

class HealthConnectReader(
    private val context: Context,
) {
    private val appContext: Context = context.applicationContext

    fun availability(): HealthAvailability =
        when (HealthConnectClient.getSdkStatus(appContext)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
            else -> HealthAvailability.UNAVAILABLE
        }

    suspend fun hasAllPermissions(): Boolean {
        val client = getClientOrNull() ?: return false
        return runCatching {
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(REQUIRED_PERMISSIONS)
        }.getOrDefault(false)
    }

    fun settingsIntent(): Intent =
        Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

    /**
     * Reads sleep sessions and weight entries incrementally via Health Connect changes tokens.
     * Falls back to a 14-day window when no token is stored or the stored token has expired.
     */
    suspend fun readIncremental(
        deviceId: String,
        existingToken: String?,
        lookbackDays: Long = DEFAULT_LOOKBACK_DAYS,
    ): Result<HealthSyncBatch> = runCatching {
        val client = getClientOrNull()
            ?: return@runCatching HealthSyncBatch(emptyList(), emptyList(), existingToken)
        val granted = client.permissionController.getGrantedPermissions()
        if (!granted.containsAll(REQUIRED_PERMISSIONS)) {
            return@runCatching HealthSyncBatch(emptyList(), emptyList(), existingToken)
        }

        if (!existingToken.isNullOrBlank()) {
            val incremental = readFromChangesToken(client, deviceId, existingToken)
            if (incremental != null) return@runCatching incremental
        }

        readWindow(client, deviceId, lookbackDays)
    }

    private suspend fun readFromChangesToken(
        client: HealthConnectClient,
        deviceId: String,
        initialToken: String,
    ): HealthSyncBatch? {
        val sleepItems = mutableListOf<SleepSyncItem>()
        val weightItems = mutableListOf<WeightSyncItem>()
        var token = initialToken

        do {
            val response = client.getChanges(token)
            if (response.changesTokenExpired) return null
            for (change in response.changes) {
                if (change is UpsertionChange) {
                    when (val record = change.record) {
                        is SleepSessionRecord -> sleepItems.add(record.toSyncItem(deviceId))
                        is WeightRecord -> weightItems.add(record.toSyncItem(deviceId))
                    }
                }
            }
            token = response.nextChangesToken
        } while (response.hasMore)

        return HealthSyncBatch(
            sleepItems = sleepItems,
            weightItems = weightItems,
            nextChangesToken = token,
        )
    }

    private suspend fun readWindow(
        client: HealthConnectClient,
        deviceId: String,
        lookbackDays: Long,
    ): HealthSyncBatch {
        // Acquire the token before reading so changes arriving mid-read are captured next sync.
        val nextToken = client.getChangesToken(
            ChangesTokenRequest(recordTypes = RECORD_TYPES),
        )
        val now = Instant.now()
        val windowStart = now.minus(Duration.ofDays(lookbackDays.coerceIn(1L, 90L)))
        val range = TimeRangeFilter.between(windowStart, now)

        val sleepItems = mutableListOf<SleepSyncItem>()
        var sleepPageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = range,
                    pageToken = sleepPageToken,
                ),
            )
            response.records.forEach { sleepItems.add(it.toSyncItem(deviceId)) }
            sleepPageToken = response.pageToken
        } while (sleepPageToken != null)

        val weightItems = mutableListOf<WeightSyncItem>()
        var weightPageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = WeightRecord::class,
                    timeRangeFilter = range,
                    pageToken = weightPageToken,
                ),
            )
            response.records.forEach { weightItems.add(it.toSyncItem(deviceId)) }
            weightPageToken = response.pageToken
        } while (weightPageToken != null)

        return HealthSyncBatch(
            sleepItems = sleepItems,
            weightItems = weightItems,
            nextChangesToken = nextToken,
        )
    }

    private fun SleepSessionRecord.toSyncItem(deviceId: String): SleepSyncItem {
        val deepMinutes = stageMinutes(SleepSessionRecord.STAGE_TYPE_DEEP)
        val remMinutes = stageMinutes(SleepSessionRecord.STAGE_TYPE_REM)
        val recordKey = metadata.id.ifBlank { "${startTime}_${endTime}" }
        return SleepSyncItem(
            idempotencyKey = "hc:sleep:$recordKey:$endTime",
            payload = SleepLogRequest(
                deviceId = deviceId,
                startIso = startTime.toString(),
                endIso = endTime.toString(),
                deepMinutes = deepMinutes,
                remMinutes = remMinutes,
                source = SOURCE_HEALTH_CONNECT,
            ),
        )
    }

    private fun SleepSessionRecord.stageMinutes(stageType: Int): Int? {
        if (stages.isEmpty()) return null
        val total = stages
            .filter { it.stage == stageType }
            .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0L) }
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun WeightRecord.toSyncItem(deviceId: String): WeightSyncItem {
        val recordKey = metadata.id.ifBlank { time.toString() }
        return WeightSyncItem(
            idempotencyKey = "hc:weight:$recordKey:$time",
            payload = WeightLogRequest(
                deviceId = deviceId,
                valueNum = weight.inKilograms,
                unit = "kg",
                measuredAt = time.toString(),
                source = SOURCE_HEALTH_CONNECT,
            ),
        )
    }

    private fun getClientOrNull(): HealthConnectClient? {
        if (availability() != HealthAvailability.AVAILABLE) return null
        return runCatching { HealthConnectClient.getOrCreate(appContext) }.getOrNull()
    }

    companion object {
        private const val DEFAULT_LOOKBACK_DAYS = 14L
        private const val SOURCE_HEALTH_CONNECT = "health_connect"

        private val RECORD_TYPES = setOf(
            SleepSessionRecord::class,
            WeightRecord::class,
        )

        val REQUIRED_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
        )
    }
}
