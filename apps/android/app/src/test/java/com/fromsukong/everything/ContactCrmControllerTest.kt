package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.ui.ContactProfileDraft
import com.fromsukong.everything.ui.ContactSheetState
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesController
import com.fromsukong.everything.ui.MoneyOwesUiState
import java.io.File
import java.time.ZonedDateTime
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
class ContactCrmControllerTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi
    private lateinit var cacheDir: File
    private lateinit var cache: ContactPhotoCache
    private lateinit var scope: CoroutineScope

    private val now = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
        api = EverythingApi(client)
        cacheDir = File(context.cacheDir, "contact_photos_test_${System.nanoTime()}")
        cache = ContactPhotoCache(cacheDir)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        db.close()
        cacheDir.deleteRecursively()
    }

    private fun config(): ServerConfig = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "test-token",
        deviceId = "phone-1",
    )

    private fun state(contacts: List<ContactDto>, detailSupported: Boolean = true): MutableStateFlow<MainUiState> =
        MutableStateFlow(
            MainUiState(
                config = config(),
                nowInstant = now,
                moneyOwes = MoneyOwesUiState(contacts = contacts),
            ),
        )

    private fun controller(
        state: MutableStateFlow<MainUiState>,
        onContactsChanged: () -> Unit = {},
    ): MoneyOwesController = MoneyOwesController(
        uiState = state,
        scope = scope,
        api = api,
        dao = db.outboxDao(),
        refreshMonth = {},
        photoCache = cache,
        onContactsChanged = onContactsChanged,
    )

    private suspend fun awaitUntil(timeoutMs: Long = 5_000, message: String = "condition", predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) delay(10)
        }
    }

    @Test
    fun missingPhotoAndHistory404HideFeaturesWithoutErrorBanner() = runBlocking {
        val state = state(
            listOf(
                ContactDto(
                    id = "c-1",
                    name = "Alex",
                    hasPhoto = true,
                    photoUpdatedAt = "v1",
                    lastMetOn = "2026-12-30",
                ),
            ),
        )
        val controller = controller(state)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        controller.fetchContactPhoto("c-1")
        awaitUntil(message = "photo support hidden") { !state.value.moneyOwes.photoSupported }
        assertNull(state.value.moneyOwes.photoError)
        val photoReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("GET", photoReq.method)
        assertEquals("/v1/contacts/c-1/photo", photoReq.path)
        assertNull(cache.read("c-1", "v1"))

        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        controller.loadContactDetail("c-1")
        awaitUntil(message = "detail 404 handled") {
            state.value.moneyOwes.contactDetails["c-1"]?.historySupported == false
        }
        val detail = state.value.moneyOwes.contactDetails.getValue("c-1")
        assertFalse(detail.historySupported)
        assertFalse(detail.meetingsSupported)
        assertNull(detail.historyError)
        assertFalse(detail.historyLoading)
        val historyReq = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("GET", historyReq.method)
        assertEquals("/v1/contacts/c-1/history?limit=50", historyReq.path)
    }

    @Test
    fun meeting404HidesActionRestoresLastMetAndLeavesNoBanner() = runBlocking {
        val state = state(listOf(ContactDto(id = "c-1", name = "Alex", lastMetOn = "2026-12-30")))
        val controller = controller(state)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        controller.logMeetingToday("c-1", "Coffee catch-up")
        awaitUntil(message = "meeting 404 handled") {
            state.value.moneyOwes.contactDetails["c-1"]?.meetingsSupported == false &&
                state.value.moneyOwes.contactDetails["c-1"]?.savingMeeting == false
        }
        val detail = state.value.moneyOwes.contactDetails.getValue("c-1")
        assertFalse(detail.meetingsSupported)
        assertNull(detail.meetingError)
        assertEquals("2026-12-30", state.value.moneyOwes.contacts.single().lastMetOn)
        assertNull(state.value.transientMessage)

        val req = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", req.method)
        assertTrue(req.path.orEmpty().startsWith("/v1/contacts/c-1/meetings/"))
        val body = req.body.readUtf8()
        assertTrue(body.contains(""""date":"2027-01-02""""))
        assertTrue(body.contains(""""note":"Coffee catch-up""""))
    }

    @Test
    fun photoFetchCacheUploadRemoveAnd413Flow() = runBlocking {
        val v1Bytes = byteArrayOf(1, 2, 3, 4)
        val uploadBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val state = state(
            listOf(
                ContactDto(
                    id = "c-1",
                    name = "Alex",
                    hasPhoto = true,
                    photoUpdatedAt = "v1",
                ),
            ),
        )
        val controller = controller(state)
        val recorded = Collections.synchronizedList(mutableListOf<RecordedRequest>())
        val serverBody = Collections.synchronizedList(mutableListOf<ByteArray>())
        var serverHasPhoto = true
        var serverVersion: String? = "v1"
        var rejectPut = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded.add(request)
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/v1/contacts/c-1/photo" ->
                        MockResponse().setResponseCode(200).setBody(okio.Buffer().write(v1Bytes))
                    request.method == "PUT" && path == "/v1/contacts/c-1/photo" -> {
                        serverBody.add(request.body.clone().readByteArray())
                        if (rejectPut) {
                            MockResponse().setResponseCode(413).setBody("""{"error":"too large"}""")
                        } else {
                            serverHasPhoto = true
                            serverVersion = "v2"
                            MockResponse().setResponseCode(200).setBody(
                                """{"contact":{"id":"c-1","name":"Alex","hasPhoto":true,"photoUpdatedAt":"v2"}}""",
                            )
                        }
                    }
                    request.method == "DELETE" && path == "/v1/contacts/c-1/photo" -> {
                        serverHasPhoto = false
                        serverVersion = null
                        MockResponse().setResponseCode(204)
                    }
                    request.method == "GET" && path == "/v1/contacts" -> MockResponse().setResponseCode(200).setBody(
                        """{"contacts":[{"id":"c-1","name":"Alex","hasPhoto":$serverHasPhoto,"photoUpdatedAt":${serverVersion?.let { "\"$it\"" } ?: "null"}}]}""",
                    )
                    else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
                }
            }
        }

        // Fetch fills the cache keyed by photoUpdatedAt and bumps the cache epoch.
        controller.fetchContactPhoto("c-1")
        awaitUntil(message = "photo cached") {
            state.value.moneyOwes.photoCacheEpoch > 0L &&
                cache.read("c-1", "v1") != null
        }
        assertTrue(state.value.moneyOwes.photoSupported)
        assertNull(state.value.moneyOwes.photoError)
        assertEquals(v1Bytes.toList(), cache.read("c-1", "v1")!!.toList())
        assertTrue(recorded.any { it.method == "GET" && it.path == "/v1/contacts/c-1/photo" })

        // Second request with the version already cached does not hit the network.
        val getsBefore = recorded.count { it.path == "/v1/contacts/c-1/photo" }
        controller.fetchContactPhoto("c-1")
        delay(100)
        assertEquals(getsBefore, recorded.count { it.path == "/v1/contacts/c-1/photo" })

        // Upload stores the new JPEG under the returned version and prunes old versions.
        val epochBeforeUpload = state.value.moneyOwes.photoCacheEpoch
        recorded.clear()
        controller.uploadContactPhoto("c-1", uploadBytes)
        awaitUntil(message = "photo uploaded") {
            state.value.moneyOwes.photoUploadingContactId == null &&
                state.value.moneyOwes.contacts.single().photoUpdatedAt == "v2" &&
                cache.read("c-1", "v2") != null
        }
        val updated = state.value.moneyOwes.contacts.single()
        assertTrue(updated.hasPhoto)
        assertEquals("v2", updated.photoUpdatedAt)
        assertTrue(state.value.moneyOwes.photoCacheEpoch > epochBeforeUpload)
        assertEquals("Photo saved", state.value.transientMessage)
        assertNull(state.value.moneyOwes.photoError)
        assertEquals(uploadBytes.toList(), cache.read("c-1", "v2")!!.toList())
        assertNull(cache.read("c-1", "v1"))
        val putReq = recorded.first { it.method == "PUT" && it.path == "/v1/contacts/c-1/photo" }
        assertEquals("image/jpeg", putReq.getHeader("Content-Type"))
        assertEquals(uploadBytes.toList(), serverBody.single().toList())

        // Removing deletes asset and cached bytes.
        recorded.clear()
        controller.removeContactPhoto("c-1")
        awaitUntil(message = "photo removed") {
            state.value.moneyOwes.photoUploadingContactId == null &&
                !state.value.moneyOwes.contacts.single().hasPhoto &&
                state.value.moneyOwes.contacts.single().photoUpdatedAt == null
        }
        assertNull(cache.read("c-1", "v2"))
        assertEquals("Photo removed", state.value.transientMessage)
        assertTrue(recorded.any { it.method == "DELETE" && it.path == "/v1/contacts/c-1/photo" })

        // 413 produces the friendly "too large" message and clears uploading state.
        rejectPut = true
        recorded.clear()
        controller.uploadContactPhoto("c-1", uploadBytes)
        awaitUntil(message = "413 handled") {
            state.value.moneyOwes.photoUploadingContactId == null && state.value.moneyOwes.photoError != null
        }
        assertEquals("Photo is too large.", state.value.moneyOwes.photoError)
        assertNull(cache.read("c-1", "v2"))
        assertTrue(recorded.any { it.method == "PUT" && it.path == "/v1/contacts/c-1/photo" })
        Unit
    }

    @Test
    fun meetingSuccessLogsTodayRefreshesHistoryAndNotifiesOverlay() = runBlocking {
        val state = state(listOf(ContactDto(id = "c-1", name = "Alex", lastMetOn = "2026-12-30")))
        val changed = AtomicInteger(0)
        val controller = controller(state) { changed.incrementAndGet() }
        val recorded = Collections.synchronizedList(mutableListOf<String>())
        val requestMethods = Collections.synchronizedList(mutableListOf<String>())
        val bodies = Collections.synchronizedList(mutableListOf<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded.add(request.path.orEmpty())
                requestMethods.add(request.method.orEmpty())
                bodies.add(request.body.clone().readUtf8())
                val path = request.path.orEmpty()
                return when {
                    request.method == "PUT" && path.startsWith("/v1/contacts/c-1/meetings/") ->
                        MockResponse().setResponseCode(200).setBody("{}")
                    request.method == "GET" && path == "/v1/contacts" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"contacts":[{"id":"c-1","name":"Alex","lastMetOn":"2027-01-02","minutesTogether90d":120,"relationship":"Friend"}]}""",
                        )
                    request.method == "GET" && path == "/v1/contacts/c-1/history?limit=50" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"entries":[{"id":"m-1","date":"2027-01-02","startIso":null,"minutes":null,"title":"Coffee catch-up","source":"log"}]}""",
                        )
                    else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
                }
            }
        }

        controller.logMeetingToday("c-1", "  Coffee catch-up  ")
        // Optimistic update: last met flips to today before the server responds.
        awaitUntil(message = "meeting success") {
            state.value.transientMessage == "Meeting logged" &&
                state.value.moneyOwes.contacts.single().minutesTogether90d == 120L &&
                state.value.moneyOwes.contactDetails["c-1"]?.history?.isNotEmpty() == true
        }
        val contact = state.value.moneyOwes.contacts.single()
        assertEquals("2027-01-02", contact.lastMetOn)
        assertEquals("Friend", contact.relationship)
        val detail = state.value.moneyOwes.contactDetails.getValue("c-1")
        assertFalse(detail.savingMeeting)
        assertNull(detail.meetingError)
        assertEquals("Coffee catch-up", detail.history.single().title)
        assertTrue(changed.get() >= 1)
        assertTrue(recorded.any { it.startsWith("/v1/contacts/c-1/meetings/") })
        assertTrue(recorded.contains("/v1/contacts/c-1/history?limit=50"))
        val putIndex = recorded.indexOfFirst { it.startsWith("/v1/contacts/c-1/meetings/") }
        assertEquals("PUT", requestMethods[putIndex])
        assertTrue(bodies[putIndex].contains(""""date":"2027-01-02""""))
        assertTrue(bodies[putIndex].contains(""""note":"Coffee catch-up""""))
        assertFalse(bodies[putIndex].contains("  Coffee"))
    }

    @Test
    fun saveContactSendsProfileAndUpdatesSheetAndList() = runBlocking {
        val state = MutableStateFlow(
            MainUiState(
                config = config(),
                nowInstant = now,
                moneyOwes = MoneyOwesUiState(
                    contacts = listOf(ContactDto(id = "c-1", name = "Alex")),
                    contactSheet = ContactSheetState(contact = ContactDto(id = "c-1", name = "Alex")),
                ),
            ),
        )
        val changed = AtomicInteger(0)
        val controller = controller(state) { changed.incrementAndGet() }
        val bodies = Collections.synchronizedList(mutableListOf<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "PUT" && path == "/v1/contacts/c-1" -> {
                        bodies.add(request.body.clone().readUtf8())
                        MockResponse().setResponseCode(200).setBody(
                            """{"contact":{"id":"c-1","name":"Alex","note":"Ramen","relationship":"Friend","howMet":"Book club","firstMetOn":"2024-05-01","birthday":"1990-03-12","balanceSatang":0}}""",
                        )
                    }
                    request.method == "GET" && path == "/v1/contacts" ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"contacts":[{"id":"c-1","name":"Alex","note":"Ramen","relationship":"Friend","howMet":"Book club","firstMetOn":"2024-05-01","birthday":"1990-03-12","balanceSatang":0}]}""",
                        )
                    else -> MockResponse().setResponseCode(404).setBody("not found")
                }
            }
        }

        controller.saveContact(
            "c-1",
            ContactProfileDraft(
                name = "Alex",
                note = "Ramen",
                relationship = "Friend",
                howMet = "Book club",
                firstMetOn = "2024-05-01",
                birthday = "1990-03-12",
            ),
        )
        awaitUntil(message = "contact saved") {
            state.value.moneyOwes.contactSheet?.contact?.relationship == "Friend" &&
                state.value.moneyOwes.contactSheet?.saving == false &&
                state.value.transientMessage == "Person saved"
        }
        assertEquals("Book club", state.value.moneyOwes.contactSheet?.contact?.howMet)
        assertEquals("1990-03-12", state.value.moneyOwes.contacts.single().birthday)
        assertTrue(changed.get() >= 1)
        assertNotNull(bodies.singleOrNull())
        assertTrue(bodies.single().contains(""""relationship":"Friend""""))
        assertTrue(bodies.single().contains(""""howMet":"Book club""""))
    }
}
