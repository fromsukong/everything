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
        patch: PutProfileRequest,
    ): Result<ProfileViewDto> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            val url = buildUrl(config.baseUrl, listOf("v1", "profile"))
            val encoded = patch.toJsonObject().toString()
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

    /** Returns raw photo bytes on 200, or `null` when the server returns 404 (no photo or older server). */
    suspend fun fetchPhoto(config: ServerConfig): Result<ByteArray?> =
        withContext(Dispatchers.IO) {
            runCatchingNonCancellation {
                val url = buildUrl(config.baseUrl, listOf("v1", "profile", "photo"))
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer ${config.bearerToken}")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code == 404) return@use null
                    if (!response.isSuccessful) {
                        throw HttpStatusException(response.code, "request failed")
                    }
                    response.body?.bytes()
                }
            }
        }

    suspend fun putPhoto(
        config: ServerConfig,
        bytes: ByteArray,
        mimeType: String = "image/jpeg",
    ): Result<ProfilePhotoMetaDto> = withContext(Dispatchers.IO) {
        runCatchingNonCancellation {
            require(bytes.isNotEmpty() && bytes.size <= PROFILE_PHOTO_MAX_BYTES) {
                "Photo must be between 1 byte and 1 MiB"
            }
            val url = buildUrl(config.baseUrl, listOf("v1", "profile", "photo"))
            val request = Request.Builder()
                .url(url)
                .put(bytes.toRequestBody(mimeType.toMediaType()))
                .header("Authorization", "Bearer ${config.bearerToken}")
                .header("Content-Type", mimeType)
                .build()
            execute(request) { raw ->
                EverythingJson.decodeFromString<ProfilePhotoResponseDto>(raw).photo
            }
        }
    }

    suspend fun deletePhoto(config: ServerConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatchingNonCancellation {
                val url = buildUrl(config.baseUrl, listOf("v1", "profile", "photo"))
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
                // Never echo profile details or photo data in errors.
                throw HttpStatusException(response.code, "request failed")
            }
            return parser(rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
