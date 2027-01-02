package com.fromsukong.everything

import androidx.health.connect.client.changes.Change
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.units.Mass
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.reflect.KClass
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthChangesTest {
    @Test
    fun awakeInBedCountsAsAwake() {
        val start = Instant.parse("2026-12-31T16:00:00Z")
        fun stage(fromMinute: Long, toMinute: Long, type: Int) = SleepSessionRecord.Stage(
            start.plus(Duration.ofMinutes(fromMinute)),
            start.plus(Duration.ofMinutes(toMinute)),
            type,
        )
        val stages = listOf(
            stage(0, 20, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED),
            stage(20, 25, SleepSessionRecord.STAGE_TYPE_AWAKE),
            stage(25, 200, SleepSessionRecord.STAGE_TYPE_SLEEPING),
            stage(200, 210, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED),
        )

        assertEquals(35, HealthConnectReader.computeAwakeMinutes(stages))
    }

    @Test
    fun laterChangeWinsForTheSameRecordInOneRead() = runTest {
        fun weight(id: String) = WeightRecord(
            time = Instant.parse("2027-01-01T01:00:00Z"),
            zoneOffset = ZoneOffset.UTC,
            weight = Mass.kilograms(70.0),
            metadata = Metadata.unknownRecordingMethodWithId(id = id, device = Device(type = Device.TYPE_SCALE)),
        )
        val reader = readerWithChanges(
            listOf(
                DeletionChange("rewritten"),
                UpsertionChange(weight("rewritten")),
                UpsertionChange(weight("removed")),
                DeletionChange("removed"),
            ),
        )

        val batch = reader.readIncremental("device", existingSleepToken = null, existingWeightToken = "t1")
            .getOrThrow()

        assertEquals(listOf("rewritten"), batch.weightItems.map { it.externalId })
        assertEquals(listOf("removed"), batch.deletedWeightIds)
    }

    private fun readerWithChanges(changes: List<Change>) = HealthConnectReader(
        object : HealthConnectGateway {
            override fun availability() = HealthAvailability.AVAILABLE
            override suspend fun getGrantedPermissions() = setOf(HealthConnectReader.WEIGHT_PERMISSION)
            override fun isBackgroundReadSupported() = false
            override suspend fun getChangesToken(recordType: KClass<out Record>) = "t1"
            override suspend fun getChanges(token: String): ChangesResponse {
                val ctor = ChangesResponse::class.java.declaredConstructors.first()
                ctor.isAccessible = true
                return ctor.newInstance(changes, "t2", false, false) as ChangesResponse
            }
            override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>) =
                throw UnsupportedOperationException()
        },
    )
}
