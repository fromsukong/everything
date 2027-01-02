package com.fromsukong.everything

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.ActivityUploadWorker
import com.fromsukong.everything.tracking.ExerciseItem
import com.fromsukong.everything.tracking.ExerciseTotals
import com.fromsukong.everything.tracking.HealthActivityPermissions
import com.fromsukong.everything.tracking.HeartRateBucket
import com.fromsukong.everything.tracking.PhoneEventRules
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.tracking.PhoneSourceAccess
import com.fromsukong.everything.tracking.PhoneSourceCollector
import com.fromsukong.everything.tracking.SourceAccess
import com.fromsukong.everything.tracking.SourceCursor
import com.fromsukong.everything.tracking.SourceCursorStore
import com.fromsukong.everything.tracking.StepsBucket
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingRules
import java.io.File
import java.time.ZonedDateTime
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val MINUTE = 60_000L
private const val HOUR = 60L * MINUTE
private const val DAY = 24L * HOUR

private val NOW = ZonedDateTime.parse("2027-01-02T12:00:00+07:00[Asia/Bangkok]").toInstant().toEpochMilli()

private val ALL_HEALTH = setOf(
    HealthActivityPermissions.STEPS,
    HealthActivityPermissions.HEART_RATE,
    HealthActivityPermissions.EXERCISE,
    HealthActivityPermissions.DISTANCE,
    HealthActivityPermissions.ENERGY,
)

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PhoneSourceCollectorTest {
    private lateinit var app: Application
    private lateinit var db: EverythingDatabase
    private lateinit var prefs: TrackingPrefs
    private lateinit var phone: FakePhone
    private val health = FakeHealthActivity()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, EverythingDatabase::class.java).allowMainThreadQueries().build()
        prefs = TrackingPrefs(app)
        phone = FakePhone()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun collector() = PhoneSourceCollector(app, db.trackedEventDao(), health)

    private fun collect(nowMs: Long = NOW): Int = runBlocking { collector().collect(nowMs) }

    private fun queued(): List<TrackedEventEntity> = runBlocking { db.trackedEventDao().listOldest(10_000) }

    /** What a successful upload does to the queue. */
    private fun upload() = runBlocking { db.trackedEventDao().deleteByIds(queued().map { it.id }.take(900)) }

    private fun TrackedEventEntity.data(): JsonObject = EverythingJson.parseToJsonElement(payload).jsonObject

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun allow(vararg permissions: String) = shadowOf(app).grantPermissions(*permissions)

    private fun allowCalls() = allow(Manifest.permission.READ_CALL_LOG)

    private fun allowSms() = allow(Manifest.permission.READ_SMS)

    private fun allowMedia() = allow(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)

    private fun allowEverything() {
        allowCalls()
        allowSms()
        allowMedia()
        health.granted = ALL_HEALTH
    }

    private fun startTracking(atMs: Long = NOW - DAY) = prefs.setEnabled(true, atMs)

    // Nothing without the switch and the permission.

    @Test
    fun nothingIsReadWithoutPermission() {
        startTracking()
        phone.call(NOW - HOUR)
        phone.sms(NOW - HOUR, "Example")
        phone.photo(NOW - HOUR)

        assertEquals(0, collect())

        assertEquals(0, phone.queryCount)
        assertTrue(health.reads.isEmpty())
        assertTrue(queued().isEmpty())
    }

    @Test
    fun nothingIsReadWhileTrackingIsOff() {
        allowEverything()
        phone.call(NOW - HOUR)

        assertEquals(0, collect())

        assertEquals(0, phone.queryCount)
        assertTrue(health.reads.isEmpty())
    }

    @Test
    fun eachSourceIsAllowedOnItsOwn() {
        startTracking()
        allowSms()
        phone.call(NOW - HOUR)
        phone.sms(NOW - HOUR, "Example")
        phone.photo(NOW - HOUR)

        assertEquals(1, collect())

        assertEquals(listOf("sms"), queued().map { it.kind })
        assertEquals(0, phone.callLog.queries.size)
        assertEquals(0, phone.media.queries.size)
    }

    @Test
    fun selectedPhotosOnlyDoesNotCount() {
        startTracking()
        allow(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        phone.photo(NOW - HOUR)
        phone.video(NOW - HOUR)

        assertEquals(0, collect())

        assertFalse(PhoneSourceAccess.hasMedia(app))
        assertEquals(0, phone.media.queries.size)
    }

    // Mapping.

    @Test
    fun callsAreMappedWithTheCachedNameOnly() {
        startTracking()
        allowCalls()
        val types = listOf(1, 2, 3, 5, 6)
        types.forEachIndexed { index, type ->
            phone.call(NOW - HOUR + index * MINUTE, type = type, name = if (type == 1) "Example Person" else "")
        }

        assertEquals(5, collect())

        val calls = queued().map { it.data() }
        assertEquals(listOf("incoming", "outgoing", "missed", "rejected", "other"), calls.map { it.text("direction") })
        assertEquals("000-000-0000", calls[0].text("number"))
        assertEquals("Example Person", calls[0].text("name"))
        assertFalse(calls[1].containsKey("name"))
        assertEquals("30", calls[0].text("durationSec"))
        assertEquals(NOW - HOUR, queued()[0].occurredAtMs)
    }

    @Test
    fun oneTimeCodesAreMaskedBeforeAMessageIsStored() {
        startTracking()
        allowSms()
        phone.sms(NOW - 3 * MINUTE, "Your OTP is 482913", address = "EXAMPLE")
        phone.sms(NOW - 2 * MINUTE, "Meet at table 20", type = 2)
        phone.sms(NOW - MINUTE, "A draft that was never sent", type = 3)

        assertEquals(2, collect())

        val messages = queued().map { it.data() }
        assertEquals("received", messages[0].text("direction"))
        assertEquals("EXAMPLE", messages[0].text("address"))
        assertEquals("Your OTP is ••••", messages[0].text("body"))
        assertEquals("sent", messages[1].text("direction"))
        assertEquals("Meet at table 20", messages[1].text("body"))
        // Neither the queue nor the cursor keeps the code or anything made from it.
        assertFalse(queued().any { "482913" in it.payload })
        val cursorFile = app.getSharedPreferences("everything_source_cursors", Context.MODE_PRIVATE)
        assertFalse(cursorFile.all.values.any { "482913" in it.toString() })
        val original = PhoneEventRules.smsEvent(
            com.fromsukong.everything.tracking.SmsRow(NOW - 3 * MINUTE, 1, "EXAMPLE", "Your OTP is ••••"),
        )
        assertEquals("the id is made from the masked text", original.id, queued()[0].id)
    }

    @Test
    fun aLongThaiMessageIsMaskedThenCutToTheByteLimit() {
        startTracking()
        allowSms()
        // The word that marks the code is far past the cut.
        phone.sms(NOW - HOUR, "482913 " + "ก".repeat(5_000) + " รหัส")

        assertEquals(1, collect())

        val event = queued().single()
        val bytes = event.payload.toByteArray(Charsets.UTF_8).size
        assertTrue("$bytes bytes", bytes in (PhoneEventRules.MAX_DATA_BYTES - 2)..PhoneEventRules.MAX_DATA_BYTES)
        val body = event.data().text("body")
        assertTrue(body.startsWith("•••• ก"))
        assertFalse("482913" in body)
        assertTrue(body.drop(5).all { it == 'ก' })
    }

    @Test
    fun cuttingNeverSplitsACharacterAndCountsEscapes() {
        val emoji = PhoneEventRules.smsEvent(
            com.fromsukong.everything.tracking.SmsRow(NOW, 1, "000-000-0000", "a" + "😀".repeat(4_000)),
        )
        val body = emoji.data().text("body")
        assertTrue(emoji.payload.toByteArray(Charsets.UTF_8).size <= PhoneEventRules.MAX_DATA_BYTES)
        assertEquals(body.codePointCount(0, body.length), (body.length - 1) / 2 + 1)

        val quotes = PhoneEventRules.smsEvent(
            com.fromsukong.everything.tracking.SmsRow(NOW, 1, "000-000-0000", "\"\n".repeat(6_000)),
        )
        val quoteBytes = quotes.payload.toByteArray(Charsets.UTF_8).size
        assertTrue(quoteBytes in (PhoneEventRules.MAX_DATA_BYTES - 1)..PhoneEventRules.MAX_DATA_BYTES)
    }

    @Test
    fun photosAndVideosCarryDetailsOnly() {
        startTracking()
        allowMedia()
        allow(Manifest.permission.ACCESS_MEDIA_LOCATION)
        val photoId = phone.photo(NOW - 2 * HOUR, takenMs = NOW - 3 * HOUR, displayName = "private-name.jpg")
        phone.media.files[photoId.toString()] = jpegAt(13.5, 100.5)
        phone.photo(NOW - HOUR, takenMs = null, folder = "Screenshots")
        phone.video(NOW - MINUTE)

        assertEquals(3, collect())

        val events = queued()
        assertTrue(events.all { it.kind == "media" })
        val photo = events[0].data()
        assertEquals(NOW - 3 * HOUR, events[0].occurredAtMs)
        assertEquals(
            setOf("mimeType", "width", "height", "sizeBytes", "folder", "lat", "lon"),
            photo.keys,
        )
        assertEquals("image/jpeg", photo.text("mimeType"))
        assertEquals("4000", photo.text("width"))
        assertEquals("3000", photo.text("height"))
        assertEquals("2000000", photo.text("sizeBytes"))
        assertEquals("Camera", photo.text("folder"))
        assertEquals(13.5, photo.getValue("lat").jsonPrimitive.double, 0.001)
        assertEquals(100.5, photo.getValue("lon").jsonPrimitive.double, 0.001)
        assertFalse(events.any { "private-name" in it.payload || "invented-name" in it.payload })
        // No date taken: the date added stands in for it.
        assertEquals(NOW - HOUR, events[1].occurredAtMs)
        val video = events[2].data()
        assertEquals("12", video.text("durationSec"))
        assertFalse(video.containsKey("lat"))
    }

    @Test
    fun photoLocationNeedsItsPermissionAndAFailureOnlyLeavesItOut() {
        startTracking()
        allowMedia()
        val id = phone.photo(NOW - 2 * HOUR)
        phone.media.files[id.toString()] = jpegAt(13.5, 100.5)

        collect()
        assertFalse(queued().single().data().containsKey("lat"))

        allow(Manifest.permission.ACCESS_MEDIA_LOCATION)
        // This one has no file to open.
        phone.photo(NOW - HOUR)
        assertEquals(1, collect())
        assertFalse(queued().last().data().containsKey("lat"))
    }

    private fun jpegAt(lat: Double, lon: Double): File {
        val file = File.createTempFile("photo", ".jpg", app.cacheDir)
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        ExifInterface(file).apply {
            setLatLong(lat, lon)
            saveAttributes()
        }
        return file
    }

    // Off means off.

    @Test
    fun theFirstCollectionLooksBackSevenDays() {
        startTracking(NOW - MINUTE)
        allowEverything()
        phone.call(NOW - 8 * DAY)
        phone.call(NOW - 6 * DAY)
        phone.sms(NOW - 8 * DAY, "Too old")
        phone.sms(NOW - 6 * DAY, "Recent")
        phone.photo(NOW - 8 * DAY)
        phone.photo(NOW - 6 * DAY)
        // Added this week, but taken long before: still too old.
        phone.photo(NOW - DAY, takenMs = NOW - 400 * DAY)
        health.stepBuckets = listOf(steps(NOW - 8 * DAY), steps(NOW - 6 * DAY))

        assertEquals(4, collect())

        assertEquals(listOf("call", "media", "sms", "steps"), queued().map { it.kind }.sorted())
        assertTrue(queued().all { it.occurredAtMs == NOW - 6 * DAY })
        assertTrue(health.reads.all { it.second >= NOW - 7 * DAY })
    }

    @Test
    fun nothingFromTheOffPeriodIsEverRead() {
        val off = NOW - 2 * DAY
        val onAgain = NOW - DAY
        startTracking(NOW - 3 * DAY)
        allowEverything()
        assertEquals(0, collect(NOW - 3 * DAY))
        prefs.setEnabled(false, off)
        assertEquals(0, collect(off + HOUR))
        phone.call(off + HOUR)
        phone.sms(off + HOUR, "While off")
        phone.photo(off + HOUR)
        // Taken while off and only added afterwards, and the reverse.
        phone.photo(onAgain + HOUR, takenMs = off + HOUR)
        phone.photo(off + 2 * HOUR, takenMs = onAgain + HOUR)
        health.stepBuckets = listOf(steps(off + HOUR), steps(onAgain + HOUR))
        health.sessions = listOf(
            ExerciseItem("off", off + HOUR, off + 2 * HOUR, "running", null),
            ExerciseItem("straddling", onAgain - HOUR, onAgain + HOUR, "running", null),
        )
        prefs.setEnabled(true, onAgain)
        phone.call(onAgain + HOUR)
        phone.sms(onAgain + HOUR, "After")
        phone.callLog.queries.clear()
        phone.messages.queries.clear()
        phone.media.queries.clear()
        health.reads.clear()

        collect()

        assertEquals(listOf("call", "sms", "steps"), queued().map { it.kind }.sorted())
        assertTrue(queued().all { it.occurredAtMs == onAgain + HOUR })
        // The providers and Health Connect were never even asked about the off period.
        assertTrue(phone.callLog.queries.all { it.selectionArgs[0].toLong() >= onAgain })
        assertTrue(phone.messages.queries.all { it.selectionArgs[0].toLong() >= onAgain })
        assertTrue(phone.media.queries.all { it.selectionArgs[0].toLong() * 1_000L >= onAgain })
        assertTrue(health.reads.isNotEmpty() && health.reads.all { it.second >= onAgain })
    }

    @Test
    fun aSourceAllowedLaterDoesNotReachBackIntoAnOffPeriod() {
        val onAgain = NOW - DAY
        startTracking(NOW - 5 * DAY)
        prefs.setEnabled(false, NOW - 3 * DAY)
        prefs.setEnabled(true, onAgain)
        phone.call(NOW - 4 * DAY)
        phone.call(NOW - 2 * DAY)
        phone.call(onAgain + HOUR)
        assertEquals(0, collect(NOW - HOUR))

        allowCalls()
        assertEquals(1, collect())

        assertEquals(onAgain + HOUR, queued().single().occurredAtMs)
    }

    @Test
    fun switchingOffWhileASourceIsBeingReadQueuesNothing() {
        startTracking()
        health.granted = ALL_HEALTH
        health.stepBuckets = listOf(steps(NOW - 5 * HOUR))
        health.onRead = { prefs.setEnabled(false, NOW) }

        assertEquals(0, collect())

        assertTrue(queued().isEmpty())
        assertEquals(SourceCursorStore(app).load("steps")?.startMs, SourceCursorStore(app).load("steps")?.markerMs)
    }

    // Cursors.

    @Test
    fun anUploadedRowIsNotQueuedAgainAndIdsAreDeterministic() {
        startTracking()
        allowEverything()
        phone.call(NOW - 5 * HOUR)
        phone.sms(NOW - 5 * HOUR, "Example")
        phone.photo(NOW - 5 * HOUR)
        phone.video(NOW - 5 * HOUR)
        health.stepBuckets = listOf(steps(NOW - 5 * HOUR))
        health.heartBuckets = listOf(heart(NOW - 5 * HOUR))
        health.sessions = listOf(ExerciseItem("record-1", NOW - 5 * HOUR, NOW - 4 * HOUR, "walking", null))
        assertEquals(7, collect())
        val first = queued().map { it.id }.toSet()
        upload()

        assertEquals(0, collect(NOW + MINUTE))

        // Even with the cursors gone, reading the same rows again gives the same ids.
        app.getSharedPreferences("everything_source_cursors", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(7, collect(NOW + 2 * MINUTE))
        assertEquals(first, queued().map { it.id }.toSet())
    }

    @Test
    fun aRowWrittenBehindTheMarkerIsStillPickedUpOnce() {
        startTracking()
        allowCalls()
        phone.call(NOW - HOUR, number = "000-000-0001")
        assertEquals(1, collect())
        upload()

        // A long call is written when it ends, with the time it started.
        phone.call(NOW - 3 * HOUR, number = "000-000-0002")

        assertEquals(1, collect(NOW + MINUTE))
        assertEquals("000-000-0002", queued().single().data().text("number"))
        assertEquals(0, collect(NOW + 2 * MINUTE))
    }

    @Test
    fun aBacklogIsTakenInBoundedRuns() {
        startTracking()
        allowCalls()
        repeat(1_100) { phone.call(NOW - 2 * DAY + it * MINUTE) }

        assertEquals(500, collect())
        upload()
        assertEquals(500, collect())
        upload()
        assertEquals(100, collect())
        upload()
        assertEquals(0, collect())
    }

    @Test
    fun manyRowsAtTheSameMomentAreAllTaken() {
        startTracking()
        allowCalls()
        repeat(700) { phone.call(NOW - HOUR, number = "000-$it") }

        assertEquals(500, collect())
        upload()
        assertEquals(200, collect())
    }

    @Test
    fun theMarkerNeverMovesBack() {
        val cursor = SourceCursor(startMs = 0L, markerMs = 10 * DAY, recent = mapOf("old" to 8 * DAY, "new" to 10 * DAY))

        val next = cursor.advance(9 * DAY, mapOf("late" to 10 * DAY - HOUR), DAY)

        assertEquals(10 * DAY, next.markerMs)
        assertEquals(setOf("new", "late"), next.recent.keys)
    }

    // Health Connect.

    @Test
    fun aBucketIsSentOnlyTwoHoursAfterItEnded() {
        startTracking()
        health.granted = ALL_HEALTH
        val ready = NOW - 2 * HOUR - 15 * MINUTE
        val tooFresh = NOW - 2 * HOUR
        health.stepBuckets = listOf(steps(ready), steps(tooFresh))
        health.heartBuckets = listOf(heart(ready), heart(tooFresh))

        assertEquals(2, collect())

        assertTrue(health.reads.filter { it.first != "exercise" }.all { it.third == NOW - 2 * HOUR })
        val (heartEvent, stepEvent) = queued().sortedBy { it.kind }
        assertEquals(PhoneEventRules.stepsId(ready), stepEvent.id)
        assertEquals(PhoneEventRules.heartRateId(ready), heartEvent.id)
        assertEquals("2027-01-02T09:45:00.000+07:00", stepEvent.data().text("startAt"))
        assertEquals("2027-01-02T10:00:00.000+07:00", stepEvent.data().text("endAt"))
        assertEquals("120", stepEvent.data().text("count"))
        assertEquals(
            listOf("60", "72", "90", "14"),
            listOf("min", "avg", "max", "samples").map { heartEvent.data().text(it) },
        )

        upload()
        assertEquals(2, collect(NOW + 30 * MINUTE))
        assertEquals(setOf(tooFresh), queued().map { it.occurredAtMs }.toSet())
    }

    @Test
    fun aWatchThatSyncsLateIsStillRead() {
        startTracking()
        health.granted = ALL_HEALTH
        assertEquals(0, collect())

        health.stepBuckets = listOf(steps(NOW - 20 * HOUR))

        assertEquals(1, collect(NOW + HOUR))
    }

    @Test
    fun theBucketInWhichTrackingCameBackOnIsNotRead() {
        startTracking(NOW - DAY)
        prefs.setEnabled(false, NOW - 5 * HOUR)
        prefs.setEnabled(true, NOW - 4 * HOUR + 7 * MINUTE)
        health.granted = ALL_HEALTH

        collect()

        val buckets = health.reads.filter { it.first != "exercise" }
        assertTrue(buckets.isNotEmpty() && buckets.all { it.second == NOW - 4 * HOUR + 15 * MINUTE })
    }

    @Test
    fun aLongGapIsReadInBoundedWindows() {
        startTracking()
        health.granted = setOf(HealthActivityPermissions.STEPS)
        collect()
        health.reads.clear()
        health.stepBuckets = listOf(steps(NOW + 15 * DAY))

        val later = NOW + 20 * DAY
        repeat(4) { collect(later) }

        assertTrue(health.reads.all { it.third - it.second <= 7 * DAY })
        assertEquals(later - 2 * HOUR, health.reads.last().third)
        assertEquals(1, queued().size)
    }

    @Test
    fun eachKindOfHealthDataHasItsOwnPermission() {
        startTracking()
        health.granted = setOf(HealthActivityPermissions.HEART_RATE)

        collect()

        assertEquals(listOf("heart_rate"), health.reads.map { it.first })
    }

    @Test
    fun workoutsAreSentOnceWithDistanceAndEnergyWhenAllowed() {
        startTracking()
        health.granted = ALL_HEALTH
        health.totals = ExerciseTotals(distanceM = 5_012.34, energyKcal = 321.06)
        health.sessions = listOf(
            ExerciseItem("record-1", NOW - 6 * HOUR, NOW - 5 * HOUR, "running", "Morning run"),
            ExerciseItem("record-2", NOW - 3 * HOUR, NOW - HOUR, "walking", null),
        )

        collect()

        val run = queued().single()
        assertEquals("exercise", run.kind)
        assertEquals("running", run.data().text("type"))
        assertEquals("Morning run", run.data().text("title"))
        assertEquals("5012.3", run.data().text("distanceM"))
        assertEquals("321.1", run.data().text("energyKcal"))
        upload()

        // The second one ended less than two hours before the first run.
        health.granted = setOf(HealthActivityPermissions.EXERCISE)
        assertEquals(1, collect(NOW + 2 * HOUR))
        val walk = queued().single().data()
        assertFalse(walk.containsKey("distanceM") || walk.containsKey("energyKcal") || walk.containsKey("title"))
        assertEquals(false to false, health.totalsAsked.last())
    }

    @Test
    fun aHealthConnectFailureMarksNothingReadAndIsLeftForAnHour() {
        startTracking()
        allowCalls()
        health.granted = ALL_HEALTH
        health.stepBuckets = listOf(steps(NOW - 5 * HOUR))
        health.failure = IllegalStateException("rate limited")
        phone.call(NOW - HOUR)

        assertEquals("other sources still run", 1, collect())
        health.failure = null
        health.reads.clear()
        assertEquals(0, collect(NOW + 59 * MINUTE))
        assertTrue(health.reads.isEmpty())

        assertEquals(1, collect(NOW + 61 * MINUTE))
    }

    @Test
    fun aRefusedHealthReadIsTriedAgainNextRun() {
        startTracking()
        health.granted = ALL_HEALTH
        health.stepBuckets = listOf(steps(NOW - 5 * HOUR))
        health.failure = SecurityException("no background read")

        assertEquals(0, collect())
        assertEquals(listOf("steps", "heart_rate", "exercise"), health.reads.map { it.first })

        health.failure = null
        assertEquals(1, collect(NOW + MINUTE))
    }

    @Test
    fun withoutHealthConnectTheOtherSourcesStillRun() {
        startTracking()
        allowCalls()
        health.status = HealthAvailability.UNAVAILABLE
        health.granted = ALL_HEALTH
        phone.call(NOW - HOUR)

        assertEquals(1, collect())

        assertTrue(health.reads.isEmpty())
    }

    // Permissions.

    @Test
    fun theHealthRowNeedsAllThreeKindsAndBackgroundReading() = runTest {
        val all = ALL_HEALTH + HealthActivityPermissions.BACKGROUND
        health.granted = all
        assertEquals(SourceAccess.ALLOWED, PhoneSourceAccess.health(health))
        health.granted = all - HealthActivityPermissions.DISTANCE - HealthActivityPermissions.ENERGY
        assertEquals(SourceAccess.ALLOWED, PhoneSourceAccess.health(health))
        for (needed in listOf(
            HealthActivityPermissions.STEPS,
            HealthActivityPermissions.HEART_RATE,
            HealthActivityPermissions.EXERCISE,
            HealthActivityPermissions.BACKGROUND,
        )) {
            health.granted = all - needed
            assertEquals(needed, SourceAccess.NOT_ALLOWED, PhoneSourceAccess.health(health))
        }
        health.status = HealthAvailability.UNAVAILABLE
        assertEquals(SourceAccess.UNAVAILABLE, PhoneSourceAccess.health(health))
    }

    @Test
    fun theManifestDeclaresEveryPermissionThatCanBeAsked() {
        @Suppress("DEPRECATION")
        val declared = app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            .orEmpty()
            .toSet()
        val asked = PhoneSource.entries.flatMap { PhoneSourceAccess.runtimePermissions(it).toList() } +
            HealthActivityPermissions.requestable(backgroundSupported = true)

        assertEquals(emptyList<String>(), asked.filterNot { it in declared })
        assertFalse(Manifest.permission.READ_CONTACTS in declared)
    }

    @Test
    @Config(sdk = [32])
    fun olderPhonesUseTheStoragePermissionForMedia() {
        assertEquals(
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION),
            PhoneSourceAccess.runtimePermissions(PhoneSource.MEDIA).toList(),
        )
        allow(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertTrue(PhoneSourceAccess.hasMedia(app))
    }

    @Test
    fun openingTheAppAsksForNothing() {
        initWorkManager()
        startTracking()

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    // Where collection runs.

    private fun initWorkManager() = WorkManagerTestInitHelper.initializeTestWorkManager(
        app,
        Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
    )

    @Test
    fun theUploadWorkerCollectsBeforeItUploads() = runTest {
        resetAppDatabase()
        initWorkManager()
        val server = MockWebServer()
        server.start()
        try {
            ServerConfigStore(app).save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-test-1")
            server.enqueue(MockResponse().setBody("""{"accepted":1,"duplicates":0,"rejectedIds":[]}"""))
            val now = System.currentTimeMillis()
            prefs.setEnabled(true, now - DAY)
            allowCalls()
            phone.call(now - HOUR)

            TestListenableWorkerBuilder<ActivityUploadWorker>(app).build().doWork()

            val body = server.takeRequest().body.readUtf8()
            assertTrue("\"kind\":\"call\"" in body)
            assertEquals(0, EverythingDatabase.getInstance(app).trackedEventDao().count())
        } finally {
            server.shutdown()
            resetAppDatabase()
        }
    }

    @Test
    fun thePeriodicSyncQueuesTheWorkerWhenTrackingIsOnAndNothingIsWaiting() = runTest {
        initWorkManager()
        val server = MockWebServer()
        server.start()
        try {
            val config = ServerConfigStore(app)
            config.save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-test-1")
            repeat(4) { server.enqueue(MockResponse().setResponseCode(500)) }
            val noSleepOrWeight = HealthConnectReader(
                object : HealthConnectGateway {
                    override fun availability() = HealthAvailability.UNAVAILABLE
                    override suspend fun getGrantedPermissions() = emptySet<String>()
                    override fun isBackgroundReadSupported() = false
                    override suspend fun getChangesToken(
                        recordType: KClass<out androidx.health.connect.client.records.Record>,
                    ) = ""
                    override suspend fun getChanges(token: String) = throw UnsupportedOperationException()
                    override suspend fun <T : androidx.health.connect.client.records.Record> readRecords(
                        request: androidx.health.connect.client.request.ReadRecordsRequest<T>,
                    ) = throw UnsupportedOperationException()
                },
            )
            suspend fun periodicSync() = SyncWorker.syncNow(
                app,
                EverythingApi(),
                db.outboxDao(),
                config,
                noSleepOrWeight,
                forceRefreshLists = true,
                trackedEventDao = db.trackedEventDao(),
            )
            fun queuedWork() = WorkManager.getInstance(app)
                .getWorkInfosForUniqueWork(ActivityUploader.ACTIVITY_UPLOAD_WORK_NAME)
                .get()

            periodicSync()
            assertTrue(queuedWork().isEmpty())
            prefs.setEnabled(true)
            periodicSync()
            assertEquals(1, queuedWork().size)
        } finally {
            server.shutdown()
        }
    }

    private fun resetAppDatabase() {
        EverythingDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private fun steps(startMs: Long) = StepsBucket(startMs, startMs + PhoneEventRules.BUCKET_MS, 120L)

    private fun heart(startMs: Long) =
        HeartRateBucket(startMs, startMs + PhoneEventRules.BUCKET_MS, min = 60L, avg = 72L, max = 90L, samples = 14L)
}
