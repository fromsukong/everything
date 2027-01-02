package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.DeleteHealthOutboxPayload
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.buildBlockRemoveMutations
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.MoneyNotificationItem
import com.fromsukong.everything.money.NotificationSnapshot
import com.fromsukong.everything.money.ParsedStatement
import com.fromsukong.everything.money.StatementImport
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.ui.enqueueBlockMutations
import com.fromsukong.everything.ui.enqueueCreateTask
import com.fromsukong.everything.ui.enqueueRescheduleTask
import com.fromsukong.everything.ui.enqueueSetTaskItemDone
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Opt-in end-to-end test driving the real Room outbox + SyncWorker against a real
 * `everything-server` instance. Skipped unless EVERYTHING_TEST_URL and EVERYTHING_TEST_TOKEN
 * are both set in the environment.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RealServerE2ETest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var configStore: ServerConfigStore
    private lateinit var api: EverythingApi
    private var testUrl: String = ""
    private var testToken: String = ""
    private val deviceId = "android-e2e-test"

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
        testUrl = System.getenv("EVERYTHING_TEST_URL").orEmpty().trim().trimEnd('/')
        testToken = System.getenv("EVERYTHING_TEST_TOKEN").orEmpty().trim()
        assumeTrue(
            "Skipping RealServerE2ETest (set EVERYTHING_TEST_URL and EVERYTHING_TEST_TOKEN to run)",
            testUrl.isNotEmpty() && testToken.isNotEmpty(),
        )
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        configStore = ServerConfigStore(context)
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
        api = EverythingApi(client)
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    @Test
    fun moneyCaptureEndToEndAgainstRealServer() = runTest {
        val dao = db.outboxDao()
        configStore.save(testUrl, testToken, deviceId)
        val before = api.fetchMoneySummary(configStore.load()).getOrThrow()

        val captured = requireNotNull(
            CaptureRules.capture(
                NotificationSnapshot(
                    packageName = "com.example.bank",
                    key = "0|com.example.bank|1|${UUID.randomUUID()}|1000",
                    flags = 0,
                    notificationWhen = System.currentTimeMillis(),
                    postTime = System.currentTimeMillis(),
                    title = "Synthetic title",
                    bigText = null,
                    textLines = null,
                    text = "Synthetic notification body",
                ),
                ownPackage = context.packageName,
            ),
        )
        val notificationRow = OutboxEntity(
            idempotencyKey = "money:${captured.externalId}",
            kind = OutboxKind.MONEY_NOTIFICATION,
            payloadJson = EverythingJson.encodeToString(
                MoneyNotificationItem(
                    externalId = captured.externalId,
                    packageName = captured.packageName,
                    postedAt = captured.postedAt,
                    title = captured.title,
                    text = captured.text,
                ),
            ),
            createdAtMs = System.currentTimeMillis(),
        )
        val statement = ParsedStatement(
            sha256 = CaptureRules.sha256Hex(UUID.randomUUID().toString().toByteArray()),
            filename = "synthetic.pdf",
            sourcePackage = null,
            pageCount = 1,
            text = "Synthetic statement body",
        )
        dao.insertIgnore(notificationRow)
        StatementImport.queue(dao, context.filesDir, statement, System.currentTimeMillis())

        val first = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(2, first.flushedCount)
        assertTrue(dao.listAll().isEmpty())
        assertTrue(!StatementImport.statementFile(context.filesDir, statement.sha256).exists())
        val after = api.fetchMoneySummary(configStore.load()).getOrThrow()
        assertEquals(before.notificationCount + 1, after.notificationCount)
        assertEquals(before.statementCount + 1, after.statementCount)

        // Sending both again changes nothing on the server.
        dao.insertIgnore(notificationRow)
        StatementImport.queue(dao, context.filesDir, statement, System.currentTimeMillis())
        assertEquals(2, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val replayed = api.fetchMoneySummary(configStore.load()).getOrThrow()
        assertEquals(after.notificationCount, replayed.notificationCount)
        assertEquals(after.statementCount, replayed.statementCount)
    }

    @Test
    fun outboxEndToEndAgainstRealServer() = runTest {
        val dao = db.outboxDao()
        val uniqueTitle = "e2e-task-${UUID.randomUUID()}"

        // 1. Capture while server is down (unreachable loopback port).
        configStore.save("http://127.0.0.1:1", testToken, deviceId)
        val taskId = enqueueCreateTask(
            dao = dao,
            context = context,
            isConfigured = false,
            title = uniqueTitle,
            spaceId = null,
            dueDate = null,
        )
        val savedRow = dao.listAll().single()
        val downOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertTrue(downOutcome.shouldRetry)
        assertEquals(1, dao.listAll().size)

        // Point to the live test server -> flushes exactly one task.
        configStore.save(testUrl, testToken, deviceId)
        val upOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, upOutcome.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val tasksAfterFirst = api.listTasks(configStore.load(), limit = 200).getOrThrow().tasks
            .filter { it.title == uniqueTitle }
        assertEquals(1, tasksAfterFirst.size)
        assertEquals(taskId, tasksAfterFirst.single().id)

        // 2. Replaying the sent capture adds zero duplicates.
        dao.insertIgnore(savedRow.copy(id = 0L))
        val replayOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, replayOutcome.flushedCount)
        val tasksAfterReplay = api.listTasks(configStore.load(), limit = 200).getOrThrow().tasks
            .filter { it.title == uniqueTitle }
        assertEquals(1, tasksAfterReplay.size)

        // 3. A night plus a nap on the same Bangkok day reads back as one night with napMinutes.
        // Anchor to yesterday's Bangkok noon so both endIso values stay in the past and on one BKK day.
        val bkkZone = com.fromsukong.everything.data.BangkokZone
        val yesterday = Instant.now().atZone(bkkZone).toLocalDate().minusDays(1)
        val nightEnd = yesterday.atTime(7, 0).atZone(bkkZone).toInstant()
        val nightStart = nightEnd.minus(7, ChronoUnit.HOURS)
        val napEnd = yesterday.atTime(14, 0).atZone(bkkZone).toInstant()
        val napStart = napEnd.minus(35, ChronoUnit.MINUTES)
        val nightExtId = "e2e-night-${UUID.randomUUID()}"
        val napExtId = "e2e-nap-${UUID.randomUUID()}"

        val baseMs = System.currentTimeMillis()
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:sleep:$nightExtId",
                kind = OutboxKind.SLEEP_LOG,
                payloadJson = EverythingJson.encodeToString(
                    SleepLogRequest(
                        deviceId = deviceId,
                        externalId = nightExtId,
                        startIso = nightStart.toString(),
                        endIso = nightEnd.toString(),
                        awakeMinutes = 10,
                        deepMinutes = 90,
                        remMinutes = 100,
                    ),
                ),
                createdAtMs = baseMs,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:sleep:$napExtId",
                kind = OutboxKind.SLEEP_LOG,
                payloadJson = EverythingJson.encodeToString(
                    SleepLogRequest(
                        deviceId = deviceId,
                        externalId = napExtId,
                        startIso = napStart.toString(),
                        endIso = napEnd.toString(),
                        awakeMinutes = 5,
                    ),
                ),
                createdAtMs = baseMs + 1,
            ),
        )
        val sleepOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(2, sleepOutcome.flushedCount)

        val summary = api.fetchHealthSummary(configStore.load()).getOrThrow()
        assertNotNull(summary.latestSleep)
        assertEquals(30, summary.latestSleep?.napMinutes)

        // 4. Delete both sessions -> removes the sleep night from summary.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:delete:sleep:$nightExtId",
                kind = OutboxKind.DELETE_HEALTH,
                payloadJson = EverythingJson.encodeToString(
                    DeleteHealthOutboxPayload(externalId = nightExtId, deleteSleep = true, deleteWeight = false),
                ),
                createdAtMs = baseMs + 2,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "hc:delete:sleep:$napExtId",
                kind = OutboxKind.DELETE_HEALTH,
                payloadJson = EverythingJson.encodeToString(
                    DeleteHealthOutboxPayload(externalId = napExtId, deleteSleep = true, deleteWeight = false),
                ),
                createdAtMs = baseMs + 3,
            ),
        )
        val deleteOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(2, deleteOutcome.flushedCount)

        val summaryAfterDelete = api.fetchHealthSummary(configStore.load()).getOrThrow()
        assertNull(summaryAfterDelete.latestSleep)
    }

    @Test
    fun tasksChecklistSetDoneAndRescheduleEndToEndAgainstRealServer() = runTest {
        val dao = db.outboxDao()
        configStore.save(testUrl, testToken, deviceId)
        val item1Id = UUID.randomUUID().toString()
        val item2Id = UUID.randomUUID().toString()
        val title = "e2e-groceries-${UUID.randomUUID()}"

        // 1. Create task with checklist items + plannedDate/time + repeat.
        val taskId = enqueueCreateTask(
            dao = dao,
            context = context,
            isConfigured = false,
            title = title,
            spaceId = null,
            dueDate = "2027-01-15",
            plannedDate = "2027-01-10",
            plannedTime = "18:00",
            notify = true,
            repeat = "weekly",
            items = listOf(
                CreateTaskItemDto(id = item1Id, title = "Milk"),
                CreateTaskItemDto(id = item2Id, title = "Eggs"),
            ),
        )
        val createOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, createOutcome.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val created = api.getTask(configStore.load(), taskId).getOrThrow().task
        assertEquals("2027-01-10", created.plannedDate)
        assertEquals("18:00", created.plannedTime)
        assertEquals("weekly", created.repeat)
        assertEquals(listOf("Milk", "Eggs"), created.items.map { it.title })

        // 2. Set item done = true, replay set-done = true, verify doneAt stays stable.
        enqueueSetTaskItemDone(dao, context, false, taskId, item1Id, done = true)
        assertEquals(1, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val afterDone = api.getTask(configStore.load(), taskId).getOrThrow().task
        val item1DoneAt = afterDone.items.first { it.id == item1Id }.doneAt
        assertTrue(afterDone.items.first { it.id == item1Id }.done)
        assertNotNull(item1DoneAt)

        enqueueSetTaskItemDone(dao, context, false, taskId, item1Id, done = true)
        assertEquals(1, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val afterDoneReplay = api.getTask(configStore.load(), taskId).getOrThrow().task
        assertEquals(item1DoneAt, afterDoneReplay.items.first { it.id == item1Id }.doneAt)

        // 3. Reschedule to a new date/time and verify server reflects it.
        enqueueRescheduleTask(
            dao = dao,
            context = context,
            isConfigured = false,
            taskId = taskId,
            plannedDate = "2027-01-12",
            setPlannedTime = true,
            plannedTime = "19:30",
        )
        assertEquals(1, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val afterReschedule = api.getTask(configStore.load(), taskId).getOrThrow().task
        assertEquals("2027-01-12", afterReschedule.plannedDate)
        assertEquals("19:30", afterReschedule.plannedTime)

        // 4. Suggestions endpoint returns created items.
        val suggestions = api.fetchItemSuggestions(configStore.load(), limit = 20).getOrThrow().suggestions
        val normTitles = suggestions.map { it.title.trim().lowercase() }.toSet()
        assertTrue("milk" in normTitles && "eggs" in normTitles)
    }

    @Test
    fun timeBlocksCreateEditOneDaySkipAndRemoveEndToEnd() = runTest {
        val dao = db.outboxDao()
        val seriesId = "blk-e2e-${UUID.randomUUID()}"
        val today = java.time.LocalDate.of(2027, 1, 10)
        val tomorrow = today.plusDays(1)

        // 1. Create a repeating block while server is unreachable.
        configStore.save("http://127.0.0.1:1", testToken, deviceId)
        val createMutations = buildBlockSaveMutations(
            existing = null,
            scope = BlockEditScope.THIS_DAY,
            draft = BlockDraft(
                title = "E2E Daily Focus",
                date = today,
                startTime = java.time.LocalTime.of(9, 0),
                durationMinutes = 60,
                repeat = "daily",
            ),
            newId = { seriesId },
        )
        enqueueBlockMutations(dao, context, isConfigured = false, mutations = createMutations)
        assertTrue(SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).shouldRetry)
        assertEquals(1, dao.listAll().size)

        // 2. Reconnect, flush, and read occurrences back including seriesStartIso.
        configStore.save(testUrl, testToken, deviceId)
        val flushedCreate = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth)
        assertEquals(1, flushedCreate.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val initialOccs = api.listBlocks(configStore.load(), today.toString(), tomorrow.toString())
            .getOrThrow().blocks.filter { it.id == seriesId }
        assertEquals(2, initialOccs.size)
        assertEquals("2027-01-10T09:00:00+07:00", initialOccs[1].seriesStartIso)

        // 3. Edit one day (tomorrow) -> creates one-off then skips tomorrow in FIFO order.
        val oneOffId = "blk-e2e-oneoff-${UUID.randomUUID()}"
        val editOneDay = buildBlockSaveMutations(
            existing = initialOccs[1],
            scope = BlockEditScope.THIS_DAY,
            draft = BlockDraft(
                title = "E2E Moved One Day",
                date = tomorrow,
                startTime = java.time.LocalTime.of(14, 0),
                durationMinutes = 90,
            ),
            newId = { oneOffId },
        )
        enqueueBlockMutations(dao, context, isConfigured = false, mutations = editOneDay)
        assertEquals(2, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)

        val afterEdit = api.listBlocks(configStore.load(), today.toString(), tomorrow.toString()).getOrThrow().blocks
        assertEquals(1, afterEdit.count { it.id == seriesId && it.date == today.toString() })
        assertEquals(0, afterEdit.count { it.id == seriesId && it.date == tomorrow.toString() })
        val oneOff = afterEdit.single { it.id == oneOffId }
        assertEquals("E2E Moved One Day", oneOff.title)
        assertNull(oneOff.repeat)

        // 4. Skip today on the repeating series directly.
        enqueueBlockMutations(
            dao, context, isConfigured = false,
            mutations = buildBlockRemoveMutations(initialOccs[0], BlockEditScope.THIS_DAY),
        )
        assertEquals(1, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val afterSkip = api.listBlocks(configStore.load(), today.toString(), tomorrow.toString()).getOrThrow().blocks
        assertTrue(afterSkip.none { it.id == seriesId })

        // 5. Remove both the repeating series and the one-off block.
        enqueueBlockMutations(
            dao, context, isConfigured = false,
            mutations = buildBlockRemoveMutations(initialOccs[0], BlockEditScope.EVERY_TIME) +
                buildBlockRemoveMutations(oneOff, BlockEditScope.EVERY_TIME),
        )
        assertEquals(2, SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth).flushedCount)
        val afterRemove = api.listBlocks(configStore.load(), today.toString(), tomorrow.toString()).getOrThrow().blocks
        assertTrue(afterRemove.none { it.id == seriesId || it.id == oneOffId })
    }
}
