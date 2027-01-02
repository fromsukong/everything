package com.fromsukong.everything

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.CalendarSyncOutcome
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.calendarSyncWindow
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.UiPreferences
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
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.ExerciseItem
import com.fromsukong.everything.tracking.ExerciseTotals
import com.fromsukong.everything.tracking.HealthActivityPermissions
import com.fromsukong.everything.tracking.HeartRateBucket
import com.fromsukong.everything.tracking.PhoneEventRules
import com.fromsukong.everything.tracking.PhoneSourceCollector
import com.fromsukong.everything.tracking.StepsBucket
import com.fromsukong.everything.tracking.NotificationDeduper
import com.fromsukong.everything.tracking.RawUsageEvent
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingRules
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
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

        // Money month + budget round-trip (online-only).
        val cfg = configStore.load()
        api.putMoneyBudget(cfg, "personal", 2_000_000).getOrThrow()
        val monthView = api.fetchMoneyMonth(cfg, "2027-01", "personal").getOrThrow()
        assertEquals("2027-01", monthView.month)
        assertEquals("personal", monthView.space)
        assertEquals(2_000_000L, monthView.budgetSatang)
        assertEquals(6, monthView.history.size)
        api.putMoneyBudget(cfg, "personal", 0L).getOrThrow()
        val cleared = api.fetchMoneyMonth(cfg, "2027-01", "personal").getOrThrow()
        assertNull(cleared.budgetSatang)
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

    @Test
    fun deviceCalendarSyncUploadsAndReadsBackAgainstRealServer() = runTest {
        configStore.save(testUrl, testToken, deviceId)
        val calStore = CalendarSyncStore(context)
        calStore.reset()
        val nowMs = System.currentTimeMillis()
        val bkkZone = com.fromsukong.everything.data.BangkokZone
        val today = Instant.ofEpochMilli(nowMs).atZone(bkkZone).toLocalDate()
        val (from, to) = calendarSyncWindow(today)
        val calId = 42L
        val cal = DeviceCalendarInfo(
            id = calId,
            displayName = "Project A",
            accountName = "e2e-owner@example.invalid",
            color = 0xFF3B82E0.toInt(),
            visible = true,
            accessLevel = 700,
            accountType = "com.google",
        )
        val timedStart = today.atTime(10, 0).atZone(bkkZone).toInstant().toEpochMilli()
        val timedEnd = today.atTime(11, 0).atZone(bkkZone).toInstant().toEpochMilli()
        val allDayStart = today.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayEnd = today.plusDays(2).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val timedEvent = DeviceCalendarEvent(1001L, calId, "Project A", cal.color, "E2E Sync Event", timedStart, timedEnd)
        val allDayEvent = DeviceCalendarEvent(1002L, calId, "Project A", cal.color, "E2E All Day", allDayStart, allDayEnd, allDay = true)
        val declinedEvent = DeviceCalendarEvent(1003L, calId, "Project A", cal.color, "E2E Declined", timedStart, timedEnd, isDeclined = true)

        val outcome = CalendarSyncRunner.syncIfNeeded(
            config = configStore.load(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(timedEvent, allDayEvent, declinedEvent) },
            prefs = UiPreferences(keyCalendarIds = setOf(calId), calendarSpaceIds = mapOf(calId to "proj-a")),
            store = calStore,
            api = api,
            nowMs = nowMs,
        )
        assertEquals(CalendarSyncOutcome.Uploaded(nowMs), outcome)

        val fetched = api.fetchDeviceCalendarEvents(configStore.load(), from.toString(), to.toString()).getOrThrow()
        val serverCal = fetched.calendars.single { it.key == "$deviceId:$calId" }
        assertEquals("Project A", serverCal.name)
        assertEquals("#3B82E0", serverCal.color)
        assertEquals("proj-a", serverCal.spaceId)
        assertTrue(serverCal.isKey)
        assertEquals(16, serverCal.ownerKey.length)

        val serverEvents = fetched.events.filter { it.calendarKey == "$deviceId:$calId" }
        assertEquals(2, serverEvents.size)
        val sTimed = serverEvents.single { it.eventId == 1001L }
        assertEquals("E2E Sync Event", sTimed.title)
        assertTrue(sTimed.startIso.endsWith("+07:00"))
        assertNull(sTimed.startDate)
        val sAllDay = serverEvents.single { it.eventId == 1002L }
        assertTrue(sAllDay.allDay)
        assertEquals(today.plusDays(1).toString(), sAllDay.startDate)
        assertEquals(today.plusDays(2).toString(), sAllDay.endDate)

        // Second identical run skips upload because payload hash matches.
        val skipped = CalendarSyncRunner.syncIfNeeded(
            config = configStore.load(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(timedEvent, allDayEvent, declinedEvent) },
            prefs = UiPreferences(keyCalendarIds = setOf(calId), calendarSpaceIds = mapOf(calId to "proj-a")),
            store = calStore,
            api = api,
            nowMs = nowMs + 60_000L,
        )
        assertEquals(CalendarSyncOutcome.Skipped, skipped)
    }

    @Test
    fun trackedActivityUploadsAndReadsBackFromRealServer() = runTest {
        configStore.save(testUrl, testToken, deviceId)
        val dao = db.trackedEventDao()
        val nowMs = System.currentTimeMillis()
        val location = TrackingRules.buildLocationPayload(13.5, 100.5, 12.0, null, 1.5, null, 80, false)
        val usage = TrackingRules.mapUsageEvent(
            RawUsageEvent(TrackingRules.EVENT_ACTIVITY_RESUMED, nowMs, "com.example.app"),
        ) { "Example" }
        val screen = TrackingRules.mapUsageEvent(
            RawUsageEvent(TrackingRules.EVENT_SCREEN_INTERACTIVE, nowMs, ""),
        ) { "" }
        val notification = TrackedEventEntity(
            id = UUID.randomUUID().toString(),
            kind = TrackingRules.KIND_NOTIFICATION,
            occurredAtMs = nowMs,
            payload = TrackingRules.buildNotificationPayload(
                "com.example.chat", "Chat", "ตัวอย่าง", "ข้อความ".repeat(140), null,
            ),
        )
        val rows = listOf(
            TrackedEventEntity(UUID.randomUUID().toString(), TrackingRules.KIND_LOCATION, nowMs, location),
            requireNotNull(usage),
            requireNotNull(screen),
            notification,
        )
        dao.recordAll(rows)
        val prefs = TrackingPrefs(context)

        val result = ActivityUploader.uploadPending(api, configStore.load(), dao, prefs)

        assertEquals(false, result.failed)
        assertEquals(4, result.uploadedCount)
        assertTrue(dao.listOldest(10).isEmpty())
        val stored = activityEventsOn(nowMs).associateBy { it.getValue("id").jsonPrimitive.content }
        assertTrue(stored.keys.containsAll(rows.map { it.id }))
        val sentLocation = stored.getValue(rows[0].id).getValue("data").jsonObject
        assertEquals("13.5", sentLocation.getValue("lat").jsonPrimitive.content)
    }

    @Test
    fun activityKeepsMillisecondOrderAndAShowingNotificationIsStoredOnce() = runTest {
        configStore.save(testUrl, testToken, deviceId)
        val dao = db.trackedEventDao()
        val prefs = TrackingPrefs(context)
        val nowMs = System.currentTimeMillis()
        val run = UUID.randomUUID().toString()
        // The ids sort opposite to time, so only millisecond timestamps give the right order.
        val first = TrackedEventEntity(
            "z-first-$run", TrackingRules.KIND_SCREEN, nowMs + 1, TrackingRules.buildScreenPayload("on"),
        )
        val second = TrackedEventEntity(
            "a-second-$run", TrackingRules.KIND_SCREEN, nowMs + 2, TrackingRules.buildScreenPayload("off"),
        )
        dao.recordAll(listOf(first, second))
        assertEquals(false, ActivityUploader.uploadPending(api, configStore.load(), dao, prefs).failed)

        val shown = NotificationSnapshot(
            "com.example.chat", "key-$run", 0, nowMs, nowMs, "Example $run", null, null, "Example body",
        )
        // Uploaded, then delivered again by a restarted listener.
        repeat(2) {
            val event = TrackingRules.buildNotificationEvent(
                shown, "com.fromsukong.everything", null, { "Chat" }, NotificationDeduper(),
            )
            dao.record(requireNotNull(event))
            assertEquals(false, ActivityUploader.uploadPending(api, configStore.load(), dao, prefs).failed)
        }

        val stored = activityEventsOn(nowMs)
        val ids = stored.map { it.getValue("id").jsonPrimitive.content }
        assertTrue(ids.containsAll(listOf(first.id, second.id)))
        assertTrue(ids.indexOf(first.id) < ids.indexOf(second.id))
        val titles = stored.mapNotNull { it.getValue("data").jsonObject["title"]?.jsonPrimitive?.content }
        assertEquals(1, titles.count { it == "Example $run" })
    }

    @Test
    fun everyPhoneSourceKindUploadsAndReadsBackFromRealServer() = runTest {
        configStore.save(testUrl, testToken, deviceId)
        val dao = db.trackedEventDao()
        val nowMs = System.currentTimeMillis()
        val minute = 60_000L
        TrackingPrefs(context).setEnabled(true, nowMs - 24L * 60L * minute)
        shadowOf(context as Application).grantPermissions(
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
        val phone = FakePhone()
        phone.call(nowMs - 5 * minute, type = 3, name = "Example Person")
        // Thai, quotes and line breaks: the server must measure the same bytes the phone did.
        phone.sms(nowMs - 4 * minute, "OTP 482913 \"ตัวอย่าง\"\n" + "ข้อความ".repeat(900))
        phone.photo(nowMs - 3 * minute)
        val bucket = PhoneEventRules.floorToBucket(nowMs - 180 * minute)
        val health = FakeHealthActivity(
            granted = setOf(
                HealthActivityPermissions.STEPS,
                HealthActivityPermissions.HEART_RATE,
                HealthActivityPermissions.EXERCISE,
                HealthActivityPermissions.DISTANCE,
                HealthActivityPermissions.ENERGY,
            ),
        ).apply {
            stepBuckets = listOf(StepsBucket(bucket, bucket + PhoneEventRules.BUCKET_MS, 321L))
            heartBuckets = listOf(HeartRateBucket(bucket, bucket + PhoneEventRules.BUCKET_MS, 61L, 74L, 96L, 12L))
            sessions = listOf(ExerciseItem("e2e-$nowMs", bucket, bucket + 10 * minute, "running", "Example run"))
            totals = ExerciseTotals(distanceM = 1_500.0, energyKcal = 120.0)
        }

        assertEquals(6, PhoneSourceCollector(context, dao, health).collect(nowMs))
        val queued = dao.listOldest(20)
        val result = ActivityUploader.uploadPending(api, configStore.load(), dao, TrackingPrefs(context))

        assertEquals(false, result.failed)
        assertEquals(6, result.uploadedCount)
        val stored = queued.map { it.occurredAtMs }.distinctBy { TrackingRules.formatOccurredAtBkk(it).take(10) }
            .flatMap(::activityEventsOn)
            .associateBy { it.getValue("id").jsonPrimitive.content }
        // A rejected event leaves the queue too, so only reading each one back proves it was kept.
        val byKind = queued.associate { row ->
            val event = requireNotNull(stored[row.id]) { "the server did not keep the ${row.kind} event" }
            assertEquals(row.kind, event.getValue("kind").jsonPrimitive.content)
            val data = event.getValue("data").jsonObject
            assertEquals(EverythingJson.parseToJsonElement(row.payload).jsonObject, data)
            row.kind to data
        }
        assertEquals(setOf("steps", "heart_rate", "exercise", "call", "sms", "media"), byKind.keys)
        assertEquals("321", byKind.getValue("steps").getValue("count").jsonPrimitive.content)
        assertEquals("missed", byKind.getValue("call").getValue("direction").jsonPrimitive.content)
        val body = byKind.getValue("sms").getValue("body").jsonPrimitive.content
        assertTrue(body.startsWith("OTP •••• "))
        assertFalse("482913" in body)
    }

    private fun activityEventsOn(timeMs: Long): List<JsonObject> {
        val date = TrackingRules.formatOccurredAtBkk(timeMs).take(10)
        val request = Request.Builder()
            .url("$testUrl/v1/activity/events?date=$date")
            .header("Authorization", "Bearer $testToken")
            .build()
        val body = OkHttpClient().newCall(request).execute().use { response ->
            assertEquals(200, response.code)
            requireNotNull(response.body).string()
        }
        return EverythingJson.parseToJsonElement(body).jsonObject.getValue("events").jsonArray
            .map { it.jsonObject }
    }
}
