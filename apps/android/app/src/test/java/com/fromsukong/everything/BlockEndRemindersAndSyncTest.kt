package com.fromsukong.everything

import android.content.Context
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlocksListResponse
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.domain.BlockDateRange
import com.fromsukong.everything.domain.MAX_SERVER_BLOCK_RANGE_DAYS
import com.fromsukong.everything.domain.computeOutOfWindowBlockRange
import com.fromsukong.everything.domain.mergeBlocksWithOutbox
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.reminders.LATE_ALARM_GRACE_MS
import com.fromsukong.everything.reminders.ReminderKind
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.reminders.ReminderStore
import com.fromsukong.everything.reminders.planReminders
import com.fromsukong.everything.reminders.reminderKey
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.ui.BlockWindowLoader
import com.fromsukong.everything.ui.SNAPSHOT_BLOCKS_KEY
import com.fromsukong.everything.ui.SNAPSHOT_TASKS_KEY
import com.fromsukong.everything.ui.blockWindowRange
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BlockEndRemindersAndSyncTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var configStore: ServerConfigStore
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi

    private val unavailableHealth = HealthConnectReader(
        object : HealthConnectGateway {
            override fun availability() = HealthAvailability.UNAVAILABLE
            override suspend fun getGrantedPermissions() = emptySet<String>()
            override fun isBackgroundReadSupported() = false
            override suspend fun getChangesToken(recordType: KClass<out Record>) = ""
            override suspend fun getChanges(token: String) = throw UnsupportedOperationException()
            override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>) =
                throw UnsupportedOperationException()
        },
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        configStore = ServerConfigStore(context)
        configStore.clearCredentials()
        server = MockWebServer()
        server.start()
        configStore.save(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
        api = EverythingApi(client)
        ReminderStore(context).saveScheduled(emptyList())
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun blockEndReminderPlanningRespectsHorizonClosedGithubDeliveredAndLateGrace() {
        val nowMs = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val tasks = listOf(
            TaskDto(id = "t-open", title = "Draft memo", status = "todo", notify = false, updatedAt = ""),
            TaskDto(id = "t-done", title = "Closed task", status = "done", updatedAt = ""),
            TaskDto(id = "t-gh", title = "Mirror issue", externalSource = "github", updatedAt = ""),
        )
        val blocks = listOf(
            PlanBlockDto("b-ok", "Memo", "t-open", null, "2027-01-02T11:00:00+07:00", "2027-01-02T12:00:00+07:00", date = "2027-01-02"),
            PlanBlockDto("b-day7", "Memo later", "t-open", null, "2027-01-09T09:00:00+07:00", "2027-01-09T10:00:00+07:00", date = "2027-01-09"),
            PlanBlockDto("b-day8", "Too far", "t-open", null, "2027-01-09T10:00:00+07:00", "2027-01-09T10:01:00+07:00", date = "2027-01-09"),
            PlanBlockDto("b-past", "Ended", "t-open", null, "2027-01-02T08:00:00+07:00", "2027-01-02T09:00:00+07:00", date = "2027-01-02"),
            PlanBlockDto("b-delivered", "Done once", "t-open", null, "2027-01-02T13:00:00+07:00", "2027-01-02T14:00:00+07:00", date = "2027-01-02"),
            PlanBlockDto("b-nolink", "Solo", null, null, "2027-01-02T15:00:00+07:00", "2027-01-02T16:00:00+07:00", date = "2027-01-02"),
            PlanBlockDto("b-closed", "Closed", "t-done", null, "2027-01-02T15:00:00+07:00", "2027-01-02T16:00:00+07:00", date = "2027-01-02"),
            PlanBlockDto("b-gh", "GH", "t-gh", null, "2027-01-02T15:00:00+07:00", "2027-01-02T16:00:00+07:00", date = "2027-01-02"),
        )
        val delivered = setOf(reminderKey("t-open", ReminderKind.BLOCK_END, "2027-01-02", "14:00"))
        val alarms = planReminders(tasks, nowMs, deliveredKeys = delivered, zone = BangkokZone, blocks = blocks)
        assertEquals(
            listOf(
                "t-open|BLOCK_END|2027-01-02|12:00",
                "t-open|BLOCK_END|2027-01-09|10:00",
            ),
            alarms.map { it.key },
        )

        // Late-alarm grace keeps already scheduled BLOCK_END alarm until LATE_ALARM_GRACE_MS elapses.
        val lateKey = reminderKey("t-open", ReminderKind.BLOCK_END, "2027-01-02", "09:00")
        val kept = planReminders(tasks, nowMs, scheduledKeys = setOf(lateKey), zone = BangkokZone, blocks = blocks)
        assertTrue(kept.any { it.key == lateKey })
        val expired = planReminders(
            tasks,
            nowMs + LATE_ALARM_GRACE_MS,
            scheduledKeys = setOf(lateKey),
            zone = BangkokZone,
            blocks = blocks,
        )
        assertFalse(expired.any { it.key == lateKey })
    }

    @Test
    fun blockEndAlarmCancelsOnMoveRemoveAndTaskClose() {
        val nowMs = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val openTask = TaskDto(id = "t-1", title = "Write report", status = "todo", notify = false, updatedAt = "")
        val initialBlock = PlanBlockDto("b-1", "Report", "t-1", null, "2027-01-02T11:00:00+07:00", "2027-01-02T12:00:00+07:00", date = "2027-01-02")

        ReminderScheduler.rescheduleAll(context, listOf(openTask), listOf(initialBlock), nowMs)
        assertEquals(listOf("t-1|BLOCK_END|2027-01-02|12:00"), ReminderStore(context).loadScheduled().map { it.key })

        // Moved block replaces old alarm key.
        val moved = initialBlock.copy(startIso = "2027-01-02T14:00:00+07:00", endIso = "2027-01-02T15:00:00+07:00")
        ReminderScheduler.rescheduleAll(context, listOf(openTask), listOf(moved), nowMs)
        assertEquals(listOf("t-1|BLOCK_END|2027-01-02|15:00"), ReminderStore(context).loadScheduled().map { it.key })

        // Removed block clears alarm.
        ReminderScheduler.rescheduleAll(context, listOf(openTask), emptyList(), nowMs)
        assertTrue(ReminderStore(context).loadScheduled().isEmpty())

        // Closed task clears alarm.
        ReminderScheduler.rescheduleAll(context, listOf(openTask.copy(status = "done")), listOf(moved), nowMs)
        assertTrue(ReminderStore(context).loadScheduled().isEmpty())
    }

    @Test
    fun syncWorkerRefreshesTasksAndBlocksAfterTaskOrBlockFlushAndPeriodicAndToleratesFailure() = runTest {
        val dao = db.outboxDao()
        val nowMs = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()

        // 1. After sending a task row, refreshes /v1/tasks and /v1/blocks and schedules BLOCK_END.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:create:t-1",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = "t-1", title = "Synced task", notify = false)),
                createdAtMs = nowMs,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"task":{"id":"t-1","title":"Synced task","status":"todo","priority":3,"rev":0,"updatedAt":"2027-01-02T03:00:00Z"}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[{"id":"t-1","title":"Synced task","status":"todo","notify":false,"rev":0,"updatedAt":"2027-01-02T03:00:00Z"}]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[{"id":"b-1","title":"Synced block","taskId":"t-1","startIso":"2027-01-02T11:00:00+07:00","endIso":"2027-01-02T12:00:00+07:00","date":"2027-01-02","rev":0}]}"""))

        val outcome1 = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = nowMs)
        assertEquals(1, outcome1.flushedCount)
        assertTrue(outcome1.refreshedLists)
        assertEquals("/v1/tasks", server.takeRequest().path)
        assertEquals("/v1/today", server.takeRequest().path)
        assertEquals("/v1/tasks?limit=200", server.takeRequest().path)
        assertEquals("/v1/blocks?from=2026-12-26&to=2027-01-30", server.takeRequest().path)
        assertEquals(listOf("t-1|BLOCK_END|2027-01-02|12:00"), ReminderStore(context).loadScheduled().map { it.key })

        // 2. Non-periodic empty flush skips /v1/tasks and /v1/blocks.
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        val outcome2 = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = nowMs, forceRefreshLists = false)
        assertFalse(outcome2.refreshedLists)
        assertEquals("/v1/today", server.takeRequest().path)

        // 3. Periodic run (forceRefreshLists = true) refreshes even when outbox empty; 500 failure does NOT fail sync.
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"down"}"""))
        val outcome3 = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = nowMs, forceRefreshLists = true)
        assertFalse(outcome3.shouldRetry)
        assertFalse(outcome3.authFailed)
        assertNull(outcome3.errorMessage)
        assertEquals("/v1/today", server.takeRequest().path)
        assertEquals("/v1/tasks?limit=200", server.takeRequest().path)
        assertEquals("/v1/blocks?from=2026-12-26&to=2027-01-30", server.takeRequest().path)
    }

    @Test
    fun outOfWindowBlockFetchStaysInMemoryUnder62DaysAndAppliesOfflineEdits() = runTest {
        val dao = db.outboxDao()
        val today = LocalDate.of(2027, 1, 10)
        val (cachedFrom, cachedTo) = blockWindowRange(today)
        val futureDate = cachedTo.plusDays(10)

        val range = computeOutOfWindowBlockRange(futureDate, cachedFrom, cachedTo)
        assertTrue(range.contains(futureDate))
        assertTrue(range.inclusiveDays in 1..MAX_SERVER_BLOCK_RANGE_DAYS)

        val loader = BlockWindowLoader()
        assertFalse(loader.needsFetch(today, today))
        assertTrue(loader.needsFetch(futureDate, today))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"blocks":[{"id":"b-far","title":"Future block","startIso":"${futureDate}T09:00:00+07:00","endIso":"${futureDate}T10:00:00+07:00","date":"$futureDate","rev":0,"seriesStartIso":"${futureDate}T09:00:00+07:00"}]}""",
            ),
        )
        assertTrue(loader.fetchIfNeeded(futureDate, today, configStore.load(), api))
        assertEquals("/v1/blocks?from=${range.from}&to=${range.to}", server.takeRequest().path)
        // Second call within the same fetched range hits memory only.
        assertFalse(loader.fetchIfNeeded(futureDate.plusDays(1), today, configStore.load(), api))
        // Room snapshots must stay untouched.
        assertNull(dao.getSnapshot(SNAPSHOT_BLOCKS_KEY))
        assertNull(dao.getSnapshot(SNAPSHOT_TASKS_KEY))

        // Pending offline create + patch apply onto out-of-window blocks.
        val pending = listOf(
            OutboxEntity(
                id = 1,
                idempotencyKey = "b:patch:b-far",
                kind = OutboxKind.PATCH_BLOCK,
                payloadJson = EverythingJson.encodeToString(
                    PatchBlockOutboxPayload("b-far", title = "Edited future"),
                ),
                createdAtMs = 1L,
            ),
            OutboxEntity(
                id = 2,
                idempotencyKey = "b:create:b-new-far",
                kind = OutboxKind.CREATE_BLOCK,
                payloadJson = EverythingJson.encodeToString(
                    CreateBlockRequest(
                        id = "b-new-far",
                        title = "Offline future",
                        startIso = "${futureDate}T14:00:00+07:00",
                        endIso = "${futureDate}T15:00:00+07:00",
                    ),
                ),
                createdAtMs = 2L,
            ),
        )
        val merged = mergeBlocksWithOutbox(
            cachedBlocks = emptyList(),
            cachedRange = BlockDateRange(cachedFrom, cachedTo),
            extraRanges = loader.snapshot(),
            pendingOutbox = pending,
        )
        assertEquals("Edited future", merged.first { it.id == "b-far" }.title)
        assertEquals("Offline future", merged.first { it.id == "b-new-far" }.title)

        // Pending remove removes out-of-window block immediately.
        val afterRemove = mergeBlocksWithOutbox(
            cachedBlocks = emptyList(),
            cachedRange = BlockDateRange(cachedFrom, cachedTo),
            extraRanges = loader.snapshot(),
            pendingOutbox = listOf(
                OutboxEntity(
                    id = 3,
                    idempotencyKey = "b:rm:b-far",
                    kind = OutboxKind.REMOVE_BLOCK,
                    payloadJson = EverythingJson.encodeToString(RemoveBlockOutboxPayload("b-far")),
                    createdAtMs = 3L,
                ),
            ),
        )
        assertTrue(afterRemove.none { it.id == "b-far" })
    }
}
