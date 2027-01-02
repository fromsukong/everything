package com.fromsukong.everything

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.NotificationCaptureService
import com.fromsukong.everything.money.NotificationSnapshot
import com.fromsukong.everything.reminders.BootReceiver
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.tracking.ActivityUploader
import com.fromsukong.everything.tracking.NotificationDeduper
import com.fromsukong.everything.tracking.TrackingPrefs
import com.fromsukong.everything.tracking.TrackingRules
import com.fromsukong.everything.tracking.TrackingService
import com.fromsukong.everything.tracking.TrackingStatusHelper
import com.fromsukong.everything.tracking.UsageCollector
import com.fromsukong.everything.ui.MainViewModel
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.lang.reflect.Proxy
import java.time.Duration
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowService

private const val OWN_PACKAGE = "com.fromsukong.everything"
private const val WORKER_CLASS = "com.fromsukong.everything.tracking.ActivityUploadWorker"
private const val LOCATION_NOTIFICATION_ID = 41001
private const val BATCH_PATH = "/v1/activity/batch"

/** Android 14+ refuses the location type for a background start without "all the time". */
@Implements(Service::class)
class LocationRefusingShadowService : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) {
        attemptedTypes.add(foregroundServiceType)
        if (foregroundServiceType == ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) {
            throw SecurityException("location type refused")
        }
        super.startForeground(id, notification, foregroundServiceType)
    }

    companion object {
        val attemptedTypes = mutableListOf<Int>()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TrackingReviewFixesTest {
    private lateinit var app: Application
    private lateinit var db: EverythingDatabase
    private lateinit var prefs: TrackingPrefs
    private lateinit var configStore: ServerConfigStore
    private lateinit var server: MockWebServer
    private val api = EverythingApi()
    private var activityStatus = 200

    private val unavailableHealth = HealthConnectReader(
        object : HealthConnectGateway {
            override fun availability() = HealthAvailability.UNAVAILABLE
            override suspend fun getGrantedPermissions() = emptySet<String>()
            override fun isBackgroundReadSupported() = false
            override suspend fun getChangesToken(recordType: KClass<out androidx.health.connect.client.records.Record>) = ""
            override suspend fun getChanges(token: String) = throw UnsupportedOperationException()
            override suspend fun <T : androidx.health.connect.client.records.Record> readRecords(
                request: androidx.health.connect.client.request.ReadRecordsRequest<T>,
            ) = throw UnsupportedOperationException()
        },
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        // The app database is a process-wide singleton; each test needs its own.
        EverythingDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        db = Room.inMemoryDatabaseBuilder(app, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = TrackingPrefs(app)
        configStore = ServerConfigStore(app)
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == BATCH_PATH -> MockResponse().setResponseCode(activityStatus).setBody("""{"accepted":1}""")
                    path.startsWith("/v1/today") -> MockResponse().setBody("""{"todayDateBkk":"2027-01-02"}""")
                    path.startsWith("/v1/tasks") -> MockResponse().setBody("""{"tasks":[]}""")
                    path.startsWith("/v1/blocks") -> MockResponse().setBody("""{"blocks":[]}""")
                    else -> MockResponse().setBody("{}")
                }
            }
        }
        server.start()
        configStore.save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-test-1")
    }

    @After
    fun tearDown() {
        TrackingService.locationClientFactory = { LocationServices.getFusedLocationProviderClient(it) }
        LocationRefusingShadowService.attemptedTypes.clear()
        server.shutdown()
        db.close()
    }

    private fun screenRows(count: Int): List<TrackedEventEntity> = (1..count).map { i ->
        TrackedEventEntity("row-$i", "screen", 1_800_000_000_000L + i, TrackingRules.buildScreenPayload("on"))
    }

    /** Drains the recorded requests and returns how many were activity batches. */
    private fun activityRequests(): Int =
        generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .count { it.path == BATCH_PATH }

    private fun uploadWork(): List<WorkInfo> =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(ActivityUploader.ACTIVITY_UPLOAD_WORK_NAME).get()

    private fun await(what: String, condition: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    private fun grantUsageAccess() {
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
    }

    private fun grantAllTimeLocation() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )
    }

    private fun drainStartedServices() {
        while (shadowOf(app).nextStartedService != null) Unit
    }

    private fun collectedPackages(rows: List<TrackedEventEntity>): List<String> = rows.map {
        EverythingJson.parseToJsonElement(it.payload).jsonObject.getValue("package").jsonPrimitive.content
    }

    // 1. Off means off.

    @Test
    fun usageFromTheOffPeriodIsNotCollectedAfterSwitchingOnAgain() = runTest {
        grantUsageAccess()
        val usage = shadowOf(app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager)
        val dao = db.trackedEventDao()
        val start = System.currentTimeMillis()
        val reEnabled = start + Duration.ofHours(1).toMillis()
        prefs.setEnabled(true, nowMs = start)
        UsageCollector.collectIfGranted(app, dao, prefs, start)
        prefs.setEnabled(false, nowMs = start + 500L)
        usage.addEvent("com.example.off", start + 1_000L, UsageEvents.Event.ACTIVITY_RESUMED)
        prefs.setEnabled(true, nowMs = reEnabled)
        usage.addEvent("com.example.on", reEnabled + 1_000L, UsageEvents.Event.ACTIVITY_RESUMED)

        UsageCollector.collectIfGranted(app, dao, prefs, reEnabled + 10_000L)

        assertEquals(listOf("com.example.on"), collectedPackages(dao.listOldest(10)))
    }

    @Test
    fun theFirstSwitchOnStillReadsEarlierUsage() = runTest {
        grantUsageAccess()
        val usage = shadowOf(app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager)
        val dao = db.trackedEventDao()
        val now = System.currentTimeMillis()
        usage.addEvent("com.example.before", now - Duration.ofDays(3).toMillis(), UsageEvents.Event.ACTIVITY_RESUMED)
        prefs.setEnabled(true)

        UsageCollector.collectIfGranted(app, dao, prefs, now + 1_000L)

        assertEquals(listOf("com.example.before"), collectedPackages(dao.listOldest(10)))
    }

    @Test
    fun switchingOffBeforeAnyCollectionStillStartsFromNowNextTime() {
        prefs.setEnabled(true, nowMs = 1_000L)
        prefs.setEnabled(false, nowMs = 2_000L)
        prefs.setEnabled(true, nowMs = 9_000L)
        assertEquals(9_000L, prefs.getLastUsageCollectedMs())
    }

    @Test
    fun aLateCollectionDoesNotMoveTheUsageMarkerBack() {
        prefs.setLastUsageCollectedMs(5_000L)
        prefs.setLastUsageCollectedMs(3_000L)
        assertEquals(5_000L, prefs.getLastUsageCollectedMs())
    }

    @Test
    fun aNotificationThatArrivedWhileOffIsNotRecordedAfterAReconnect() = runTest {
        val minute = 60_000L
        val now = System.currentTimeMillis()
        prefs.setEnabled(true, nowMs = now - 180 * minute)
        prefs.setEnabled(false, nowMs = now - 120 * minute)
        prefs.setEnabled(true, nowMs = now - 60 * minute)
        val service = Robolectric.buildService(NotificationCaptureService::class.java).create().get()
        val dao = EverythingDatabase.getInstance(app).trackedEventDao()

        service.onNotificationPosted(showingNotification("while off", now - 90 * minute))
        service.onNotificationPosted(showingNotification("while on", now - 30 * minute))

        await("the notification from the on period") { runBlocking { dao.count() } > 0 }
        Thread.sleep(300) // Room writes are asynchronous; give a wrong second row time to land.
        val titles = dao.listOldest(10).map {
            EverythingJson.parseToJsonElement(it.payload).jsonObject.getValue("title").jsonPrimitive.content
        }
        assertEquals(listOf("while on"), titles)
    }

    @Suppress("DEPRECATION")
    private fun showingNotification(title: String, postTime: Long): StatusBarNotification {
        val notification = Notification.Builder(app, "example")
            .setContentTitle(title)
            .setContentText("Example body")
            .build()
        return StatusBarNotification(
            "com.example.chat", "com.example.chat", postTime.toInt(), null, 10123, 0, 0,
            notification, Process.myUserHandle(), postTime,
        )
    }

    // 2. Permission granted from system settings.

    @Test
    fun resumingAfterGrantingLocationInSettingsStartsTheService() {
        grantUsageAccess()
        prefs.setEnabled(true)
        prefs.setLastUsageCollectedMs(1L)
        // No server: the view model must not leave a sync (and its lock) running after the test.
        configStore.clearCredentials()
        val viewModel = MainViewModel(app)
        // The marker moves once the view model's start-up work is past its own service start.
        await("start-up work") { (prefs.getLastUsageCollectedMs() ?: 0L) > 1L }
        drainStartedServices()
        grantAllTimeLocation()

        viewModel.refreshOnResume()

        assertEquals(TrackingService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    }

    // 3. App update.

    @Test
    fun anAppUpdateRestartsLocationLikeABoot() {
        val update = Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(app.packageName)
        val receivers = app.packageManager.queryBroadcastReceivers(update, 0)
        assertTrue(receivers.any { it.activityInfo.name == BootReceiver::class.java.name })
        grantAllTimeLocation()
        prefs.setEnabled(true)
        drainStartedServices()

        app.sendBroadcast(update)

        var started: Intent? = null
        await("service start") {
            started = started ?: shadowOf(app).nextStartedService
            started != null
        }
        assertEquals(TrackingService::class.java.name, started?.component?.className)
    }

    // 4. Activity upload has its own worker.

    @Test
    fun syncQueuesActivityForItsOwnWorkerInsteadOfUploadingIt() = runTest {
        val dao = db.trackedEventDao()
        dao.recordAll(screenRows(3))

        SyncWorker.syncNow(app, api, db.outboxDao(), configStore, unavailableHealth, trackedEventDao = dao)
        assertTrue("only the periodic run queues activity", uploadWork().isEmpty())
        SyncWorker.syncNow(
            app,
            api,
            db.outboxDao(),
            configStore,
            unavailableHealth,
            forceRefreshLists = true,
            trackedEventDao = dao,
        )

        assertEquals(0, activityRequests())
        assertEquals(3, dao.count())
        val work = uploadWork().single()
        assertTrue(work.tags.contains(WORKER_CLASS))
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
    }

    @Test
    fun anEventTriggeredUploadRunsTheActivityWorker() {
        ActivityUploader.enqueueThrottled(app)

        val work = uploadWork().single()
        assertTrue(work.tags.contains(WORKER_CLASS))
        assertFalse(work.tags.contains(SyncWorker::class.java.name))
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
    }

    @Test
    fun oneRunSendsACappedNumberOfBatches() = runTest {
        val dao = db.trackedEventDao()
        dao.recordAll(screenRows(3_000))

        ActivityUploader.uploadPending(api, configStore.load(), dao, prefs)

        assertEquals(5, activityRequests())
        assertEquals(500, dao.count())
    }

    @Test
    fun theWorkerQueuesItselfAgainUntilTheBacklogIsSent() = runTest {
        val dao = EverythingDatabase.getInstance(app).trackedEventDao()
        dao.recordAll(screenRows(3_000))
        val driver = requireNotNull(WorkManagerTestInitHelper.getTestDriver(app))

        ActivityUploader.enqueueThrottled(app)
        await("the backlog to drain") {
            uploadWork().filter { it.state == WorkInfo.State.ENQUEUED }.forEach {
                driver.setAllConstraintsMet(it.id)
                driver.setInitialDelayMet(it.id)
            }
            uploadWork().all { it.state.isFinished }
        }

        assertEquals(6, activityRequests())
        val runs = uploadWork()
        assertEquals(2, runs.size)
        assertTrue(runs.all { it.state == WorkInfo.State.SUCCEEDED && it.tags.contains(WORKER_CLASS) })
    }

    // 5. Server not ready.

    @Test
    fun afterARefusalNothingIsSentForAnHour() = runTest {
        val dao = db.trackedEventDao()
        dao.recordAll(screenRows(3))
        val t = System.currentTimeMillis()
        val minute = 60_000L

        for (status in listOf(404, 403)) {
            activityStatus = status
            prefs.setServerNotReady(false)
            ActivityUploader.uploadPending(api, configStore.load(), dao, prefs, nowMs = t)
            assertEquals(1, activityRequests())

            ActivityUploader.uploadPending(api, configStore.load(), dao, prefs, nowMs = t + 10 * minute)
            ActivityUploader.uploadPending(api, configStore.load(), dao, prefs, nowMs = t + 59 * minute)
            assertEquals(0, activityRequests())
            assertTrue("Settings keeps showing the message", prefs.isServerNotReady())
        }
        activityStatus = 200
        ActivityUploader.uploadPending(api, configStore.load(), dao, prefs, nowMs = t + 61 * minute)

        assertEquals(1, activityRequests())
        assertEquals(0, dao.count())
        assertFalse(prefs.isServerNotReady())
    }

    @Test
    fun noUploadWorkIsQueuedWhileBackingOff() = runTest {
        val dao = db.trackedEventDao()
        dao.recordAll(screenRows(1))
        activityStatus = 404
        ActivityUploader.uploadPending(api, configStore.load(), dao, prefs)

        ActivityUploader.enqueueThrottled(app)

        assertTrue(uploadWork().isEmpty())
    }

    @Test
    fun savingServerSettingsEndsTheBackOff() = runTest {
        val dao = db.trackedEventDao()
        dao.recordAll(screenRows(1))
        activityStatus = 403
        ActivityUploader.uploadPending(api, configStore.load(), dao, prefs)
        assertTrue(prefs.isServerNotReady())
        activityRequests()
        val baseUrl = configStore.load().baseUrl
        configStore.clearCredentials()
        val viewModel = MainViewModel(app)

        viewModel.saveSettings(baseUrl, "test-token-replaced", "android-test-1")

        assertFalse(prefs.isServerNotReady())
        // Let the sync that saving starts finish; left running it would keep syncMutex.
        await("the sync after saving") {
            viewModel.uiState.value.let { !it.isSyncing && it.snapshotFetchedAtMs != null }
        }
        activityStatus = 200
        ActivityUploader.uploadPending(api, configStore.load(), dao, prefs)
        assertEquals(0, dao.count())
    }

    // 6. Notifications still showing after a reconnect.

    @Test
    fun aNotificationSeenAgainAfterARestartKeepsItsId() {
        val snapshot = NotificationSnapshot(
            packageName = "com.example.chat",
            key = "0|com.example.chat|7|null|10123",
            flags = 0,
            notificationWhen = 1_000L,
            postTime = 500_000L,
            title = "Example title",
            bigText = null,
            textLines = null,
            text = "Example body",
        )
        // A fresh deduper stands for a restarted listener.
        fun idOf(value: NotificationSnapshot) = requireNotNull(
            TrackingRules.buildNotificationEvent(value, OWN_PACKAGE, null, { it }, NotificationDeduper()),
        ).id

        val first = idOf(snapshot)
        assertEquals(first, idOf(snapshot))
        assertNotEquals(first, idOf(snapshot.copy(postTime = 600_000L)))
        assertNotEquals(first, idOf(snapshot.copy(key = "other")))
        assertNotEquals(first, idOf(snapshot.copy(packageName = "com.example.other")))
        assertNotEquals(first, idOf(snapshot.copy(title = "Other title")))
        assertNotEquals(first, idOf(snapshot.copy(text = "Other body")))
    }

    // 7. One-time codes.

    @Test
    fun oneTimeCodesAreMaskedInEveryReportedForm() {
        val masked = listOf(
            "Your OTP is 123-456" to "Your OTP is ••••",
            "Your code is 123 456" to "Your code is ••••",
            "Your OTP is 1234-5678" to "Your OTP is ••••",
            "Your one-time password is 482910" to "Your one-time password is ••••",
            "Your one time PIN is 482910." to "Your one time PIN is ••••.",
            "Use 482910 to verify your sign-in" to "Use •••• to verify your sign-in",
            "PIN 482910" to "PIN ••••",
            "Temporary password: 482910" to "Temporary password: ••••",
            "เลขยืนยัน 482910" to "เลขยืนยัน ••••",
            "รหัส OTP ของคุณคือ 482 910" to "รหัส OTP ของคุณคือ ••••",
            "โอทีพี 482910" to "โอทีพี ••••",
            "พิน 4829" to "พิน ••••",
            "Your code is 123 456 5 min left" to "Your code is •••• 5 min left",
            "OTP step 2 123-456" to "OTP step 2 ••••",
        )
        for ((raw, expected) in masked) {
            assertEquals(expected, TrackingRules.redactOtp("", raw).second)
        }
    }

    @Test
    fun amountsAndUnrelatedNumbersStayIntact() {
        val kept = listOf(
            "OTP for 1,500.00 THB",
            "verify payment of 12500.00 baht",
            "ยืนยันรหัส ยอด 25,000.50 บาท",
            "code for rate 0.123456",
            "Your shopping order 123456 has shipped",
            "code help line 081 234 567",
        )
        for (value in kept) {
            assertEquals(value, TrackingRules.redactOtp("", value).second)
        }
        assertEquals(
            "OTP •••• for 12500.00 THB" to "ref ••••",
            TrackingRules.redactOtp("OTP 482910 for 12500.00 THB", "ref 4821"),
        )
    }

    // 8. Milliseconds.

    @Test
    fun occurredAtKeepsMilliseconds() {
        val ms = java.time.Instant.parse("2027-01-02T04:00:00.007Z").toEpochMilli()
        assertEquals("2027-01-02T11:00:00.007+07:00", TrackingRules.formatOccurredAtBkk(ms))
    }

    // 9. Location request failures.

    private fun fakeLocationClient(request: () -> Task<Void>): FusedLocationProviderClient =
        Proxy.newProxyInstance(
            FusedLocationProviderClient::class.java.classLoader,
            arrayOf(FusedLocationProviderClient::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "requestLocationUpdates" -> request()
                "removeLocationUpdates" -> Tasks.forResult<Void>(null)
                "hashCode" -> 1
                "equals" -> false
                "toString" -> "FakeLocationClient"
                else -> null
            }
        } as FusedLocationProviderClient

    @Test
    fun aFailedLocationRequestIsShownAndRetried() {
        grantAllTimeLocation()
        prefs.setEnabled(true)
        var calls = 0
        TrackingService.locationClientFactory = {
            fakeLocationClient {
                calls += 1
                if (calls == 1) Tasks.forException(IllegalStateException("unavailable")) else Tasks.forResult<Void>(null)
            }
        }
        val controller = Robolectric.buildService(TrackingService::class.java).create().startCommand(0, 1)
        try {
            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            fun title() = shadowOf(manager).getNotification(LOCATION_NOTIFICATION_ID)
                ?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, calls)
            assertNotEquals("Recording your location", title())

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))

            assertEquals(2, calls)
            assertEquals("Recording your location", title())
        } finally {
            controller.destroy()
        }
    }

    // 10. Foreground contract and approximate location.

    private fun assertForegroundThenStopped() {
        val controller = Robolectric.buildService(TrackingService::class.java).create().startCommand(0, 1)
        try {
            val shadow = shadowOf(controller.get())
            // The id survives removal of the notification; 0 means startForeground never succeeded.
            assertEquals(LOCATION_NOTIFICATION_ID, shadow.lastForegroundNotificationId)
            assertTrue(shadow.isForegroundStopped)
            assertTrue(shadow.isStoppedBySelf)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun aStartWithTrackingOffStillGoesForegroundBeforeStopping() {
        grantAllTimeLocation()
        assertForegroundThenStopped()
    }

    @Test
    fun aStartWithoutLocationPermissionStillGoesForegroundBeforeStopping() {
        prefs.setEnabled(true)
        assertForegroundThenStopped()
    }

    @Test
    @Config(sdk = [34], shadows = [LocationRefusingShadowService::class])
    fun aRefusedLocationTypeFallsBackToAShortService() {
        prefs.setEnabled(true)
        grantAllTimeLocation()
        val info = app.packageManager.getServiceInfo(
            ComponentName(app, TrackingService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertTrue(info.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE != 0)

        assertForegroundThenStopped()

        assertEquals(
            listOf(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
            ),
            LocationRefusingShadowService.attemptedTypes,
        )
    }

    @Test
    fun stoppingBeforeTheServiceIsForegroundLetsItStopItself() {
        grantAllTimeLocation()
        prefs.setEnabled(true)
        drainStartedServices()
        TrackingService.startIfEnabled(app)
        assertNotNull(shadowOf(app).nextStartedService)

        prefs.setEnabled(false)
        TrackingService.stop(app)

        assertNull("stopping now would crash the app", shadowOf(app).nextStoppedService)
        assertForegroundThenStopped()
    }

    @Test
    fun approximateLocationIsNotGrantedAndDoesNotRecord() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )
        prefs.setEnabled(true)
        drainStartedServices()

        val status = TrackingStatusHelper.read(app, prefs, waitingCount = 0)
        TrackingService.startIfEnabled(app)

        assertFalse(status.locationForegroundGranted)
        assertFalse(status.locationAllTimeGranted)
        assertNull(shadowOf(app).nextStartedService)
    }
}
