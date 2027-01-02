package com.fromsukong.everything.profile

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

class ProfileApi(
    private val client: OkHttpClient = EverythingApi.defaultHttpClient(),
) {
    suspend fun fetchProfile(config: ServerConfig): Result<ProfileViewDto> =
        withContext(Dispatchers.IO) {
            runCatchingNonCancellation {
                val url = buildUrl(config.baseUrl, listOf("v1", "profile"))
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer ${config.bearerToken}")
                    .build()
                execute(request) { raw ->
                    EverythingJson.decodeFromString<ProfileViewDto>(raw)
                }
            }
        }

    suspend fun putProfile(
        config: ServerConfig,
        birthDate: String?,
    ): Result<ProfileViewDto> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "profile"))
            val encoded = EverythingJson.encodeToString(PutProfileRequest(birthDate = birthDate))
            val request = Request.Builder()
                .url(url)
                .put(encoded.toRequestBody(JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", "application/json")
                .build()
            execute(request) { raw ->
                EverythingJson.decodeFromString<ProfileViewDto>(raw)
            }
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
                // Never echo birthDate or profile details in errors.
                throw HttpStatusException(response.code, "request failed")
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
