package com.fromsukong.everything

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.tracking.ActivityBatchRequest
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingRules
import java.util.UUID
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TrackingStorageAndUploadTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var configStore: ServerConfigStore
    private lateinit var trackingPrefs: TrackingPrefs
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
        trackingPrefs = TrackingPrefs(context)
        trackingPrefs.setEnabled(false)
        trackingPrefs.setServerNotReady(false)
        server = MockWebServer()
        server.start()
        configStore.save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-test-1")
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

    @Test
    fun migration2To3KeepsOutboxRowsAndAddsTrackedEventsTableWithIndex() = runTest {
        val dbFile = context.getDatabasePath("migration_2_3_${UUID.randomUUID()}.db")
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
                    `created_at_ms` INTEGER NOT NULL,
                    `not_before_ms` INTEGER NOT NULL DEFAULT 0,
                    `dead` INTEGER NOT NULL DEFAULT 0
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
                INSERT INTO outbox (idempotency_key, kind, payload_json, retry_count, last_error, created_at_ms, not_before_ms, dead)
                VALUES ('task:create:keep-2', 'create_task', '{"title":"Keep from v2"}', 1, 'offline', 54321, 0, 0)
                """.trimIndent(),
            )
            rawDb.version = 2
            rawDb.close()

            val migrated = Room.databaseBuilder(context, EverythingDatabase::class.java, dbFile.absolutePath)
                .addMigrations(EverythingDatabase.MIGRATION_1_2, EverythingDatabase.MIGRATION_2_3)
                .allowMainThreadQueries()
                .build()
            try {
                val outboxRows = migrated.outboxDao().listAll()
                assertEquals(1, outboxRows.size)
                assertEquals("task:create:keep-2", outboxRows[0].idempotencyKey)

                val trackedDao = migrated.trackedEventDao()
                val ev = TrackedEventEntity("ev-1", "screen", 1_000L, TrackingRules.buildScreenPayload("on"))
                trackedDao.record(ev)
                // Duplicate id is ignored.
                trackedDao.record(ev.copy(payload = TrackingRules.buildScreenPayload("off")))
                val stored = trackedDao.listOldest(10)
                assertEquals(1, stored.size)
                assertEquals(ev.payload, stored[0].payload)
            } finally {
                migrated.close()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test
    fun daoTrimDropsOldestRowsWhenCapExceeded() = runTest {
        val dao = db.trackedEventDao()
        val rows = (1..5).map { i ->
            TrackedEventEntity("e-$i", "screen", i * 1_000L, TrackingRules.buildScreenPayload("on"))
        }
        dao.recordAll(rows, maxRows = 3)
        val remaining = dao.listOldest(10)
        assertEquals(listOf("e-3", "e-4", "e-5"), remaining.map { it.id })
    }

    @Test
    fun uploadKeepsRowsOn404And403AndDeletesAllSentIncludingRejectedOn200() = runTest {
        val dao = db.trackedEventDao()
        val t = 1_800_000_000_000L
        dao.recordAll(
            listOf(
                TrackedEventEntity("ev-1", "screen", t, TrackingRules.buildScreenPayload("on")),
                TrackedEventEntity("ev-2", "screen", t + 1_000L, TrackingRules.buildScreenPayload("off")),
            ),
        )

        val config = configStore.load()
        server.enqueue(MockResponse().setResponseCode(404).setBody("sensitive-body-should-not-leak"))
        val res404 = ActivityUploader.uploadPending(api, config, dao, trackingPrefs, nowMs = t + 5_000L)
        assertTrue(res404.failed)
        assertTrue(res404.serverNotReady)
        assertTrue(trackingPrefs.isServerNotReady())
        assertEquals(2, dao.count())
        assertEquals("/v1/activity/batch", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden-body"))
        val afterBackOff = t + 5_000L + TrackingRules.NOT_READY_BACKOFF_MS
        val res403 = ActivityUploader.uploadPending(api, config, dao, trackingPrefs, nowMs = afterBackOff)
        assertTrue(res403.failed)
        assertTrue(res403.serverNotReady)
        assertEquals(2, dao.count())
        server.takeRequest()

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"accepted":1,"duplicates":0,"rejectedIds":["ev-2"]}""",
            ),
        )
        val res200 = ActivityUploader.uploadPending(
            api,
            config,
            dao,
            trackingPrefs,
            nowMs = afterBackOff + TrackingRules.NOT_READY_BACKOFF_MS,
        )
        assertFalse(res200.failed)
        assertEquals(2, res200.uploadedCount)
        assertFalse(trackingPrefs.isServerNotReady())
        assertNotNull(trackingPrefs.getLastSentAtMs())
        assertEquals(0, dao.count())

        val req = server.takeRequest()
        assertEquals("/v1/activity/batch", req.path)
        assertEquals("Bearer test-token-value", req.getHeader("Authorization"))
        val decoded = EverythingJson.decodeFromString<ActivityBatchRequest>(req.body.readUtf8())
        assertEquals("android-test-1", decoded.deviceId)
        assertEquals(listOf("ev-1", "ev-2"), decoded.events.map { it.id })
    }

    @Test
    fun syncWorkerLeavesActivityQueuedWhileSyncingOutboxAndToday() = runTest {
        val outboxDao = db.outboxDao()
        val trackedDao = db.trackedEventDao()
        val taskId = UUID.randomUUID().toString()
        outboxDao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:create:$taskId",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = taskId, title = "Sync me")),
                createdAtMs = 1_000L,
            ),
        )
        trackedDao.record(
            TrackedEventEntity("act-1", "screen", 2_000L, TrackingRules.buildScreenPayload("unlocked")),
        )

        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"task":{"id":"$taskId","title":"Sync me","status":"inbox","priority":3,"rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(
            context = context,
            api = api,
            dao = outboxDao,
            configStore = configStore,
            healthReader = unavailableHealth,
            nowMs = 10_000L,
            trackedEventDao = trackedDao,
        )
        assertEquals(1, outcome.flushedCount)
        assertFalse(outcome.shouldRetry)
        assertFalse(outcome.authFailed)
        assertTrue(outcome.refreshedToday)
        assertTrue(outboxDao.listAll().isEmpty())
        assertEquals(1, trackedDao.count())
    }

    @Test
    fun uploadLoopsAcrossBatchesOldestFirstAndHidesErrorBody() = runTest {
        val dao = db.trackedEventDao()
        val t = 1_800_000_000_000L
        val rows = (1..520).map { i ->
            TrackedEventEntity("b-$i", "screen", t + i * 1_000L, TrackingRules.buildScreenPayload("on"))
        }
        dao.recordAll(rows)

        val config = configStore.load()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"accepted":500,"duplicates":0,"rejectedIds":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"accepted":20,"duplicates":0,"rejectedIds":[]}"""))

        val res = ActivityUploader.uploadPending(api, config, dao, trackingPrefs, nowMs = t + 999_000L)
        assertFalse(res.failed)
        assertEquals(520, res.uploadedCount)
        assertEquals(0, dao.count())

        val req1 = EverythingJson.decodeFromString<ActivityBatchRequest>(server.takeRequest().body.readUtf8())
        val req2 = EverythingJson.decodeFromString<ActivityBatchRequest>(server.takeRequest().body.readUtf8())
        assertEquals(500, req1.events.size)
        assertEquals("b-1", req1.events.first().id)
        assertEquals("b-500", req1.events.last().id)
        assertEquals(20, req2.events.size)
        assertEquals("b-501", req2.events.first().id)
        assertEquals("b-520", req2.events.last().id)

        // Verify postActivityBatch sets includeErrorBody = false.
        server.enqueue(MockResponse().setResponseCode(500).setBody("secret-server-detail-xyz"))
        val err = api.postActivityBatch(config, """{"deviceId":"android-test-1","events":[]}""").exceptionOrNull()
        assertNotNull(err)
        assertFalse(err!!.message.orEmpty().contains("secret-server-detail-xyz"))
    }
}
