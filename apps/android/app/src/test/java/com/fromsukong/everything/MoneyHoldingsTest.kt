package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.HoldingInput
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.buildHoldingRequest
import com.fromsukong.everything.money.defaultHoldingAsOf
import com.fromsukong.everything.money.formatHoldingDate
import com.fromsukong.everything.money.formatQuantity
import com.fromsukong.everything.money.normalizeQuantityInput
import com.fromsukong.everything.money.oldestPriceLabel
import com.fromsukong.everything.ui.HoldingsController
import com.fromsukong.everything.ui.MainUiState
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MoneyHoldingsTest {
    private val today = LocalDate.parse("2027-01-02")
    private lateinit var db: EverythingDatabase
    private lateinit var server: MockWebServer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        db.close()
    }

    private fun state(): MutableStateFlow<MainUiState> {
        val url = server.url("/").toString().trimEnd('/')
        return MutableStateFlow(MainUiState(config = ServerConfig(url, "test-token-value", "device-1")))
    }

    private fun controller(state: MutableStateFlow<MainUiState>) =
        HoldingsController(state, scope, EverythingApi(), db.outboxDao())

    private suspend fun MutableStateFlow<MainUiState>.await(predicate: (MainUiState) -> Boolean) =
        withTimeout(5_000) { first(predicate) }

    private fun next(): RecordedRequest =
        requireNotNull(server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS))

    private val listBody = """
        {"holdings":[
          {"id":"h-1","asset":"BTC","quantity":"0.5","place":"Sample wallet","asOf":"2027-01-02",
           "valueSatang":100000000,"priceAsOf":"2027-01-02T03:00:00Z"},
          {"id":"h-2","asset":"XYZ","quantity":"7","place":"Sample drawer","asOf":"2026-12-01",
           "valueSatang":null,"priceAsOf":null}
        ],"totalSatang":100000000,"unpriced":1}
    """.trimIndent()

    @Test
    fun readsQuantitiesWithoutGuessing() {
        assertEquals("1500.5", normalizeQuantityInput(" 1,500.50 "))
        assertEquals("0.5", normalizeQuantityInput(".5"))
        assertEquals("0", normalizeQuantityInput("000"))
        assertEquals("0.00000001", normalizeQuantityInput("0.00000001"))
        // A decimal comma must not turn into a number ten times larger.
        for (bad in listOf("", ".", "0,5", "0,500", "1,5", "1.000000001", "-1", "1e3", "abc", "1234567890123456789")) {
            assertNull(bad, normalizeQuantityInput(bad))
        }
        assertEquals("1,234,567.00000001", formatQuantity("1234567.00000001"))
        assertEquals("0.5", formatQuantity("0.5"))
    }

    @Test
    fun buildsRequestsAndKeepsTheDateOfAnUntouchedBalance() {
        val existing = MoneyHoldingDto("h-1", "THB", "100", "Sample bank", "2026-12-01")
        assertEquals("2026-12-01", defaultHoldingAsOf(existing, "100.00", today))
        assertEquals("2027-01-02", defaultHoldingAsOf(existing, "101", today))
        assertEquals("2027-01-02", defaultHoldingAsOf(null, "", today))

        val request = buildHoldingRequest(HoldingInput(" btc ", " Sample wallet ", "0.50", "2027-01-02")).getOrThrow()
        assertEquals(listOf("BTC", "Sample wallet", "0.5", "2027-01-02"), listOf(request.asset, request.place, request.quantity, request.asOf))
        for (bad in listOf(
            HoldingInput("", "x", "1", "2027-01-02"),
            HoldingInput("B T", "x", "1", "2027-01-02"),
            HoldingInput("THB", "  ", "1", "2027-01-02"),
            HoldingInput("THB", "x", "1,5", "2027-01-02"),
            HoldingInput("THB", "x", "1", "2027-02-30"),
        )) {
            assertTrue(buildHoldingRequest(bad).isFailure)
        }
    }

    @Test
    fun labelsDatesAndTheOldestPrice() {
        assertEquals("1 Jan", formatHoldingDate("2027-01-01", today))
        assertEquals("1 Dec 2026", formatHoldingDate("2026-12-01", today))
        val priced = listOf("2027-01-02T03:00:00Z", "2027-01-01T03:00:00Z", null).map {
            MoneyHoldingDto("h", "BTC", "1", "x", "2027-01-02", 1, it)
        }
        // Bangkok time, and the older of the two.
        assertEquals("1 Jan 10:00", oldestPriceLabel(priced))
        assertNull(oldestPriceLabel(emptyList()))
    }

    @Test
    fun cachesTheLastListForOfflineViewing() = runBlocking {
        server.enqueue(MockResponse().setBody(listBody))
        val online = state()
        controller(online).refresh()
        val loaded = online.await { it.moneyHoldings != null }.moneyHoldings
        assertNotNull(loaded)
        assertEquals("/v1/money/holdings", next().path)
        assertEquals(1, loaded?.unpriced)
        assertNull(loaded?.holdings?.last()?.valueSatang)

        server.enqueue(MockResponse().setResponseCode(500))
        val later = state()
        val controller = controller(later)
        controller.loadCached()
        later.await { it.moneyHoldings != null }
        controller.refresh()
        val failed = later.await { it.moneyHoldingsError != null }
        assertEquals(loaded, failed.moneyHoldings)
    }

    @Test
    fun aFailedSaveKeepsTheSheetAndRetriesWithTheSameId() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("SECRET_BODY"))
        server.enqueue(MockResponse().setBody("""{"holding":{}}"""))
        server.enqueue(MockResponse().setBody(listBody))
        val state = state()
        val controller = controller(state)
        val input = HoldingInput("thb", "Sample bank", "1,500.50", "2027-01-02")

        controller.open(null)
        controller.save(input)
        val failed = state.await { it.holdingSheet?.error != null }
        assertEquals(false, failed.holdingSheet?.saving)
        assertTrue(failed.holdingSheet?.error.orEmpty().contains("Server had a problem"))
        val first = next()

        controller.save(input)
        state.await { it.holdingSheet == null }
        val second = next()
        assertEquals("PUT", second.method)
        assertEquals(first.path, second.path)
        assertTrue(second.path.orEmpty().startsWith("/v1/money/holdings/"))
        assertEquals(
            """{"asset":"THB","quantity":"1500.5","place":"Sample bank","asOf":"2027-01-02"}""",
            second.body.readUtf8(),
        )
        assertEquals("Holding saved", state.value.transientMessage)
    }

    @Test
    fun removesThroughTheServerAndReloads() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"id":"h-1"}"""))
        server.enqueue(MockResponse().setBody("""{"holdings":[],"totalSatang":0,"unpriced":0}"""))
        val state = state()
        val controller = controller(state)
        controller.open(MoneyHoldingDto("h-1", "THB", "1", "Sample bank", "2027-01-02"))
        controller.remove()
        state.await { it.holdingSheet == null && it.moneyHoldings != null }
        val request = next()
        assertEquals("POST", request.method)
        assertEquals("/v1/money/holdings/h-1/remove", request.path)
        assertTrue(state.value.moneyHoldings?.holdings.orEmpty().isEmpty())
    }
}
