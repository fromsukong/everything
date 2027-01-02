package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.ui.CareerController
import com.fromsukong.everything.ui.MainUiState
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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
class CareerControllerTest {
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

    private fun configuredState(): MutableStateFlow<MainUiState> {
        val url = server.url("/").toString().trimEnd('/')
        return MutableStateFlow(MainUiState(config = ServerConfig(url, "test-token-value", "device-1")))
    }

    private fun controller(state: MutableStateFlow<MainUiState>) =
        CareerController(state, scope, db.outboxDao())

    private suspend fun MutableStateFlow<MainUiState>.await(predicate: (MainUiState) -> Boolean) =
        withTimeout(5_000) { first(predicate) }

    private fun next(): RecordedRequest =
        requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))

    private fun careerBody(totalMonths: Long): String =
        """{"roles":[],"summary":{"currentMonthlySatang":null,"firstMonthlySatang":null,"changePercent":null,"totalMonths":$totalMonths}}"""

    private fun roleBody(request: PutCareerRoleRequest, id: String): String =
        """{"role":{"id":"$id","company":"Paperkite Co","title":"Product Engineer","startDate":"${request.startDate}","endDate":null,"notes":null,"months":0,"pay":[]}}"""

    @Test
    fun addRoleWithSalaryRetriesRoleAndPayWithTheSameIdsAndSaysWhenPayFailed() = runBlocking {
        val request = PutCareerRoleRequest(
            company = "Paperkite Co",
            title = "Product Engineer",
            startDate = "2027-02-08",
        )
        // 1. Role fails first; 2. role saves; 3. salary fails; 4. refresh; 5. retry salary; 6. refresh.
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(201).setBody(roleBody(request, "role-id")))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody(careerBody(0)))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setBody(careerBody(42)))

        val state = configuredState()
        val controller = controller(state)
        controller.openRoleSheet(null)
        val opened = state.value.careerRoleSheet
        assertNotNull(opened)
        val roleId = opened?.id
        val payId = opened?.payId
        assertTrue(!roleId.isNullOrBlank())
        assertTrue(!payId.isNullOrBlank())

        controller.saveRole(request, 5_500_000L)
        val failedRole = state.await { it.careerRoleSheet?.saving == false && it.careerRoleSheet?.error != null }
        assertEquals("Server had a problem. Try again.", failedRole.careerRoleSheet?.error)

        val firstRole = next()
        assertEquals("PUT", firstRole.method)
        assertEquals("/v1/career/roles/$roleId", firstRole.path)
        val firstRoleBody = Json.parseToJsonElement(firstRole.body.readUtf8()).jsonObject
        assertEquals("Paperkite Co", firstRoleBody.getValue("company").jsonPrimitive.content)
        assertEquals("Product Engineer", firstRoleBody.getValue("title").jsonPrimitive.content)
        assertEquals("2027-02-08", firstRoleBody.getValue("startDate").jsonPrimitive.content)

        // Retry the role: it saves, then the salary fails and the sheet says so.
        controller.saveRole(request, 5_500_000L)
        val failedPay = state.await {
            it.careerRoleSheet?.saving == false &&
                it.careerRoleSheet?.pendingPay != null &&
                it.careerRoleSheet?.error?.contains("Role saved") == true
        }
        assertEquals(
            "Role saved, but the salary could not be saved. Retry salary.",
            failedPay.careerRoleSheet?.error,
        )

        val secondRole = next()
        assertEquals("PUT", secondRole.method)
        assertEquals("/v1/career/roles/$roleId", secondRole.path)
        assertEquals(
            firstRoleBody.toString(),
            Json.parseToJsonElement(secondRole.body.readUtf8()).jsonObject.toString(),
        )

        val firstPay = next()
        assertEquals("PUT", firstPay.method)
        assertEquals("/v1/career/roles/$roleId/pay/$payId", firstPay.path)
        val firstPayBody = Json.parseToJsonElement(firstPay.body.readUtf8()).jsonObject
        assertEquals("2027-02-08", firstPayBody.getValue("effectiveDate").jsonPrimitive.content)
        assertEquals(5_500_000L, firstPayBody.getValue("monthlySatang").jsonPrimitive.long)

        val refreshAfterFailure = next()
        assertEquals("GET", refreshAfterFailure.method)
        assertEquals("/v1/career", refreshAfterFailure.path)
        state.await { it.career?.summary?.totalMonths == 0L }

        // Retrying the pay sends only the pay call, with the same role and pay ids.
        controller.retryRolePay()
        val closed = state.await {
            it.careerRoleSheet == null && it.career?.summary?.totalMonths == 42L
        }
        assertEquals("Role saved", closed.transientMessage)

        val retryPay = next()
        assertEquals("PUT", retryPay.method)
        assertEquals(firstPay.path, retryPay.path)
        val retryPayBody = Json.parseToJsonElement(retryPay.body.readUtf8()).jsonObject
        assertEquals(firstPayBody.toString(), retryPayBody.toString())

        val finalRefresh = next()
        assertEquals("GET", finalRefresh.method)
        assertEquals("/v1/career", finalRefresh.path)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun addRoleWithoutSalarySkipsThePayRequest() = runBlocking {
        val request = PutCareerRoleRequest(
            company = "Paperkite Co",
            title = "Product Engineer",
            startDate = "2027-02-08",
        )
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setBody(careerBody(3)))
        val state = configuredState()
        val controller = controller(state)
        controller.openRoleSheet(null)
        val roleId = state.value.careerRoleSheet?.id

        controller.saveRole(request, null)
        state.await { it.careerRoleSheet == null && it.career?.summary?.totalMonths == 3L }
        val put = next()
        assertEquals("PUT", put.method)
        assertEquals("/v1/career/roles/$roleId", put.path)
        val refresh = next()
        assertEquals("GET", refresh.method)
        assertEquals("/v1/career", refresh.path)
        assertNull(server.takeRequest(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun openingPaySheetCarriesRoleDatesAndWhetherPayExists() {
        val url = server.url("/").toString().trimEnd('/')
        val state = MutableStateFlow(
            MainUiState(
                config = ServerConfig(url, "test-token-value", "device-1"),
                career = CareerViewDto(
                    roles = listOf(
                        CareerRoleDto(
                            id = "role-empty",
                            company = "Paperkite Co",
                            title = "Product Engineer",
                            startDate = "2027-02-08",
                            endDate = "2027-12-08",
                        ),
                        CareerRoleDto(
                            id = "role-paid",
                            company = "Cedar Works",
                            title = "Analyst",
                            startDate = "2024-03-01",
                            endDate = "2026-12-31",
                            pay = listOf(
                                CareerPayDto(id = "p1", effectiveDate = "2024-03-01", monthlySatang = 4_200_000L),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val controller = controller(state)
        controller.openPaySheet("role-empty", null)
        val empty = state.value.careerPaySheet
        assertEquals("2027-02-08", empty?.roleStartDate)
        assertEquals("2027-12-08", empty?.roleEndDate)
        assertEquals(false, empty?.roleHasPay)

        controller.openPaySheet("role-paid", null)
        val paid = state.value.careerPaySheet
        assertEquals("2024-03-01", paid?.roleStartDate)
        assertEquals("2026-12-31", paid?.roleEndDate)
        assertEquals(true, paid?.roleHasPay)
        controller.closePaySheet()
        assertNull(state.value.careerPaySheet)
    }
}
