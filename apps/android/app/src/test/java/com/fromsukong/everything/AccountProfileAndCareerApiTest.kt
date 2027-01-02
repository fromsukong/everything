package com.fromsukong.everything

import com.fromsukong.everything.career.CareerApi
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.career.careerErrorMessage
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.profile.ProfileApi
import com.fromsukong.everything.profile.PutProfileRequest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AccountProfileAndCareerApiTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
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
    fun profilePutSavesBirthDateToProfileEndpointAndParsesPeriods() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "birthDate": "1996-05-10",
                  "periods": {
                    "age": 30,
                    "year": {"start": "2026-05-10", "end": "2027-05-09"},
                    "current": {"number": 1, "start": "2026-05-10", "end": "2026-08-09"},
                    "upcoming": []
                  }
                }
                """.trimIndent(),
            ),
        )
        val result = runBlocking {
            ProfileApi(client).putProfile(
                testConfig(),
                PutProfileRequest(birthDate = TriState.Value("1996-05-10")),
            )
        }
        assertTrue(result.isSuccess)
        val view = result.getOrThrow()
        assertEquals("1996-05-10", view.birthDate)
        assertEquals(30, view.periods?.age)
        assertEquals(1, view.periods?.current?.number)

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/profile", request.path)
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(setOf("birthDate"), body.keys)
        assertEquals("1996-05-10", body.getValue("birthDate").jsonPrimitive.content)
    }

    @Test
    fun careerPutSendsExactIntegerSatangAndNeverLeaksSensitiveDetails() {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"pay":{"id":"pay-new","effectiveDate":"2027-01-02","monthlySatang":7250050,"bonusSatang":1500000,"note":"Review"}}""",
            ),
        )
        val save = runBlocking {
            CareerApi(client).putPay(
                testConfig(),
                roleId = "role-2",
                payId = "pay-new",
                body = PutCareerPayRequest(
                    effectiveDate = "2027-01-02",
                    monthlySatang = 7_250_050L,
                    bonusSatang = 1_500_000L,
                    note = "Review",
                ),
            )
        }
        assertTrue(save.isSuccess)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/v1/career/roles/role-2/pay/pay-new", request.path)
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
        val rawBody = request.body.readUtf8()
        val body = Json.parseToJsonElement(rawBody).jsonObject
        assertEquals(7_250_050L, body.getValue("monthlySatang").jsonPrimitive.long)
        assertEquals(1_500_000L, body.getValue("bonusSatang").jsonPrimitive.long)
        assertEquals("2027-01-02", body.getValue("effectiveDate").jsonPrimitive.content)
        assertEquals("Review", body.getValue("note").jsonPrimitive.content)
        assertFalse(rawBody.contains("72500.5"))

        server.enqueue(
            MockResponse().setResponseCode(404).setBody(
                """{"error":"Example Corp Engineer private note 7250050"}""",
            ),
        )
        val failure = runBlocking {
            CareerApi(client).putRole(
                testConfig(),
                id = "role-1",
                body = PutCareerRoleRequest(
                    company = "Example Corp",
                    title = "Engineer",
                    startDate = "2024-03-01",
                    notes = "private note",
                ),
            )
        }
        val error = failure.exceptionOrNull()
        assertTrue(error != null)
        val message = careerErrorMessage(error!!)
        assertEquals("Update the server to use career.", message)
        assertFalse(message.contains("Example Corp"))
        assertFalse(message.contains("Engineer"))
        assertFalse(message.contains("7250050"))
        val roleRequest = server.takeRequest()
        assertEquals("PUT", roleRequest.method)
        assertEquals("/v1/career/roles/role-1", roleRequest.path)
    }
}
