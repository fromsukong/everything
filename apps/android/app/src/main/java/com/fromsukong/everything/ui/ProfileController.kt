package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.profile.ProfileApi
import com.fromsukong.everything.profile.ProfilePhotoStore
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.profileErrorMessage
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal const val PROFILE_CACHE_KEY = "profile_latest"

/** Manages owner profile details, birth date / quarters, and app-private profile photo. */
internal class ProfileController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: ProfileApi = ProfileApi(),
    private val photoStore: ProfilePhotoStore? = null,
) {
    private val latestFetch = AtomicLong(0L)
    private val latestPhotoFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(PROFILE_CACHE_KEY)?.payloadJson
            val cached = raw?.let {
                runCatching { EverythingJson.decodeFromString<ProfileViewDto>(it) }.getOrNull()
            }
            val cachedPhoto = withContext(Dispatchers.IO) { photoStore?.loadBytes() }
            uiState.update {
                it.copy(
                    profile = it.profile ?: cached,
                    profilePhotoBytes = it.profilePhotoBytes ?: cachedPhoto,
                )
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
                            profileSupported = true,
                            profileLoading = false,
                            profileError = null,
                        )
                    }
                    syncPhotoIfNeeded(view)
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update {
                            it.copy(
                                profileSupported = false,
                                profileLoading = false,
                                profileError = null,
                            )
                        }
                    } else {
                        uiState.update {
                            it.copy(
                                profileLoading = false,
                                profileError = profileErrorMessage(err),
                            )
                        }
                    }
                }
        }
    }

    private fun syncPhotoIfNeeded(view: ProfileViewDto) {
        val store = photoStore ?: return
        val config = uiState.value.config
        if (!config.isConfigured) return
        if (!view.hasPhoto) {
            scope.launch(Dispatchers.IO) { store.clear() }
            uiState.update { it.copy(profilePhotoBytes = null) }
            return
        }
        val localUpdatedAt = store.loadUpdatedAt()
        val localBytes = uiState.value.profilePhotoBytes ?: store.loadBytes()
        if (localBytes != null && !view.photoUpdatedAt.isNullOrBlank() && localUpdatedAt == view.photoUpdatedAt) {
            if (uiState.value.profilePhotoBytes == null) {
                uiState.update { it.copy(profilePhotoBytes = localBytes) }
            }
            return
        }
        val seq = latestPhotoFetch.incrementAndGet()
        scope.launch {
            api.fetchPhoto(config)
                .onSuccess { bytes ->
                    if (latestPhotoFetch.get() != seq) return@onSuccess
                    if (bytes == null || bytes.isEmpty()) {
                        withContext(Dispatchers.IO) { store.clear() }
                        uiState.update { it.copy(profilePhotoBytes = null) }
                    } else {
                        withContext(Dispatchers.IO) { store.save(bytes, view.photoUpdatedAt) }
                        uiState.update { it.copy(profilePhotoBytes = bytes) }
                    }
                }
        }
    }

    fun openEditSheet() {
        uiState.update { it.copy(showProfileEditSheet = true, profileSheetError = null) }
    }

    fun closeEditSheet() {
        uiState.update { it.copy(showProfileEditSheet = false, profileSheetError = null) }
    }

    fun openPurposeEditSheet() {
        uiState.update { it.copy(showPurposeEditSheet = true, profileSheetError = null) }
    }

    fun closePurposeEditSheet() {
        uiState.update { it.copy(showPurposeEditSheet = false, profileSheetError = null) }
    }

    fun saveBirthDate(isoDate: String) {
        val trimmed = isoDate.trim()
        val field = if (trimmed.isEmpty()) TriState.Clear else TriState.Value(trimmed)
        saveProfile(PutProfileRequest(birthDate = field), successMessage = "Birth date saved")
    }

    fun saveProfile(
        patch: PutProfileRequest,
        successMessage: String = "Details saved",
    ) {
        if (patch.isEmpty()) {
            uiState.update {
                it.copy(
                    showProfileEditSheet = false,
                    showPurposeEditSheet = false,
                    profileSheetError = null,
                )
            }
            return
        }
        val config = uiState.value.config
        if (!config.isConfigured || uiState.value.profileSaving) return
        uiState.update { it.copy(profileSaving = true, profileError = null, profileSheetError = null) }
        scope.launch {
            api.putProfile(config, patch)
                .onSuccess { view ->
                    latestFetch.incrementAndGet()
                    cache(view)
                    uiState.update {
                        it.copy(
                            profile = view,
                            profileSupported = true,
                            profileSaving = false,
                            profileError = null,
                            showProfileEditSheet = false,
                            showPurposeEditSheet = false,
                            profileSheetError = null,
                            transientMessage = successMessage,
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update {
                            it.copy(
                                profileSupported = false,
                                profileSaving = false,
                                profileError = null,
                                showProfileEditSheet = false,
                                showPurposeEditSheet = false,
                                profileSheetError = null,
                            )
                        }
                    } else {
                        val message = profileErrorMessage(err)
                        uiState.update {
                            it.copy(
                                profileSaving = false,
                                profileError = message,
                                profileSheetError = message,
                                transientMessage = message,
                            )
                        }
                    }
                }
        }
    }

    fun uploadPhoto(processedJpeg: ByteArray) {
        val config = uiState.value.config
        if (!config.isConfigured || uiState.value.profilePhotoSaving) return
        uiState.update { it.copy(profilePhotoSaving = true, profileSheetError = null) }
        scope.launch {
            api.putPhoto(config, processedJpeg, "image/jpeg")
                .onSuccess { meta ->
                    latestPhotoFetch.incrementAndGet()
                    withContext(Dispatchers.IO) { photoStore?.save(processedJpeg, meta.updatedAt) }
                    val updated = (uiState.value.profile ?: ProfileViewDto()).copy(
                        hasPhoto = true,
                        photoUpdatedAt = meta.updatedAt,
                    )
                    cache(updated)
                    uiState.update {
                        it.copy(
                            profile = updated,
                            profilePhotoBytes = processedJpeg,
                            profilePhotoSaving = false,
                            transientMessage = "Photo updated",
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { it.copy(profilePhotoSaving = false) }
                    } else {
                        val message = "Could not upload photo."
                        uiState.update {
                            it.copy(
                                profilePhotoSaving = false,
                                profileSheetError = message,
                                transientMessage = message,
                            )
                        }
                    }
                }
        }
    }

    fun deletePhoto() {
        val config = uiState.value.config
        if (!config.isConfigured || uiState.value.profilePhotoSaving) return
        uiState.update { it.copy(profilePhotoSaving = true, profileSheetError = null) }
        scope.launch {
            api.deletePhoto(config)
                .onSuccess {
                    latestPhotoFetch.incrementAndGet()
                    withContext(Dispatchers.IO) { photoStore?.clear() }
                    val updated = uiState.value.profile?.copy(hasPhoto = false, photoUpdatedAt = null)
                    if (updated != null) cache(updated)
                    uiState.update {
                        it.copy(
                            profile = updated,
                            profilePhotoBytes = null,
                            profilePhotoSaving = false,
                            transientMessage = "Photo removed",
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        withContext(Dispatchers.IO) { photoStore?.clear() }
                        uiState.update { it.copy(profilePhotoBytes = null, profilePhotoSaving = false) }
                    } else {
                        val message = "Could not remove photo."
                        uiState.update {
                            it.copy(
                                profilePhotoSaving = false,
                                profileSheetError = message,
                                transientMessage = message,
                            )
                        }
                    }
                }
        }
    }

    fun onPhotoPickFailed(message: String = "Could not read selected photo.") {
        uiState.update { it.copy(profileSheetError = message, transientMessage = message) }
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
