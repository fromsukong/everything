package com.fromsukong.everything.tracking

import android.annotation.SuppressLint
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.aggregate.AggregationResultGroupedByDuration
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.health.HealthAvailability
import java.time.Duration
import java.time.Instant

object HealthActivityPermissions {
    val STEPS: String = HealthPermission.getReadPermission(StepsRecord::class)
    val HEART_RATE: String = HealthPermission.getReadPermission(HeartRateRecord::class)
    val EXERCISE: String = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val DISTANCE: String = HealthPermission.getReadPermission(DistanceRecord::class)
    val ENERGY: String = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
    val BACKGROUND: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    fun requestable(backgroundSupported: Boolean): Set<String> {
        val reads = setOf(STEPS, HEART_RATE, EXERCISE, DISTANCE, ENERGY)
        return if (backgroundSupported) reads + BACKGROUND else reads
    }

    /** Distance and energy only add detail to a workout, so the row does not wait for them. */
    fun isAllowed(granted: Set<String>, backgroundSupported: Boolean): Boolean =
        STEPS in granted && HEART_RATE in granted && EXERCISE in granted &&
            (!backgroundSupported || BACKGROUND in granted)
}

/** The Health Connect reads used for activity. Sleep and weight have their own reader. */
interface HealthActivityGateway {
    fun availability(): HealthAvailability
    fun isBackgroundReadSupported(): Boolean
    suspend fun grantedPermissions(): Set<String>

    /** 15-minute buckets starting at [fromMs]. Health Connect merges what several apps recorded. */
    suspend fun steps(fromMs: Long, toMs: Long): List<StepsBucket>
    suspend fun heartRate(fromMs: Long, toMs: Long): List<HeartRateBucket>
    suspend fun exercise(fromMs: Long, toMs: Long): List<ExerciseItem>
    suspend fun exerciseTotals(startMs: Long, endMs: Long, distance: Boolean, energy: Boolean): ExerciseTotals
}

class AndroidHealthActivityGateway(context: Context) : HealthActivityGateway {
    private val appContext = context.applicationContext
    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(appContext) }

    override fun availability(): HealthAvailability =
        runCatchingNonCancellation {
            when (HealthConnectClient.getSdkStatus(appContext)) {
                HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
                else -> HealthAvailability.UNAVAILABLE
            }
        }.getOrDefault(HealthAvailability.UNAVAILABLE)

    override fun isBackgroundReadSupported(): Boolean =
        runCatchingNonCancellation {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)

    override suspend fun grantedPermissions(): Set<String> = client.permissionController.getGrantedPermissions()

    override suspend fun steps(fromMs: Long, toMs: Long): List<StepsBucket> =
        buckets(setOf(StepsRecord.COUNT_TOTAL), fromMs, toMs).mapNotNull { bucket ->
            val count = bucket.result[StepsRecord.COUNT_TOTAL] ?: return@mapNotNull null
            StepsBucket(bucket.startTime.toEpochMilli(), bucket.endTime.toEpochMilli(), count)
        }

    override suspend fun heartRate(fromMs: Long, toMs: Long): List<HeartRateBucket> {
        val metrics = setOf(
            HeartRateRecord.BPM_MIN,
            HeartRateRecord.BPM_AVG,
            HeartRateRecord.BPM_MAX,
            HeartRateRecord.MEASUREMENTS_COUNT,
        )
        return buckets(metrics, fromMs, toMs).mapNotNull { bucket ->
            val result = bucket.result
            HeartRateBucket(
                startMs = bucket.startTime.toEpochMilli(),
                endMs = bucket.endTime.toEpochMilli(),
                min = result[HeartRateRecord.BPM_MIN] ?: return@mapNotNull null,
                avg = result[HeartRateRecord.BPM_AVG] ?: return@mapNotNull null,
                max = result[HeartRateRecord.BPM_MAX] ?: return@mapNotNull null,
                samples = result[HeartRateRecord.MEASUREMENTS_COUNT] ?: return@mapNotNull null,
            )
        }
    }

    // The type names are the library's own serialization strings; the map is marked library-only.
    @SuppressLint("RestrictedApi")
    override suspend fun exercise(fromMs: Long, toMs: Long): List<ExerciseItem> {
        val items = ArrayList<ExerciseItem>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = range(fromMs, toMs),
                    pageToken = pageToken,
                ),
            )
            response.records.forEach { record ->
                items.add(
                    ExerciseItem(
                        recordId = record.metadata.id,
                        startMs = record.startTime.toEpochMilli(),
                        endMs = record.endTime.toEpochMilli(),
                        type = ExerciseSessionRecord.EXERCISE_TYPE_INT_TO_STRING_MAP[record.exerciseType] ?: "other",
                        title = record.title,
                    ),
                )
            }
            pageToken = response.pageToken
        } while (pageToken != null)
        return items
    }

    override suspend fun exerciseTotals(
        startMs: Long,
        endMs: Long,
        distance: Boolean,
        energy: Boolean,
    ): ExerciseTotals {
        val metrics = buildSet<AggregateMetric<*>> {
            if (distance) add(DistanceRecord.DISTANCE_TOTAL)
            if (energy) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        }
        if (metrics.isEmpty()) return ExerciseTotals()
        val result = client.aggregate(AggregateRequest(metrics = metrics, timeRangeFilter = range(startMs, endMs)))
        return ExerciseTotals(
            distanceM = if (distance) result[DistanceRecord.DISTANCE_TOTAL]?.inMeters else null,
            energyKcal = if (energy) result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories else null,
        )
    }

    private suspend fun buckets(
        metrics: Set<AggregateMetric<Long>>,
        fromMs: Long,
        toMs: Long,
    ): List<AggregationResultGroupedByDuration> =
        client.aggregateGroupByDuration(
            AggregateGroupByDurationRequest(
                metrics = metrics,
                timeRangeFilter = range(fromMs, toMs),
                timeRangeSlicer = Duration.ofMillis(PhoneEventRules.BUCKET_MS),
            ),
        )

    private fun range(fromMs: Long, toMs: Long): TimeRangeFilter =
        TimeRangeFilter.between(Instant.ofEpochMilli(fromMs), Instant.ofEpochMilli(toMs))
}
