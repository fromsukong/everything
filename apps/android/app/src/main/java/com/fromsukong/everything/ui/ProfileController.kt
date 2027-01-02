package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.profile.ProfileApi
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.profileErrorMessage
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val PROFILE_CACHE_KEY = "profile_latest"

/** Manages owner profile (birth date & computed life periods / quarters). */
internal class ProfileController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: ProfileApi = ProfileApi(),
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(PROFILE_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<ProfileViewDto>(raw)
            }.getOrNull() ?: return@launch
            uiState.update {
                if (it.profile == null) it.copy(profile = cached) else it
            }
        }
    }

    fun refresh() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val fetch = latestFetch.incrementAndGet()
        uiState.update { it.copy(profileLoading = true) }
        scope.launch {
            api.fetchProfile(config)
                .onSuccess { view ->
                    if (latestFetch.get() != fetch) return@onSuccess
                    cache(view)
                    uiState.update {
                        it.copy(
                            profile = view,
                            profileLoading = false,
                            profileError = null,
                        )
                    }
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    uiState.update {
                        it.copy(
                            profileLoading = false,
                            profileError = profileErrorMessage(err),
                        )
                    }
                }
        }
    }

    fun saveBirthDate(isoDate: String) {
        val config = uiState.value.config
        if (!config.isConfigured || uiState.value.profileSaving) return
        uiState.update { it.copy(profileSaving = true, profileError = null) }
        scope.launch {
            api.putProfile(config, isoDate.trim())
                .onSuccess { view ->
                    latestFetch.incrementAndGet()
                    cache(view)
                    uiState.update {
                        it.copy(
                            profile = view,
                            profileSaving = false,
                            profileError = null,
                            transientMessage = "Birth date saved",
                        )
                    }
                }
                .onFailure { err ->
                    val message = profileErrorMessage(err)
                    uiState.update {
                        it.copy(
                            profileSaving = false,
                            profileError = message,
                            transientMessage = message,
                        )
                    }
                }
        }
    }

    private suspend fun cache(view: ProfileViewDto) {
        dao.upsertSnapshot(
            SnapshotEntity(
                key = PROFILE_CACHE_KEY,
                payloadJson = EverythingJson.encodeToString(view),
                fetchedAtMs = System.currentTimeMillis(),
            ),
        )
    }
}
