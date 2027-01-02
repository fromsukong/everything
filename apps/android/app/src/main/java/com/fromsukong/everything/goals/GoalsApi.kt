package com.fromsukong.everything.goals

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

class GoalsApi(
    private val client: OkHttpClient = EverythingApi.defaultHttpClient(),
) {
    suspend fun fetchGoals(config: ServerConfig): Result<GoalsListResponse> =
        withContext(Dispatchers.IO) {
            runCatchingNonCancellation {
                val url = buildUrl(config.baseUrl, listOf("v1", "goals"))
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer ${config.bearerToken}")
                    .build()
                execute(request) { raw ->
                    EverythingJson.decodeFromString<GoalsListResponse>(raw)
                }
            }
        }

    suspend fun putGoal(
        config: ServerConfig,
        id: String,
        body: PutGoalRequest,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "goals", id))
            val encoded = EverythingJson.encodeToString(body)
            val request = Request.Builder()
                .url(url)
                .put(encoded.toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", "application/json")
                .build()
            execute(request) { Unit }
        }
    }

    suspend fun postGoalAction(
        config: ServerConfig,
        id: String,
        action: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "goals", id, action))
            val request = Request.Builder()
                .url(url)
                .post(ByteArray(0).toRequestBody(null))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .build()
            execute(request) { Unit }
        }
    }

    suspend fun completeGoal(config: ServerConfig, id: String): Result<Unit> =
        postGoalAction(config, id, "complete")

    suspend fun dropGoal(config: ServerConfig, id: String): Result<Unit> =
        postGoalAction(config, id, "drop")

    suspend fun reopenGoal(config: ServerConfig, id: String): Result<Unit> =
        postGoalAction(config, id, "reopen")

    suspend fun deleteGoal(
        config: ServerConfig,
        id: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "goals", id))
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
    ): HttpUrl {
        val normalized = normalizeBaseUrl(baseUrl)
        require(isAllowedServerUrl(normalized)) { SERVER_URL_POLICY_MESSAGE }
        val parsed = normalized.toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid server URL")
        val builder = parsed.newBuilder()
        pathSegments.forEach(builder::addPathSegment)
        return builder.build()
    }

    private fun <T> execute(request: Request, parser: (String) -> T): T {
        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                // Never echo goal titles or amounts in errors.
                throw HttpStatusException(response.code, "request failed")
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
