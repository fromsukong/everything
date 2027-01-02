package com.fromsukong.everything

import android.content.Context
import android.database.sqlite.SQLiteDatabase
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
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.DeleteHealthOutboxPayload
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.ui.COMPLETE_UNDO_DELAY_MS
import com.fromsukong.everything.ui.enqueueCompleteTask
import com.fromsukong.everything.ui.enqueueCreateTask
import java.lang.reflect.Constructor
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncFixesTest {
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
        val baseUrl = server.url("/").toString().trimEnd('/')
        configStore.save(baseUrl, "test-token-value", "android-device-1")
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
        api = EverythingApi(client)
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    // --- Fix 1: Capture UUID generated once, sent as `id`, 201 and 200 both succeed ---
    @Test
    fun fix1_captureSendsStableUuidAndAccepts201And200() = runTest {
        val dao = db.outboxDao()
        val taskId = enqueueCreateTask(
            dao = dao,
            context = context,
            isConfigured = false,
            title = "Write sync tests",
            spaceId = null,
            dueDate = null,
        )
        assertNotNull(UUID.fromString(taskId))
        val queued = dao.listAll().single()
        val queuedPayload = EverythingJson.decodeFromString<CreateTaskRequest>(queued.payloadJson)
        assertEquals(taskId, queuedPayload.id)

        val seenIds = mutableListOf<String?>()
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"task":{"id":"$taskId","title":"Write sync tests","status":"inbox","priority":3,"rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome1 = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, outcome1.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val req1 = server.takeRequest()
        assertEquals("/v1/tasks", req1.path)
        seenIds.add(EverythingJson.decodeFromString<CreateTaskRequest>(req1.body.readUtf8()).id)
        server.takeRequest() // /v1/today
        server.takeRequest() // /v1/tasks?limit=200
        server.takeRequest() // /v1/blocks

        // Replay the exact same queued payload; server responds 200 with existing row.
        dao.insertIgnore(queued.copy(id = 0L))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"task":{"id":"$taskId","title":"Write sync tests","status":"inbox","priority":3,"rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome2 = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, outcome2.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val req2 = server.takeRequest()
        assertEquals("/v1/tasks", req2.path)
        seenIds.add(EverythingJson.decodeFromString<CreateTaskRequest>(req2.body.readUtf8()).id)

        assertEquals(listOf(taskId, taskId), seenIds)
    }

    // --- Fix 2: CancellationException is rethrown, never swallowed ---
    @Test(expected = CancellationException::class)
    fun fix2_cancellationExceptionIsRethrownInSyncNow() = runTest {
        val cancellingReader = HealthConnectReader(
            object : HealthConnectGateway {
                override fun availability() = HealthAvailability.AVAILABLE
                override suspend fun getGrantedPermissions(): Set<String> {
                    throw CancellationException("job cancelled")
                }
                override fun isBackgroundReadSupported() = false
                override suspend fun getChangesToken(recordType: KClass<out Record>) = ""
                override suspend fun getChanges(token: String) = throw UnsupportedOperationException()
                override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>) =
                    throw UnsupportedOperationException()
            },
        )
        SyncWorker.syncNow(context, api, db.outboxDao(), configStore, cancellingReader)
    }

    // --- Fix 3: complete sends no rev, 200 succeeds, 404 and 409 drop silently ---
    @Test
    fun fix3_completeSendsNoRevAndDrops404And409Silently() = runTest {
        val dao = db.outboxDao()
        val now = 1_000_000L
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:complete:t-200",
                kind = OutboxKind.COMPLETE_TASK,
                payloadJson = """{"taskId":"t-200"}""",
                createdAtMs = now,
            ),
        )
        // Legacy queued row that still had expectedRev must still decode and send no rev.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:complete:t-404:7",
                kind = OutboxKind.COMPLETE_TASK,
                payloadJson = """{"taskId":"t-404","expectedRev":7}""",
                createdAtMs = now + 1,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:complete:t-409",
                kind = OutboxKind.COMPLETE_TASK,
                payloadJson = """{"taskId":"t-409"}""",
                createdAtMs = now + 2,
            ),
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"t-200","status":"done","rev":2}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"archived"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 10)
        assertEquals(1, outcome.flushedCount)
        assertNull(outcome.errorMessage)
        assertFalse(outcome.shouldRetry)
        assertTrue(dao.listAll().isEmpty())
        assertEquals(0, dao.observeDeadCount().first())

        val req200 = server.takeRequest()
        val req404 = server.takeRequest()
        val req409 = server.takeRequest()
        assertEquals("/v1/tasks/t-200/complete", req200.path)
        assertEquals("", req200.body.readUtf8())
        assertEquals("/v1/tasks/t-404/complete", req404.path)
        assertEquals("", req404.body.readUtf8())
        assertEquals("/v1/tasks/t-409/complete", req409.path)
        assertEquals("", req409.body.readUtf8())
    }

    // --- Fix 4: complete persisted immediately with notBeforeMs; Undo removes row ---
    @Test
    fun fix4_completePersistedWithNotBeforeAndUndoDeletesRow() = runTest {
        val dao = db.outboxDao()
        val now = 10_000L
        val task = TaskDto(id = "task-undo", title = "Undo me", rev = 1, updatedAt = "2027-01-01T00:00:00Z")
        val key = enqueueCompleteTask(
            dao = dao,
            context = context,
            isConfigured = false,
            task = task,
            notBeforeMs = now + COMPLETE_UNDO_DELAY_MS,
            nowMs = now,
        )

        // Row is durably persisted immediately before snackbar closes.
        assertEquals(1, dao.listAll().size)
        assertTrue(dao.listPending(nowMs = now).isEmpty())

        // Sync while inside Undo window must NOT send complete.
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 1_000L)
        assertEquals("/v1/today", server.takeRequest().path)
        assertEquals(1, dao.listAll().size)

        // Undo removes the row.
        dao.deleteByIdempotencyKey(key)
        assertTrue(dao.listAll().isEmpty())

        // Re-enqueue and let notBeforeMs elapse -> sends.
        enqueueCompleteTask(
            dao = dao,
            context = context,
            isConfigured = false,
            task = task,
            notBeforeMs = now + COMPLETE_UNDO_DELAY_MS,
            nowMs = now,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"task-undo","status":"done","rev":2}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))
        val outcome = SyncWorker.syncNow(
            context,
            api,
            dao,
            configStore,
            unavailableHealth,
            nowMs = now + COMPLETE_UNDO_DELAY_MS,
        )
        assertEquals(1, outcome.flushedCount)
        assertEquals("/v1/tasks/task-undo/complete", server.takeRequest().path)
        assertTrue(dao.listAll().isEmpty())
    }

    // --- Fix 5a: Permanent 4xx parked as dead, excluded from send, supports retry/discard ---
    @Test
    fun fix5a_permanent4xxParkedAsDeadWithRetryAndDiscard() = runTest {
        val dao = db.outboxDao()
        val now = 20_000L
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "bad-400",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "Bad")),
                createdAtMs = now,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "good-201",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "Good")),
                createdAtMs = now + 1,
            ),
        )

        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid"}"""))
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"task":{"id":"g","title":"Good","status":"inbox","priority":3,"rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 5)
        assertEquals(1, outcome.flushedCount)
        assertFalse(outcome.shouldRetry)
        assertEquals(1, dao.observeDeadCount().first())
        assertEquals(0, dao.observePendingCount().first())
        assertTrue(dao.listPending(nowMs = now + 100).isEmpty())

        // Retry moves dead row back to pending and sends it.
        dao.retryDead()
        assertEquals(0, dao.observeDeadCount().first())
        assertEquals(1, dao.observePendingCount().first())

        // Park dead again and discard.
        dao.markDead(dao.listAll().single().id, "HTTP 400")
        assertEquals(1, dao.observeDeadCount().first())
        dao.discardDead()
        assertTrue(dao.listAll().isEmpty())
    }

    // --- Fix 5b: Transient errors (408, 429, 5xx) retry in strict order without skipping ---
    @Test
    fun fix5b_transientErrorsRetryInOrder() = runTest {
        val dao = db.outboxDao()
        val now = 30_000L
        for (code in listOf(408, 429, 503)) {
            dao.listAll().forEach { dao.deleteById(it.id) }
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "first-$code",
                    kind = OutboxKind.CREATE_TASK,
                    payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "First")),
                    createdAtMs = now,
                ),
            )
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "second-$code",
                    kind = OutboxKind.CREATE_TASK,
                    payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "Second")),
                    createdAtMs = now + 1,
                ),
            )
            val beforeRequests = server.requestCount
            // OkHttp repeats a 408 once by itself, so that code needs the response twice.
            repeat(if (code == 408) 2 else 1) {
                server.enqueue(MockResponse().setResponseCode(code).setBody("""{"error":"transient"}"""))
            }
            val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 5)
            assertTrue("Expected retry for HTTP $code", outcome.shouldRetry)
            val sent = (beforeRequests until server.requestCount).map { server.takeRequest().body.readUtf8() }
            assertTrue("Nothing was sent for HTTP $code", sent.isNotEmpty())
            assertTrue("The second item must wait for the first ($code)", sent.none { it.contains("Second") })
            assertEquals(2, dao.observePendingCount().first())
            assertEquals(0, dao.observeDeadCount().first())
        }
    }

    // --- Fix 5c: 401/403 stop run, keep rows pending, ask to check token ---
    @Test
    fun fix5c_authErrorStopsRunAndKeepsRows() = runTest {
        val dao = db.outboxDao()
        val now = 40_000L
        for (code in listOf(401, 403)) {
            dao.listAll().forEach { dao.deleteById(it.id) }
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "auth-1-$code",
                    kind = OutboxKind.CREATE_TASK,
                    payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "Keep 1")),
                    createdAtMs = now,
                ),
            )
            dao.insertIgnore(
                OutboxEntity(
                    idempotencyKey = "auth-2-$code",
                    kind = OutboxKind.CREATE_TASK,
                    payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = UUID.randomUUID().toString(), title = "Keep 2")),
                    createdAtMs = now + 1,
                ),
            )
            val beforeRequests = server.requestCount
            server.enqueue(MockResponse().setResponseCode(code).setBody("""{"error":"auth"}"""))
            val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 5)
            assertTrue("Expected authFailed for HTTP $code", outcome.authFailed)
            assertFalse("Should not retry loop on HTTP $code", outcome.shouldRetry)
            assertTrue(outcome.errorMessage.orEmpty().contains("token", ignoreCase = true))
            assertEquals("Must stop immediately on HTTP $code", beforeRequests + 1, server.requestCount)
            assertEquals(2, dao.observePendingCount().first())
            assertEquals(0, dao.observeDeadCount().first())
            server.takeRequest()
        }
    }

    // --- Fix 6: Current deviceId at send time overrides queued deviceId ---
    @Test
    fun fix6_usesCurrentDeviceIdAtSendTime() = runTest {
        val dao = db.outboxDao()
        val now = 50_000L
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:sleep:s1",
                kind = OutboxKind.SLEEP_LOG,
                payloadJson = EverythingJson.encodeToString(
                    SleepLogRequest(
                        deviceId = "old-device",
                        externalId = "s1",
                        startIso = "2026-12-31T16:00:00Z",
                        endIso = "2027-01-01T00:00:00Z",
                    ),
                ),
                createdAtMs = now,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:weight:w1",
                kind = OutboxKind.WEIGHT_LOG,
                payloadJson = EverythingJson.encodeToString(
                    WeightLogRequest(
                        deviceId = "old-device",
                        externalId = "w1",
                        valueNum = 70.0,
                        measuredAt = "2027-01-01T00:00:00Z",
                    ),
                ),
                createdAtMs = now + 1,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:delete:sleep:s2",
                kind = OutboxKind.DELETE_HEALTH,
                payloadJson = EverythingJson.encodeToString(
                    DeleteHealthOutboxPayload(externalId = "s2", deleteSleep = true, deleteWeight = true),
                ),
                createdAtMs = now + 2,
            ),
        )

        configStore.save(server.url("/").toString().trimEnd('/'), "test-token-value", "new-device-99")

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 5)
        assertEquals(3, outcome.flushedCount)

        val sleepReq = server.takeRequest()
        val weightReq = server.takeRequest()
        val delSleepReq = server.takeRequest()
        val delWeightReq = server.takeRequest()

        assertEquals("new-device-99", EverythingJson.decodeFromString<SleepLogRequest>(sleepReq.body.readUtf8()).deviceId)
        assertEquals("new-device-99", EverythingJson.decodeFromString<WeightLogRequest>(weightReq.body.readUtf8()).deviceId)
        assertEquals("new-device-99", delSleepReq.requestUrl?.queryParameter("deviceId"))
        assertEquals("s2", delSleepReq.requestUrl?.queryParameter("externalId"))
        assertEquals("new-device-99", delWeightReq.requestUrl?.queryParameter("deviceId"))
        assertEquals("s2", delWeightReq.requestUrl?.queryParameter("externalId"))
    }

    // --- Fix 7: Health Connect externalId, awakeMinutes, replace upsert, delete, independent perms,
    //            read error surfacing, background read, token reset, 30-day lookback ---
    @Test
    fun fix7a_externalIdAwakeMinutesReplaceAndDelete() = runTest {
        val dao = db.outboxDao()
        val now = Instant.parse("2027-01-01T08:00:00Z")
        val sleepStart = Instant.parse("2026-12-31T16:00:00Z")
        val sleepEnd = Instant.parse("2027-01-01T00:00:00Z")

        val initialStages = listOf(
            SleepSessionRecord.Stage(sleepStart, sleepStart.plus(Duration.ofMinutes(10)), SleepSessionRecord.STAGE_TYPE_AWAKE),
            SleepSessionRecord.Stage(sleepStart.plus(Duration.ofMinutes(10)), sleepStart.plus(Duration.ofMinutes(25)), SleepSessionRecord.STAGE_TYPE_OUT_OF_BED),
            SleepSessionRecord.Stage(sleepStart.plus(Duration.ofMinutes(25)), sleepStart.plus(Duration.ofMinutes(105)), SleepSessionRecord.STAGE_TYPE_DEEP),
            SleepSessionRecord.Stage(sleepStart.plus(Duration.ofMinutes(105)), sleepStart.plus(Duration.ofMinutes(165)), SleepSessionRecord.STAGE_TYPE_REM),
        )
        val initialSleep = SleepSessionRecord(
            startTime = sleepStart,
            startZoneOffset = ZoneOffset.UTC,
            endTime = sleepEnd,
            endZoneOffset = ZoneOffset.UTC,
            stages = initialStages,
            metadata = testMetadata("hc-sleep-id-1"),
        )
        val updatedSleep = SleepSessionRecord(
            startTime = sleepStart,
            startZoneOffset = ZoneOffset.UTC,
            endTime = sleepEnd.plus(Duration.ofMinutes(30)),
            endZoneOffset = ZoneOffset.UTC,
            stages = listOf(
                SleepSessionRecord.Stage(sleepStart, sleepStart.plus(Duration.ofMinutes(40)), SleepSessionRecord.STAGE_TYPE_AWAKE),
            ),
            metadata = testMetadata("hc-sleep-id-1"),
        )
        val weightRec = WeightRecord(
            time = Instant.parse("2027-01-01T01:00:00Z"),
            zoneOffset = ZoneOffset.UTC,
            weight = Mass.kilograms(71.5),
            metadata = testMetadata("hc-weight-id-1"),
        )

        val seenRanges = mutableListOf<TimeRangeFilter>()
        var changeRound = 0
        val fakeGateway = object : HealthConnectGateway {
            override fun availability() = HealthAvailability.AVAILABLE
            override suspend fun getGrantedPermissions() = setOf(
                HealthConnectReader.SLEEP_PERMISSION,
                HealthConnectReader.WEIGHT_PERMISSION,
            )
            override fun isBackgroundReadSupported() = true
            override suspend fun getChangesToken(recordType: KClass<out Record>): String =
                if (recordType == SleepSessionRecord::class) "sleep-tok-1" else "weight-tok-1"
            override suspend fun getChanges(token: String): ChangesResponse {
                changeRound += 1
                return when (token) {
                    "sleep-tok-1" -> newChangesResponse(
                        listOf(UpsertionChange(updatedSleep)),
                        "sleep-tok-2",
                        hasMore = false,
                        expired = false,
                    )
                    "sleep-tok-2" -> newChangesResponse(
                        emptyList(),
                        "sleep-tok-3",
                        hasMore = false,
                        expired = true,
                    )
                    "weight-tok-1" -> newChangesResponse(
                        listOf(DeletionChange("hc-weight-id-1")),
                        "weight-tok-2",
                        hasMore = false,
                        expired = false,
                    )
                    else -> newChangesResponse(emptyList(), token, hasMore = false, expired = false)
                }
            }
            @Suppress("UNCHECKED_CAST")
            override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T> {
                seenRanges.add(request.timeRangeFilter)
                val records: List<Record> = when (request.recordType) {
                    SleepSessionRecord::class -> listOf(initialSleep)
                    WeightRecord::class -> listOf(weightRec)
                    else -> emptyList()
                }
                return newReadRecordsResponse(records as List<T>)
            }
        }

        val reader = HealthConnectReader(fakeGateway, clock = { now })
        assertTrue(reader.requestablePermissions().contains(HealthConnectReader.BACKGROUND_READ_PERMISSION))

        // First run: 30-day lookback window + externalId + awakeMinutes.
        val serverDownUrl = server.url("/").toString().trimEnd('/')
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(503).setBody("""{"error":"down"}""")
        }
        configStore.save(serverDownUrl, "test-token-value", "android-hc")
        SyncWorker.syncNow(context, api, dao, configStore, reader, nowMs = now.toEpochMilli())

        // Verify 30-day lookback on first run.
        assertEquals(2, seenRanges.size)
        seenRanges.forEach { range ->
            assertEquals(30L, Duration.between(range.startTime, range.endTime).toDays())
        }

        val sleepRow = dao.findByIdempotencyKey("hc:sleep:hc-sleep-id-1")!!
        val sleepPayload = EverythingJson.decodeFromString<SleepLogRequest>(sleepRow.payloadJson)
        assertEquals("hc-sleep-id-1", sleepPayload.externalId)
        assertEquals(25, sleepPayload.awakeMinutes) // 10m awake + 15m out-of-bed
        assertEquals(80, sleepPayload.deepMinutes)
        assertEquals(60, sleepPayload.remMinutes)

        val weightRow = dao.findByIdempotencyKey("hc:weight:hc-weight-id-1")!!
        val weightPayload = EverythingJson.decodeFromString<WeightLogRequest>(weightRow.payloadJson)
        assertEquals("hc-weight-id-1", weightPayload.externalId)

        // Second run: sleep record updated (same metadata.id) MUST replace queued payload;
        // weight record deleted MUST drop unsent upsert and queue DELETE_HEALTH.
        dao.markDead(sleepRow.id, "old error")
        SyncWorker.syncNow(context, api, dao, configStore, reader, nowMs = now.toEpochMilli() + 10)

        val updatedSleepRow = dao.findByIdempotencyKey("hc:sleep:hc-sleep-id-1")!!
        assertFalse(updatedSleepRow.dead)
        val updatedPayload = EverythingJson.decodeFromString<SleepLogRequest>(updatedSleepRow.payloadJson)
        assertEquals(40, updatedPayload.awakeMinutes)
        assertEquals(sleepEnd.plus(Duration.ofMinutes(30)).toString(), updatedPayload.endIso)

        assertNull(dao.findByIdempotencyKey("hc:weight:hc-weight-id-1"))
        val deleteWeightRow = dao.findByIdempotencyKey("hc:delete:weight:hc-weight-id-1")!!
        val delPayload = EverythingJson.decodeFromString<DeleteHealthOutboxPayload>(deleteWeightRow.payloadJson)
        assertEquals("hc-weight-id-1", delPayload.externalId)
        assertFalse(delPayload.deleteSleep)
        assertTrue(delPayload.deleteWeight)

        // Third run: expired sleep changes token triggers 30-day backfill.
        seenRanges.clear()
        SyncWorker.syncNow(context, api, dao, configStore, reader, nowMs = now.toEpochMilli() + 20)
        assertEquals(1, seenRanges.size)
        assertEquals(30L, Duration.between(seenRanges[0].startTime, seenRanges[0].endTime).toDays())
    }

    @Test
    fun fix7b_independentPermissionsAndReadErrorsNotSwallowed() = runTest {
        val dao = db.outboxDao()
        val weightRec = WeightRecord(
            time = Instant.parse("2027-01-01T01:00:00Z"),
            zoneOffset = ZoneOffset.UTC,
            weight = Mass.kilograms(70.2),
            metadata = testMetadata("hc-w-only"),
        )
        val sleepFailsWeightSucceeds = object : HealthConnectGateway {
            override fun availability() = HealthAvailability.AVAILABLE
            override suspend fun getGrantedPermissions() = setOf(
                HealthConnectReader.SLEEP_PERMISSION,
                HealthConnectReader.WEIGHT_PERMISSION,
            )
            override fun isBackgroundReadSupported() = false
            override suspend fun getChangesToken(recordType: KClass<out Record>): String =
                if (recordType == SleepSessionRecord::class) "s-tok" else "w-tok"
            override suspend fun getChanges(token: String): ChangesResponse = throw UnsupportedOperationException()
            @Suppress("UNCHECKED_CAST")
            override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T> {
                if (request.recordType == SleepSessionRecord::class) {
                    throw SecurityException("sleep read denied")
                }
                return newReadRecordsResponse(listOf(weightRec) as List<T>)
            }
        }

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        val reader = HealthConnectReader(sleepFailsWeightSucceeds, clock = { Instant.parse("2027-01-01T08:00:00Z") })

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, reader)
        assertEquals(1, outcome.flushedCount)
        assertNotNull(outcome.healthError)
        assertTrue(outcome.healthError.orEmpty().contains("sleep read denied"))
        // Failed sleep token must NOT advance; successful weight token MUST advance.
        assertNull(configStore.getHealthSleepChangesToken())
        assertEquals("w-tok", configStore.getHealthWeightChangesToken())
    }

    @Test
    fun fix7c_changesTokensResetWhenServerUrlOrDeviceIdChanges() {
        configStore.save("https://one.example.invalid", "tok-1", "dev-1")
        configStore.setHealthSleepChangesToken("sleep-a")
        configStore.setHealthWeightChangesToken("weight-a")

        // Rotating only bearer token keeps tokens.
        configStore.save("https://one.example.invalid", "tok-2", "dev-1")
        assertEquals("sleep-a", configStore.getHealthSleepChangesToken())
        assertEquals("weight-a", configStore.getHealthWeightChangesToken())

        // Changing deviceId resets tokens.
        configStore.save("https://one.example.invalid", "tok-2", "dev-2")
        assertNull(configStore.getHealthSleepChangesToken())
        assertNull(configStore.getHealthWeightChangesToken())

        configStore.setHealthSleepChangesToken("sleep-b")
        configStore.setHealthWeightChangesToken("weight-b")

        // Changing server URL resets tokens.
        configStore.save("https://two.example.invalid", "tok-2", "dev-2")
        assertNull(configStore.getHealthSleepChangesToken())
        assertNull(configStore.getHealthWeightChangesToken())
    }

    // --- Fix 8: URL policy matches network_security_config ---
    @Test
    fun fix8_urlPolicyRejectsHttpOutsideDebugLoopback() {
        assertTrue(isAllowedServerUrl("https://example.invalid", allowDebugLoopbackHttp = false))
        assertFalse(isAllowedServerUrl("http://127.0.0.1:8788", allowDebugLoopbackHttp = false))
        assertFalse(isAllowedServerUrl("http://localhost:8788", allowDebugLoopbackHttp = false))
        assertTrue(isAllowedServerUrl("http://127.0.0.1:8788", allowDebugLoopbackHttp = true))
        assertTrue(isAllowedServerUrl("http://localhost:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://example.invalid:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://[::1]:8788", allowDebugLoopbackHttp = true))
    }

    // --- Fix 9: Real Room migration 1 -> 2 preserves queued rows ---
    @Test
    fun fix9_migration1To2PreservesQueuedRows() = runTest {
        val dbFile = context.getDatabasePath("migration_test_${UUID.randomUUID()}.db")
        dbFile.parentFile?.mkdirs()
        try {
            val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `outbox` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `idempotency_key` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `payload_json` TEXT NOT NULL,
                    `retry_count` INTEGER NOT NULL,
                    `last_error` TEXT,
                    `created_at_ms` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_idempotency_key` ON `outbox` (`idempotency_key`)")
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `snapshots` (
                    `key` TEXT NOT NULL,
                    `payload_json` TEXT NOT NULL,
                    `fetched_at_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`key`)
                )
                """.trimIndent(),
            )
            rawDb.execSQL(
                """
                INSERT INTO outbox (idempotency_key, kind, payload_json, retry_count, last_error, created_at_ms)
                VALUES ('task:create:keep-1', 'create_task', '{"title":"Keep me"}', 2, 'offline', 12345)
                """.trimIndent(),
            )
            rawDb.version = 1
            rawDb.close()

            val migrated = Room.databaseBuilder(context, EverythingDatabase::class.java, dbFile.absolutePath)
                .addMigrations(EverythingDatabase.MIGRATION_1_2, EverythingDatabase.MIGRATION_2_3)
                .allowMainThreadQueries()
                .build()
            try {
                val rows = migrated.outboxDao().listAll()
                assertEquals(1, rows.size)
                assertEquals("task:create:keep-1", rows[0].idempotencyKey)
                assertEquals(2, rows[0].retryCount)
                assertEquals("offline", rows[0].lastError)
                assertEquals(0L, rows[0].notBeforeMs)
                assertFalse(rows[0].dead)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    private fun testMetadata(id: String): Metadata = Metadata.unknownRecordingMethodWithId(
        id = id,
        device = Device(type = Device.TYPE_WATCH),
    )

    @Suppress("UNCHECKED_CAST")
    private fun <T : Record> newReadRecordsResponse(records: List<T>): ReadRecordsResponse<T> {
        val ctor = ReadRecordsResponse::class.java.declaredConstructors.first() as Constructor<ReadRecordsResponse<T>>
        ctor.isAccessible = true
        return ctor.newInstance(records, null)
    }

    private fun newChangesResponse(
        changes: List<Change>,
        nextToken: String,
        hasMore: Boolean,
        expired: Boolean,
    ): ChangesResponse {
        val ctor = ChangesResponse::class.java.declaredConstructors.first()
        ctor.isAccessible = true
        return ctor.newInstance(changes, nextToken, hasMore, expired) as ChangesResponse
    }
}
