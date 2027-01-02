package com.fromsukong.everything

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.fromsukong.everything.calendar.CalendarChangeWorker
import com.fromsukong.everything.calendar.CalendarRemoveOp
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.CalendarSyncOutcome
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.calendar.DeviceCalendarSyncRequest
import com.fromsukong.everything.calendar.DeviceCalendarWriter
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.calendar.sendCalendarsNow
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.ui.readCalendarWindow
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Stands in for the phone's calendar database. */
class FakeCalendarProvider : ContentProvider() {
    val calendars = mutableListOf<MutableMap<String, Any?>>()
    val events = mutableListOf<MutableMap<String, Any?>>()
    private var nextEventId = 100L

    fun addCalendar(id: Long, name: String, visible: Boolean) {
        calendars += mutableMapOf(
            CalendarContract.Calendars._ID to id,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME to name,
            CalendarContract.Calendars.ACCOUNT_NAME to "account-a",
            CalendarContract.Calendars.CALENDAR_COLOR to 0x3B6FE0,
            CalendarContract.Calendars.VISIBLE to if (visible) 1 else 0,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL to CalendarContract.Calendars.CAL_ACCESS_OWNER,
            CalendarContract.Calendars.OWNER_ACCOUNT to "account-a",
            CalendarContract.Calendars.ACCOUNT_TYPE to "local",
        )
    }

    fun setVisible(id: Long, visible: Boolean) {
        calendars.first { it[CalendarContract.Calendars._ID] == id }[CalendarContract.Calendars.VISIBLE] =
            if (visible) 1 else 0
    }

    fun addEvent(calendarId: Long, title: String, beginMs: Long): Long {
        val id = nextEventId++
        events += mutableMapOf(
            CalendarContract.Instances.EVENT_ID to id,
            CalendarContract.Instances.CALENDAR_ID to calendarId,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME to "",
            CalendarContract.Instances.DISPLAY_COLOR to 0x3B6FE0,
            CalendarContract.Instances.TITLE to title,
            CalendarContract.Instances.BEGIN to beginMs,
            CalendarContract.Instances.END to beginMs + 3_600_000L,
            CalendarContract.Instances.ALL_DAY to 0,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS to 0,
        )
        return id
    }

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val rows = when (uri.pathSegments.firstOrNull()) {
            "calendars" -> calendars
            "instances" -> events
            else -> emptyList()
        }
        val columns = requireNotNull(projection)
        return MatrixCursor(columns).apply {
            rows.forEach { row -> addRow(columns.map { row[it] }) }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val row = requireNotNull(values)
        val id = addEvent(
            row.getAsLong(CalendarContract.Events.CALENDAR_ID),
            row.getAsString(CalendarContract.Events.TITLE),
            row.getAsLong(CalendarContract.Events.DTSTART),
        )
        return ContentUris.withAppendedId(uri, id)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = ContentUris.parseId(uri)
        return if (events.removeAll { it[CalendarContract.Instances.EVENT_ID] == id }) 1 else 0
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun getType(uri: Uri): String? = null
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CalendarVisibilityAndSyncTest {
    private lateinit var app: Application
    private lateinit var server: MockWebServer
    private lateinit var provider: FakeCalendarProvider
    private val api = EverythingApi()
    private val soonMs = System.currentTimeMillis() + 3_600_000L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        CalendarSyncStore(app).reset()
        app.getSharedPreferences("everything_ui_prefs", 0).edit().clear().commit()
        provider = Robolectric.buildContentProvider(FakeCalendarProvider::class.java)
            .create(CalendarContract.AUTHORITY)
            .get()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        server = MockWebServer()
        server.start()
        ServerConfigStore(app).save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-test-1")
        provider.addCalendar(1L, "Shown", visible = true)
        provider.addCalendar(2L, "Switched off", visible = false)
        provider.addEvent(1L, "Kept event", soonMs)
        provider.addEvent(2L, "Hidden event", soonMs)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun config() = ServerConfigStore(app).load()

    private fun allowCalendar() =
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    private fun answer(code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"requests":[]}"""))
        server.enqueue(MockResponse().setResponseCode(code).setBody("{}"))
    }

    private fun answerNoPending() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"requests":[]}"""))
    }

    private fun takeSyncRequestCount(): Int {
        var count = 0
        while (true) {
            val req = server.takeRequest(50, TimeUnit.MILLISECONDS) ?: break
            if (req.path == "/v1/calendar/device-sync") count += 1
        }
        return count
    }

    private fun uploaded(): DeviceCalendarSyncRequest {
        while (true) {
            val req = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            if (req.path == "/v1/calendar/device-sync") {
                return EverythingJson.decodeFromString(req.body.readUtf8())
            }
        }
    }

    @Test
    fun aSwitchedOffCalendarIsNotUploadedAndKeepsItsChoices() = runTest {
        allowCalendar()
        val prefs = UiPreferencesStore(app)
        prefs.setKeyCalendarIds(setOf(1L, 2L))
        prefs.setCalendarSpaceIds(mapOf(2L to "proj-a"))

        answer()
        CalendarSyncRunner.syncFromContext(app, config(), api)
        val off = uploaded()
        assertEquals(listOf(1L), off.calendars.map { it.calendarId })
        assertEquals(listOf("Kept event"), off.events.map { it.title })

        provider.setVisible(2L, true)
        answer()
        CalendarSyncRunner.syncFromContext(app, config(), api)
        val back = uploaded()
        val returned = back.calendars.first { it.calendarId == 2L }
        assertTrue(returned.isKey)
        assertEquals("proj-a", returned.spaceId)
        assertEquals(setOf("Kept event", "Hidden event"), back.events.map { it.title }.toSet())
    }

    @Test
    fun aSwitchedOffCalendarIsAbsentFromTimeViewsAndPickers() {
        allowCalendar()

        val window = readCalendarWindow(DeviceCalendarReader(app))

        assertEquals(listOf(1L), window.calendars.map { it.id })
        assertEquals(listOf("Kept event"), window.events.map { it.title })
    }

    @Test
    fun creatingAndRemovingEventsStillWorks() {
        allowCalendar()
        val reader = DeviceCalendarReader(app)
        val writer = DeviceCalendarWriter(app)
        val today = LocalDate.now(BangkokZone)
        val draft = NewCalendarEventDraft("New event", today, LocalTime.NOON, calendarId = 1L)

        val id = writer.insertEvent(draft).getOrThrow()
        val range = soonMs - 172_800_000L to soonMs + 172_800_000L
        assertTrue(reader.readEvents(range.first, range.second).any { it.id == id })

        writer.removeEvent(CalendarRemoveOp.DeleteEvent(id)).getOrThrow()
        assertTrue(reader.readEvents(range.first, range.second).none { it.id == id })
    }

    // Changes reach the server without opening the app.

    @Test
    fun theChangeWorkIsArmedOnlyWithPermissionAndRearmsItself() {
        CalendarChangeWorker.arm(app)
        assertEquals(0, changeWork().size)

        allowCalendar()
        CalendarChangeWorker.arm(app)
        CalendarChangeWorker.arm(app)
        val first = changeWork().single()
        assertWatchesTheCalendar(first)

        answer()
        answerNoPending()
        requireNotNull(WorkManagerTestInitHelper.getTestDriver(app)).setAllConstraintsMet(first.id)
        await("the triggered run") { changeWork().any { it.id == first.id && it.state.isFinished } }

        val runs = changeWork()
        assertEquals(WorkInfo.State.SUCCEEDED, runs.first { it.id == first.id }.state)
        val next = runs.single { it.id != first.id }
        assertEquals(WorkInfo.State.ENQUEUED, next.state)
        assertWatchesTheCalendar(next)
        assertEquals(listOf("Kept event"), uploaded().events.map { it.title })
    }

    @Test
    fun aRefusedUploadStillLeavesTheNextWatchArmed() {
        allowCalendar()
        CalendarChangeWorker.arm(app)
        val first = changeWork().single()

        answer(500)
        requireNotNull(WorkManagerTestInitHelper.getTestDriver(app)).setAllConstraintsMet(first.id)
        await("the triggered run") { changeWork().any { it.id == first.id && it.state.isFinished } }

        assertEquals(WorkInfo.State.ENQUEUED, changeWork().single { it.id != first.id }.state)
    }

    // The "Sync calendars now" button.

    @Test
    fun syncNowUploadsAnUnchangedSnapshot() = runTest {
        allowCalendar()
        answer()
        CalendarSyncRunner.syncFromContext(app, config(), api, nowMs = 1_800_000_000_000L)
        answerNoPending()
        assertEquals(
            CalendarSyncOutcome.Skipped,
            CalendarSyncRunner.syncFromContext(app, config(), api, nowMs = 1_800_000_000_000L),
        )

        answer()
        val result = sendCalendarsNow(app, config(), api, nowMs = 1_800_000_060_000L)

        assertEquals(CalendarSendState.Sent(1_800_000_060_000L), result)
        assertEquals(2, takeSyncRequestCount())
    }

    @Test
    fun syncNowSaysWhyItFailed() = runTest {
        allowCalendar()
        val expected = mapOf(
            403 to CalendarSyncStore.MISSING_WRITE_CALENDAR_MESSAGE,
            404 to "Server is not ready for calendars",
            503 to "Server is not ready (HTTP 503)",
            401 to "Server rejected the token",
        )
        expected.forEach { (code, message) ->
            answer(code)
            assertEquals(CalendarSendState.Failed(message), sendCalendarsNow(app, config(), api))
        }

        val offline = config()
        server.shutdown()
        assertEquals(
            CalendarSendState.Failed("Offline: can't reach the server"),
            sendCalendarsNow(app, offline, api),
        )
    }

    private fun changeWork(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(CalendarChangeWorker.WORK_NAME).get()

    private fun assertWatchesTheCalendar(work: WorkInfo) {
        val trigger = work.constraints.contentUriTriggers.single()
        assertEquals(CalendarContract.CONTENT_URI, trigger.uri)
        assertTrue(trigger.isTriggeredForDescendants)
        assertEquals(5_000L, work.constraints.contentTriggerUpdateDelayMillis)
        assertEquals(60_000L, work.constraints.contentTriggerMaxDelayMillis)
    }

    private fun await(what: String, condition: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for $what")
    }
}
