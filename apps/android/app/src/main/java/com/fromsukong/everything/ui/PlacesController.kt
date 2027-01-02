package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.PlacesApi
import com.fromsukong.everything.places.PlacesListResponseDto
import com.fromsukong.everything.places.PutPlaceRequest
import com.fromsukong.everything.places.placeErrorMessage
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val PLACES_CACHE_KEY = "places_latest"

data class PlaceSheetState(
    val id: String,
    val existing: PlaceDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

data class PlacesUiState(
    val supported: Boolean = true,
    val items: List<PlaceDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val sheet: PlaceSheetState? = null,
)

/** Manages saved places. Silently hides the section when an older server returns 404. */
internal class PlacesController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: PlacesApi = PlacesApi(),
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(PLACES_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<PlacesListResponseDto>(raw).places
            }.getOrNull() ?: return@launch
            uiState.update { s ->
                if (s.places.items.isEmpty()) {
                    s.copy(places = s.places.copy(items = cached))
                } else {
                    s
                }
            }
        }
    }

    fun refresh() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val seq = latestFetch.incrementAndGet()
        uiState.update { s -> s.copy(places = s.places.copy(loading = true)) }
        scope.launch {
            api.listPlaces(config)
                .onSuccess { items ->
                    if (latestFetch.get() != seq) return@onSuccess
                    cache(items)
                    uiState.update { s ->
                        s.copy(
                            places = s.places.copy(
                                supported = true,
                                items = items,
                                loading = false,
                                error = null,
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    if (latestFetch.get() != seq) return@onFailure
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { s ->
                            s.copy(
                                places = s.places.copy(
                                    supported = false,
                                    loading = false,
                                    error = null,
                                ),
                            )
                        }
                    } else {
                        uiState.update { s ->
                            s.copy(
                                places = s.places.copy(
                                    loading = false,
                                    error = placeErrorMessage(err),
                                ),
                            )
                        }
                    }
                }
        }
    }

    fun openSheet(existing: PlaceDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update { s ->
            s.copy(places = s.places.copy(sheet = PlaceSheetState(id = id, existing = existing)))
        }
    }

    fun closeSheet() {
        uiState.update { s -> s.copy(places = s.places.copy(sheet = null)) }
    }

    fun save(request: PutPlaceRequest) {
        val config = uiState.value.config
        val sheet = uiState.value.places.sheet ?: return
        if (!config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(places = s.places.copy(sheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.putPlace(config, sheet.id, request)
                .onSuccess { saved ->
                    val nextList = mergeSavedPlace(uiState.value.places.items, saved)
                    cache(nextList)
                    uiState.update { s ->
                        s.copy(
                            places = s.places.copy(
                                supported = true,
                                items = nextList,
                                sheet = null,
                                error = null,
                            ),
                            transientMessage = "Place saved",
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { s ->
                            s.copy(
                                places = s.places.copy(
                                    supported = false,
                                    sheet = null,
                                    error = null,
                                ),
                            )
                        }
                    } else {
                        val message = placeErrorMessage(err)
                        uiState.update { s ->
                            s.copy(
                                places = s.places.copy(
                                    sheet = s.places.sheet?.copy(saving = false, error = message),
                                ),
                                transientMessage = message,
                            )
                        }
                    }
                }
        }
    }

    fun delete() {
        val config = uiState.value.config
        val sheet = uiState.value.places.sheet ?: return
        if (!config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(places = s.places.copy(sheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.deletePlace(config, sheet.id)
                .onSuccess {
                    val nextList = uiState.value.places.items.filterNot { it.id == sheet.id }
                    cache(nextList)
                    uiState.update { s ->
                        s.copy(
                            places = s.places.copy(items = nextList, sheet = null, error = null),
                            transientMessage = "Place deleted",
                        )
                    }
                }
                .onFailure { err ->
                    val message = placeErrorMessage(err)
                    uiState.update { s ->
                        s.copy(
                            places = s.places.copy(
                                sheet = s.places.sheet?.copy(saving = false, error = message),
                            ),
                            transientMessage = message,
                        )
                    }
                }
        }
    }

    private fun mergeSavedPlace(items: List<PlaceDto>, saved: PlaceDto): List<PlaceDto> {
        val idx = items.indexOfFirst { it.id == saved.id }
        val updated = if (idx >= 0) {
            items.toMutableList().apply { set(idx, saved) }
        } else {
            items + saved
        }
        return updated.sortedBy { it.name.lowercase() }
    }

    private suspend fun cache(items: List<PlaceDto>) {
        dao.upsertSnapshot(
            SnapshotEntity(
                key = PLACES_CACHE_KEY,
                payloadJson = EverythingJson.encodeToString(PlacesListResponseDto(places = items)),
                fetchedAtMs = System.currentTimeMillis(),
            ),
        )
    }
}
