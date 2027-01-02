package com.fromsukong.everything

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactHistoryResponse
import com.fromsukong.everything.money.ContactMeetingRequest
import com.fromsukong.everything.money.ContactsListResponse
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.PutContactRequest
import com.fromsukong.everything.money.buildPutContactJson
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ContactCrmApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = EverythingApi()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun config(): ServerConfig = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "test-token",
        deviceId = "phone-1",
    )

    @Test
    fun putContactAlwaysSendsProfileFieldsAndClearsBlanks() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"contact":{"id":"c-1","name":"Alex","note":"Brother","relationship":"Family","howMet":"Book club","firstMetOn":"2024-05-01","birthday":"1990-03-12","balanceSatang":0,"lastMetOn":"2027-01-01","minutesTogether90d":90}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"contact":{"id":"c-1","name":"Alex","balanceSatang":0}}""",
            ),
        )

        val full = api.putContact(
            config(),
            "c-1",
            PutContactRequest(
                name = " Alex ",
                note = "Brother",
                relationship = "Family",
                howMet = "Book club",
                firstMetOn = "2024-05-01",
                birthday = "1990-03-12",
            ),
        )
        assertTrue(full.isSuccess)
        val req1 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", req1.method)
        assertEquals("/v1/contacts/c-1", req1.path)
        assertEquals("Bearer test-token", req1.getHeader("Authorization"))
        assertTrue(req1.getHeader("Content-Type").orEmpty().startsWith("application/json"))
        assertEquals(
            """{"name":"Alex","note":"Brother","relationship":"Family","howMet":"Book club","firstMetOn":"2024-05-01","birthday":"1990-03-12"}""",
            req1.body.readUtf8(),
        )
        val parsed = full.getOrThrow().contact
        assertEquals("Family", parsed.relationship)
        assertEquals("Book club", parsed.howMet)
        assertEquals("2024-05-01", parsed.firstMetOn)
        assertEquals("1990-03-12", parsed.birthday)
        assertEquals("2027-01-01", parsed.lastMetOn)
        assertEquals(90L, parsed.minutesTogether90d)

        // Blank optional fields are sent as explicit nulls (clear), not omitted.
        val cleared = api.putContact(
            config(),
            "c-1",
            PutContactRequest(name = "Alex", note = " ", relationship = "", howMet = null, birthday = "  "),
        )
        assertTrue(cleared.isSuccess)
        val req2 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals(
            """{"name":"Alex","note":null,"relationship":null,"howMet":null,"firstMetOn":null,"birthday":null}""",
            req2.body.readUtf8(),
        )
        val minimal = cleared.getOrThrow().contact
        assertNull(minimal.relationship)
        assertNull(minimal.howMet)
        assertNull(minimal.firstMetOn)
        assertNull(minimal.birthday)
        assertFalse(minimal.hasPhoto)
        assertNull(minimal.photoUpdatedAt)
        assertNull(minimal.lastMetOn)
        assertNull(minimal.minutesTogether90d)
        assertEquals(
            """{"name":"Alex","note":null,"relationship":null,"howMet":null,"firstMetOn":null,"birthday":null}""",
            buildPutContactJson(PutContactRequest("Alex")),
        )
    }

    @Test
    fun contactsListRequestAndOldServerResponseDecode() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"contacts":[{"id":"c-1","name":"Alex","note":"Brother","balanceSatang":6000}]}""",
            ),
        )
        val res = api.fetchContacts(config())
        assertTrue(res.isSuccess)
        val req = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("GET", req.method)
        assertEquals("/v1/contacts", req.path)
        assertEquals("Bearer test-token", req.getHeader("Authorization"))
        val old = res.getOrThrow().contacts.single()
        assertEquals("Alex", old.name)
        assertEquals(6_000L, old.balanceSatang)
        assertNull(old.relationship)
        assertNull(old.howMet)
        assertNull(old.firstMetOn)
        assertNull(old.birthday)
        assertFalse(old.hasPhoto)
        assertNull(old.photoUpdatedAt)
        assertNull(old.lastMetOn)
        assertNull(old.minutesTogether90d)
    }

    @Test
    fun lenientPhotoVersionAndUnknownFieldsDecode() {
        val decoded = MoneyJson.decodeFromString<ContactsListResponse>(
            """{"contacts":[{"id":"c-1","name":"Alex","relationship":"Friend","hasPhoto":true,"photoUpdatedAt":1730000000,"lastMetOn":"2027-01-01","minutesTogether90d":45,"futureField":"ignored"}]}""",
        )
        val contact = decoded.contacts.single()
        assertTrue(contact.hasPhoto)
        assertEquals("1730000000", contact.photoUpdatedAt)
        assertEquals("Friend", contact.relationship)
        assertEquals(45L, contact.minutesTogether90d)

        val nullVersion = MoneyJson.decodeFromString<ContactDto>(
            """{"id":"c-1","name":"Alex","photoUpdatedAt":null}""",
        )
        assertNull(nullVersion.photoUpdatedAt)
        val omitted = MoneyJson.decodeFromString<ContactDto>("""{"id":"c-1","name":"Alex"}""")
        assertNull(omitted.photoUpdatedAt)
        assertNull(omitted.lastMetOn)
        val nullNewFields = MoneyJson.decodeFromString<ContactDto>(
            """{"id":"c-1","name":"Alex","hasPhoto":null,"relationship":null,"howMet":null,"firstMetOn":null,"birthday":null,"lastMetOn":null,"minutesTogether90d":null}""",
        )
        assertFalse(nullNewFields.hasPhoto)
        assertNull(nullNewFields.relationship)
        assertNull(nullNewFields.minutesTogether90d)
    }

    @Test
    fun photoEndpointsUseRawJpegAndTolerantResponse() = runBlocking {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"contact":{"id":"c-1","name":"Alex","hasPhoto":true,"photoUpdatedAt":"v2"}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"c-1","name":"Alex","hasPhoto":true,"photoUpdatedAt":"v3"}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(jpegBytes)))
        server.enqueue(MockResponse().setResponseCode(204))

        val wrapped = api.putContactPhoto(config(), "c-1", jpegBytes)
        assertTrue(wrapped.isSuccess)
        assertEquals("v2", wrapped.getOrThrow()?.photoUpdatedAt)
        val req1 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", req1.method)
        assertEquals("/v1/contacts/c-1/photo", req1.path)
        assertEquals("Bearer test-token", req1.getHeader("Authorization"))
        assertEquals("image/jpeg", req1.getHeader("Content-Type"))
        assertEquals(jpegBytes.toList(), req1.body.readByteArray().toList())

        val direct = api.putContactPhoto(config(), "c-1", jpegBytes)
        assertTrue(direct.isSuccess)
        assertEquals("v3", direct.getOrThrow()?.photoUpdatedAt)
        server.takeRequest(5, TimeUnit.SECONDS)

        val empty = api.putContactPhoto(config(), "c-1", jpegBytes)
        assertTrue(empty.isSuccess)
        assertNull(empty.getOrThrow())
        server.takeRequest(5, TimeUnit.SECONDS)

        val fetched = api.fetchContactPhoto(config(), "c-1")
        assertTrue(fetched.isSuccess)
        assertEquals(jpegBytes.toList(), fetched.getOrThrow().toList())
        val reqGet = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("GET", reqGet.method)
        assertEquals("/v1/contacts/c-1/photo", reqGet.path)
        assertEquals("Bearer test-token", reqGet.getHeader("Authorization"))

        val deleted = api.deleteContactPhoto(config(), "c-1")
        assertTrue(deleted.isSuccess)
        val reqDelete = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", reqDelete.method)
        assertEquals("/v1/contacts/c-1/photo", reqDelete.path)
        assertEquals("Bearer test-token", reqDelete.getHeader("Authorization"))

        // A 404 on the photo endpoint is recognizable so the app can hide photos silently.
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        val missing = api.fetchContactPhoto(config(), "c-1")
        assertTrue(missing.isFailure)
        assertTrue((missing.exceptionOrNull() as HttpStatusException).isNotFound)
        server.takeRequest(5, TimeUnit.SECONDS)
        Unit
    }

    @Test
    fun historyQueryAndMeetingPutAndDeleteMatchContract() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"entries":[{"id":"h-1","date":"2027-01-02","startIso":null,"minutes":null,"title":"Coffee","source":"log"},{"id":"h-2","date":"2026-12-30","startIso":"2026-12-30T09:00:00+07:00","minutes":90,"title":"Studio","source":"block"}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"entries":[]}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(204))

        val history = api.fetchContactHistory(config(), "c-1")
        assertTrue(history.isSuccess)
        val req1 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("GET", req1.method)
        assertEquals("/v1/contacts/c-1/history?limit=50", req1.path)
        assertEquals("Bearer test-token", req1.getHeader("Authorization"))
        val entries = history.getOrThrow().entries
        assertEquals(2, entries.size)
        assertEquals("log", entries[0].source)
        assertNull(entries[0].minutes)
        assertEquals(90L, entries[1].minutes)
        assertEquals("Studio", entries[1].title)

        val limited = api.fetchContactHistory(config(), "c-1", limit = 20)
        assertTrue(limited.isSuccess)
        assertEquals(emptyList<Any>(), limited.getOrThrow().entries)
        assertEquals("/v1/contacts/c-1/history?limit=20", server.takeRequest(5, TimeUnit.SECONDS)!!.path)

        val missing = api.fetchContactHistory(config(), "c-1")
        assertTrue(missing.isFailure)
        assertTrue((missing.exceptionOrNull() as HttpStatusException).isNotFound)
        server.takeRequest(5, TimeUnit.SECONDS)

        val noNote = api.putContactMeeting(
            config(),
            "c-1",
            "meeting-1",
            ContactMeetingRequest(date = "2027-01-02", note = null),
        )
        assertTrue(noNote.isSuccess)
        val reqPut1 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("PUT", reqPut1.method)
        assertEquals("/v1/contacts/c-1/meetings/meeting-1", reqPut1.path)
        assertEquals("Bearer test-token", reqPut1.getHeader("Authorization"))
        assertEquals("""{"date":"2027-01-02"}""", reqPut1.body.readUtf8())

        val withNote = api.putContactMeeting(
            config(),
            "c-1",
            "meeting-1",
            ContactMeetingRequest(date = "2027-01-02", note = "Coffee catch-up"),
        )
        assertTrue(withNote.isSuccess)
        val reqPut2 = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("""{"date":"2027-01-02","note":"Coffee catch-up"}""", reqPut2.body.readUtf8())

        val deleted = api.deleteContactMeeting(config(), "c-1", "meeting-1")
        assertTrue(deleted.isSuccess)
        val reqDel = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", reqDel.method)
        assertEquals("/v1/contacts/c-1/meetings/meeting-1", reqDel.path)
        assertEquals("Bearer test-token", reqDel.getHeader("Authorization"))

        assertEquals(
            emptyList<Any>(),
            MoneyJson.decodeFromString<ContactHistoryResponse>("{}").entries,
        )
        assertNotNull(MoneyJson)
    }
}
