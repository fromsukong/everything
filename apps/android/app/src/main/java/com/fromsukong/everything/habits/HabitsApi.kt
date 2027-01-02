package com.fromsukong.everything.habits

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.SERVER_URL_POLICY_MESSAGE
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.data.normalizeBaseUrl
import com.fromsukong.everything.data.runCatchingNonCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class HabitsApi(
    private val client: OkHttpClient = EverythingApi.defaultHttpClient(),
) {
    suspend fun fetchHabits(
        config: ServerConfig,
        days: Int = 35,
    ): Result<HabitsListResponse> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(
                baseUrl = config.baseUrl,
                pathSegments = listOf("v1", "habits"),
                queryParams = mapOf("days" to days.coerceIn(1, 366).toString()),
            )
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Authorization", "Bearer ${config.bearerToken}")
                .build()
            execute(request) { raw ->
                EverythingJson.decodeFromString<HabitsListResponse>(raw)
            }
        }
    }

    suspend fun putHabit(
        config: ServerConfig,
        id: String,
        body: PutHabitRequest,
    ): Result<HabitProgressDto> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(
                baseUrl = config.baseUrl,
                pathSegments = listOf("v1", "habits", id),
            )
            val encoded = EverythingJson.encodeToString(body)
            val request = Request.Builder()
                .url(url)
                .put(encoded.toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", "application/json")
                .build()
            execute(request) { raw ->
                EverythingJson.decodeFromString<HabitResponse>(raw).habit
            }
        }
    }

    suspend fun deleteHabit(
        config: ServerConfig,
        id: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(
                baseUrl = config.baseUrl,
                pathSegments = listOf("v1", "habits", id),
            )
            val request = Request.Builder()
                .url(url)
                .delete()
                .header("Authorization", "Bearer ${config.bearerToken}")
                .build()
            execute(request) { Unit }
        }
    }

    private fun buildUrl(
        baseUrl: String,
        pathSegments: List<String>,
        queryParams: Map<String, String> = emptyMap(),
    ): HttpUrl {
        val normalized = normalizeBaseUrl(baseUrl)
        require(isAllowedServerUrl(normalized)) { SERVER_URL_POLICY_MESSAGE }
        val parsed = normalized.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid server URL")
        val builder = parsed.newBuilder()
        pathSegments.forEach(builder::addPathSegment)
        queryParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private fun <T> execute(request: Request, parser: (String) -> T): T {
        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                // Never echo habit names or tag IDs from server responses.
                throw HttpStatusException(response.code, "request failed")
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
