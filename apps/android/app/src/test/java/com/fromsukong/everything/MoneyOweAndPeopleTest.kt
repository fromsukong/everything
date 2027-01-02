package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarEventDto
import com.fromsukong.everything.calendar.DeviceCalendarEventsResponse
import com.fromsukong.everything.calendar.EventPersonDto
import com.fromsukong.everything.calendar.PutEventPeopleRequest
import com.fromsukong.everything.calendar.buildEventPeopleMap
import com.fromsukong.everything.calendar.formatCalendarKey
import com.fromsukong.everything.calendar.formatEventStartIso
import com.fromsukong.everything.calendar.matchPeopleForEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactsListResponse
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.OwesListResponse
import com.fromsukong.everything.money.PutContactRequest
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.money.TxOweViewDto
import com.fromsukong.everything.money.computeEffectiveOwnerPartSatang
import com.fromsukong.everything.money.computeEqualShareSatang
import com.fromsukong.everything.money.computeOweTotals
import com.fromsukong.everything.money.defaultPaidBackSatang
import com.fromsukong.everything.ui.components.DraftSplitEntry
import com.fromsukong.everything.ui.components.SplitDrafts
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.money.formatSatangAsInput
import com.fromsukong.everything.money.hasMixedOweKind
import com.fromsukong.everything.money.oweErrorMessage
import com.fromsukong.everything.money.remainingTxAmountSatang
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyOweAndPeopleTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(): ServerConfig = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "test-token",
        deviceId = "phone-1",
    )

    @Test
    fun splitMathCoversOwnerExampleAndThirds() {
        // Paid ฿120 (-12000 satang), split in half -> ฿60 share, owner part -฿60
        val halfShare = computeEqualShareSatang(-12_000L, 2)
        assertEquals(6_000L, halfShare)
        assertEquals(-6_000L, computeEffectiveOwnerPartSatang(-12_000L, emptyList(), listOf(halfShare)))

        // Paid ฿100 (-10000 satang), split in thirds -> 3333 satang each, owner absorbs remainder
        val thirdShare = computeEqualShareSatang(-10_000L, 3)
        assertEquals(3_333L, thirdShare)
        assertEquals(-6_667L, computeEffectiveOwnerPartSatang(-10_000L, emptyList(), listOf(thirdShare)))
        assertEquals(-3_334L, computeEffectiveOwnerPartSatang(-10_000L, emptyList(), listOf(thirdShare, thirdShare)))

        // Existing saved owe plus new draft share
        val existing = listOf(TxOweViewDto("o-1", "c-1", "Alex", OweKind.THEY_OWE, 4_000L))
        assertEquals(8_000L, remainingTxAmountSatang(-12_000L, existing))
        assertEquals(-5_000L, computeEffectiveOwnerPartSatang(-12_000L, existing, listOf(3_000L)))

        // Incoming tx cannot go below 0
        assertEquals(0L, computeEffectiveOwnerPartSatang(5_000L, emptyList(), listOf(6_000L)))
    }

    @Test
    fun paidBackDefaultUsesMinOfRemainingTxAndWhatTheyOwe() {
        // Incoming ฿100, they owe ฿60 -> default ฿60
        assertEquals(6_000L, defaultPaidBackSatang(10_000L, emptyList(), 6_000L))
        // Incoming ฿50, they owe ฿120 -> default ฿50
        assertEquals(5_000L, defaultPaidBackSatang(5_000L, emptyList(), 12_000L))
        // Already assigned ฿30 of ฿100, they owe ฿120 -> default ฿70
        val existing = listOf(TxOweViewDto("o-1", "c-1", "Alex", OweKind.THEY_PAID, 3_000L))
        assertEquals(7_000L, defaultPaidBackSatang(10_000L, existing, 12_000L))
        // They do not owe anything -> default 0
        assertEquals(0L, defaultPaidBackSatang(10_000L, emptyList(), 0L))
        assertEquals(0L, defaultPaidBackSatang(10_000L, emptyList(), -4_000L))
    }

    @Test
    fun mixedKindsAndBalancesAndFormattingWork() {
        val share = listOf(TxOweViewDto("o-1", "c-1", "Alex", OweKind.THEY_OWE, 6_000L))
        assertFalse(hasMixedOweKind(share, OweKind.THEY_OWE))
        assertTrue(hasMixedOweKind(share, OweKind.I_PAID))
        assertTrue(hasMixedOweKind(share, OweKind.THEY_PAID))

        val contacts = listOf(
            ContactDto("c-1", "Alex", balanceSatang = 6_000L),
            ContactDto("c-2", "Sam", balanceSatang = -4_000L),
            ContactDto("c-3", "Jordan", balanceSatang = 0L),
        )
        assertEquals(6_000L to 4_000L, computeOweTotals(contacts))
        assertEquals("owes you ฿60", formatContactBalanceStatus(6_000L))
        assertEquals("you owe ฿40", formatContactBalanceStatus(-4_000L))
        assertEquals("Settled", formatContactBalanceStatus(0L))
        assertEquals("60", formatSatangAsInput(6_000L))
        assertEquals("33.33", formatSatangAsInput(3_333L))
        assertEquals("", formatSatangAsInput(0L))

        // Privacy: toString redacts names and amounts
        assertFalse(contacts[0].toString().contains("Alex"))
        assertFalse(contacts[0].toString().contains("6000"))
        assertFalse(share[0].toString().contains("Alex"))
        assertFalse(EventPersonDto("c-1", "Alex").toString().contains("Alex"))
    }

    @Test
    fun parsesMonthOwesContactsAndBackwardsCompatibleJson() {
        val oldMonthJson = """
            {
              "month": "2027-01",
              "space": "personal",
              "spentSatang": 12000,
              "transactions": [
                {
                  "id": "tx-old",
                  "occurredAt": "2027-01-02T10:00:00+07:00",
                  "amountSatang": -12000,
                  "name": "Sample Shop",
                  "treatment": "spend",
                  "space": "personal"
                }
              ]
            }
        """.trimIndent()
        val oldDecoded = MoneyJson.decodeFromString<MoneyMonthDto>(oldMonthJson)
        assertEquals(0L, oldDecoded.owedToMeSatang)
        assertEquals(0L, oldDecoded.iOweSatang)
        assertEquals(-12_000L, oldDecoded.transactions.single().effectiveMyAmountSatang)
        assertTrue(oldDecoded.transactions.single().owes.isEmpty())

        val newMonthJson = """
            {
              "month": "2027-01",
              "space": "personal",
              "owedToMeSatang": 6000,
              "iOweSatang": 4000,
              "transactions": [
                {
                  "id": "tx-1",
                  "occurredAt": "2027-01-02T12:00:00+07:00",
                  "amountSatang": -12000,
                  "myAmountSatang": -6000,
                  "name": "Sample Noodle Shop",
                  "treatment": "spend",
                  "space": "personal",
                  "owes": [
                    {
                      "id": "owe-1",
                      "contactId": "c-1",
                      "contactName": "Alex",
                      "kind": "they_owe",
                      "amountSatang": 6000
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val newDecoded = MoneyJson.decodeFromString<MoneyMonthDto>(newMonthJson)
        assertEquals(6_000L, newDecoded.owedToMeSatang)
        assertEquals(4_000L, newDecoded.iOweSatang)
        val tx: MoneyMonthTxDto = newDecoded.transactions.single()
        assertEquals(-6_000L, tx.effectiveMyAmountSatang)
        assertEquals(1, tx.owes.size)
        assertEquals("Alex", tx.owes[0].contactName)

        val contactsDecoded = MoneyJson.decodeFromString<ContactsListResponse>(
            """{"contacts":[{"id":"c-1","name":"Alex","note":"Brother","balanceSatang":6000}]}""",
        )
        assertEquals(1, contactsDecoded.contacts.size)
        assertEquals(6_000L, contactsDecoded.contacts[0].balanceSatang)

        val owesDecoded = MoneyJson.decodeFromString<OwesListResponse>(
            """{"owes":[{"id":"o-1","contactId":"c-1","kind":"they_owe","amountSatang":6000,"txId":"tx-1","occurredOn":"2027-01-02"}]}""",
        )
        assertEquals("they_owe", owesDecoded.owes.single().kind)
    }

    @Test
    fun matchesCalendarEventsToPeopleByCalendarKeyEventIdAndStartIso() {
        assertEquals("phone-1:7", formatCalendarKey(" phone-1 ", 7L))

        val timedStartMs = ZonedDateTime.of(2027, 1, 2, 12, 30, 0, 500_000_000, BangkokZone)
            .toInstant()
            .toEpochMilli()
        assertEquals("2027-01-02T12:30:00+07:00", formatEventStartIso(timedStartMs, allDay = false))

        val allDayStartMs = LocalDate.of(2027, 1, 5)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        assertEquals("2027-01-05T00:00:00+07:00", formatEventStartIso(allDayStartMs, allDay = true))

        val responseJson = """
            {
              "calendars": [],
              "events": [
                {
                  "calendarKey": "phone-1:7",
                  "eventId": 42,
                  "title": "Lunch",
                  "startIso": "2027-01-02T12:30:00+07:00",
                  "endIso": "2027-01-02T13:30:00+07:00",
                  "allDay": false,
                  "people": [{"contactId": "c-1", "name": "Alex"}]
                },
                {
                  "calendarKey": "phone-1:7",
                  "eventId": 43,
                  "title": "Holiday",
                  "startIso": "2027-01-05T00:00:00+07:00",
                  "endIso": "2027-01-06T00:00:00+07:00",
                  "allDay": true
                }
              ]
            }
        """.trimIndent()
        val parsed = EverythingJson.decodeFromString<DeviceCalendarEventsResponse>(responseJson)
        val map = buildEventPeopleMap(parsed.events)

        val localMatch = DeviceCalendarEvent(
            id = 42L,
            calendarId = 7L,
            calendarName = "Life",
            color = 0xFF0000,
            title = "Lunch",
            startEpochMs = timedStartMs,
            endEpochMs = timedStartMs + 3_600_000L,
            allDay = false,
        )
        assertEquals(listOf(EventPersonDto("c-1", "Alex")), matchPeopleForEvent("phone-1", localMatch, map))
        // Different deviceId -> no match
        assertTrue(matchPeopleForEvent("phone-2", localMatch, map).isEmpty())
        // Different occurrence start time -> no match
        assertTrue(matchPeopleForEvent("phone-1", localMatch.copy(startEpochMs = timedStartMs + 60_000L), map).isEmpty())
    }

    @Test
    fun apiCallsContactsOwesEventPeopleAndRedactsErrors() {
        val api = EverythingApi()
        val config = testConfig()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"contact":{"id":"c-1","name":"Alex","balanceSatang":0}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"owe":{"id":"o-1","contactId":"c-1","kind":"they_owe","amountSatang":6000,"txId":"tx-1","occurredOn":"2027-01-02"}}"""))
        server.enqueue(MockResponse().setResponseCode(409).setBody("SECRET_BALANCE_INFO"))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        runBlocking {
            val contactRes = api.putContact(config, "c-1", PutContactRequest("Alex"))
            assertTrue(contactRes.isSuccess)
            val req1 = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("PUT", req1.method)
            assertEquals("/v1/contacts/c-1", req1.path)

            val oweRes = api.putMoneyOwe(
                config,
                "o-1",
                PutOweRequest("c-1", OweKind.THEY_OWE, 6_000L, "tx-1", "2027-01-02", space = "personal"),
            )
            assertTrue(oweRes.isSuccess)
            val req2 = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("PUT", req2.method)
            assertEquals("/v1/money/owes/o-1", req2.path)

            val deleteConflict = api.deleteContact(config, "c-1")
            assertTrue(deleteConflict.isFailure)
            val err = deleteConflict.exceptionOrNull()!! as HttpStatusException
            assertFalse(err.detail.contains("SECRET_BALANCE_INFO"))
            assertEquals("Settle this balance before removing this person.", oweErrorMessage(err, deletingContact = true))
            server.takeRequest(5, TimeUnit.SECONDS)

            assertTrue(api.deleteMoneyOwe(config, "o-1").isSuccess)
            val req4 = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("DELETE", req4.method)
            assertEquals("/v1/money/owes/o-1", req4.path)

            assertTrue(
                api.putCalendarEventPeople(
                    config,
                    PutEventPeopleRequest("phone-1:7", 42L, "2027-01-02T12:30:00+07:00", listOf("c-1")),
                ).isSuccess,
            )
            val req5 = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("PUT", req5.method)
            assertEquals("/v1/calendar/event-people", req5.path)
            assertEquals(
                """{"calendarKey":"phone-1:7","eventId":42,"startIso":"2027-01-02T12:30:00+07:00","contactIds":["c-1"]}""",
                req5.body.readUtf8(),
            )

            val notFoundRes = api.fetchDeviceCalendarEvents(config, "2026-12-26", "2027-03-03")
            assertTrue(notFoundRes.isFailure)
            assertTrue((notFoundRes.exceptionOrNull() as HttpStatusException).isNotFound)
        }
    }

    @Test
    fun splitDraftsBecomeRequestsOnlyWhenEveryRowCanBeSent() {
        val tx = MoneyMonthTxDto(
            id = "tx-1",
            occurredAt = "2027-01-02T12:00:00+07:00",
            amountSatang = -12_000L,
            name = "Sample Noodle Shop",
            treatment = "spend",
            space = "personal",
        )
        val drafts = SplitDrafts()
        drafts.entries.add(DraftSplitEntry("owe-1", ContactDto("c-1", "Alex"), "60"))

        val sent = drafts.requests(tx, "personal")
        assertEquals(listOf("owe-1"), sent?.map { it.first })
        assertEquals(6_000L, sent?.single()?.second?.amountSatang)
        assertEquals(OweKind.THEY_OWE, sent?.single()?.second?.kind)

        drafts.entries.add(DraftSplitEntry("owe-2", ContactDto("c-2", "Sam"), "61"))
        assertNull(drafts.requests(tx, "personal"))
        assertEquals("Shares exceed ฿120 remaining.", drafts.error)

        drafts.entries[1] = drafts.entries[1].copy(rawAmount = "")
        assertNull(drafts.requests(tx, "personal"))
        assertEquals("Enter an amount greater than 0.", drafts.error)
    }
}
