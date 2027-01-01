package com.fromsukong.everything.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class HttpStatusException(
    val code: Int,
    val detail: String,
) : IOException("HTTP $code: $detail") {
    val isConflict: Boolean get() = code == 409
    val isRetryable: Boolean get() = code == 401 || code == 403 || code == 408 || code == 429 || code >= 500
}

class EverythingApi(
    private val client: OkHttpClient = defaultHttpClient(),
) {
    suspend fun checkHealth(baseUrl: String): Result<HealthResponse> =
        executeGet(
            baseUrl = baseUrl,
            pathSegments = listOf("health"),
            bearerToken = null,
        ) { body ->
            EverythingJson.decodeFromString<HealthResponse>(body)
        }

    suspend fun fetchToday(config: ServerConfig): Result<TodayResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "today"),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<TodayResponse>(body)
        }

    suspend fun listTasks(config: ServerConfig, limit: Int = 20): Result<TasksListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("limit" to limit.coerceIn(1, 200).toString()),
        ) { body ->
            EverythingJson.decodeFromString<TasksListResponse>(body)
        }

    suspend fun listPara(config: ServerConfig, limit: Int = 200): Result<ParaListResponse> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "para"),
            bearerToken = config.bearerToken,
            queryParams = mapOf("limit" to limit.coerceIn(1, 250).toString()),
        ) { body ->
            EverythingJson.decodeFromString<ParaListResponse>(body)
        }

    suspend fun fetchHealthSummary(config: ServerConfig): Result<HealthSummaryDto> =
        executeGet(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "summary"),
            bearerToken = config.bearerToken,
        ) { body ->
            EverythingJson.decodeFromString<HealthSummaryDto>(body)
        }

    suspend fun createTask(
        config: ServerConfig,
        payload: CreateTaskRequest,
        idempotencyKey: String? = null,
    ): Result<CreateTaskResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { body ->
            EverythingJson.decodeFromString<CreateTaskResponse>(body)
        }

    suspend fun completeTask(
        config: ServerConfig,
        taskId: String,
        expectedRev: Long,
        idempotencyKey: String? = null,
    ): Result<CompleteTaskResponse> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "tasks", taskId, "complete"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(CompleteTaskRequest(expectedRev = expectedRev)),
            idempotencyKey = idempotencyKey,
        ) { body ->
            EverythingJson.decodeFromString<CompleteTaskResponse>(body)
        }

    suspend fun postSleep(
        config: ServerConfig,
        payload: SleepLogRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "sleep"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { Unit }

    suspend fun postWeight(
        config: ServerConfig,
        payload: WeightLogRequest,
        idempotencyKey: String? = null,
    ): Result<Unit> =
        executePost(
            baseUrl = config.baseUrl,
            pathSegments = listOf("v1", "health", "weight"),
            bearerToken = config.bearerToken,
            jsonBody = EverythingJson.encodeToString(payload),
            idempotencyKey = idempotencyKey,
        ) { Unit }

    private suspend fun <T> executeGet(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String?,
        queryParams: Map<String, String> = emptyMap(),
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildUrl(baseUrl, pathSegments, queryParams)
            val requestBuilder = Request.Builder()
                .url(url)
                .get()
            if (!bearerToken.isNullOrBlank()) {
                requestBuilder.header("Authorization", "Bearer $bearerToken")
            }
            executeRequest(requestBuilder.build(), parser)
        }
    }

    private suspend fun <T> executePost(
        baseUrl: String,
        pathSegments: List<String>,
        bearerToken: String,
        jsonBody: String,
        idempotencyKey: String?,
        parser: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildUrl(baseUrl, pathSegments, emptyMap())
            val requestBuilder = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer $bearerToken")
                .header("Content-Type", "application/json")
            if (!idempotencyKey.isNullOrBlank()) {
                requestBuilder.header("Idempotency-Key", idempotencyKey)
            }
            executeRequest(requestBuilder.build(), parser)
        }
    }

    private fun buildUrl(
        baseUrl: String,
        pathSegments: List<String>,
        queryParams: Map<String, String>,
    ): okhttp3.HttpUrl {
        val normalized = normalizeBaseUrl(baseUrl)
        require(isAllowedServerUrl(normalized)) {
            "Server URL must use https:// (or http:// only for localhost / Tailscale 100.64.0.0/10)"
        }
        val parsed = normalized.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid server URL")
        val builder = parsed.newBuilder()
        pathSegments.forEach { segment -> builder.addPathSegment(segment) }
        queryParams.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun <T> executeRequest(request: Request, parser: (String) -> T): T {
        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val summary = rawBody.trim().take(200).ifEmpty { response.message }
                throw HttpStatusException(response.code, summary)
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val TIMEOUT_SECONDS = 10L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
