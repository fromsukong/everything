package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.routines.PutRoutineRequest
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.routines.RoutinesApi
import com.fromsukong.everything.routines.RoutinesListResponseDto
import com.fromsukong.everything.routines.routineErrorMessage
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val ROUTINES_CACHE_KEY = "routines_latest"

data class RoutineSheetState(
    val id: String,
    val existing: RoutineDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

data class RoutinesUiState(
    val supported: Boolean = true,
    val items: List<RoutineDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val sheet: RoutineSheetState? = null,
)

/** Manages weekly routine bands. Silently hides the feature when an older server returns 404. */
internal class RoutinesController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: RoutinesApi = RoutinesApi(),
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(ROUTINES_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<RoutinesListResponseDto>(raw).routines
            }.getOrNull() ?: return@launch
            uiState.update { s ->
                if (s.routines.items.isEmpty()) {
                    s.copy(routines = s.routines.copy(items = cached))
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
        uiState.update { s -> s.copy(routines = s.routines.copy(loading = true)) }
        scope.launch {
            api.listRoutines(config)
                .onSuccess { items ->
                    if (latestFetch.get() != seq) return@onSuccess
                    val sorted = sortRoutines(items)
                    cache(sorted)
                    uiState.update { s ->
                        s.copy(
                            routines = s.routines.copy(
                                supported = true,
                                items = sorted,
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
                                routines = s.routines.copy(
                                    supported = false,
                                    loading = false,
                                    error = null,
                                    sheet = null,
                                ),
                            )
                        }
                    } else {
                        uiState.update { s ->
                            s.copy(
                                routines = s.routines.copy(
                                    loading = false,
                                    error = routineErrorMessage(err),
                                ),
                            )
                        }
                    }
                }
        }
    }

    fun openSheet(existing: RoutineDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update { s ->
            s.copy(routines = s.routines.copy(sheet = RoutineSheetState(id = id, existing = existing)))
        }
    }

    fun closeSheet() {
        uiState.update { s -> s.copy(routines = s.routines.copy(sheet = null)) }
    }

    fun save(request: PutRoutineRequest) {
        val config = uiState.value.config
        val sheet = uiState.value.routines.sheet ?: return
        if (!config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(routines = s.routines.copy(sheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.putRoutine(config, sheet.id, request)
                .onSuccess { saved ->
                    val nextList = mergeSavedRoutine(uiState.value.routines.items, saved)
                    cache(nextList)
                    uiState.update { s ->
                        s.copy(
                            routines = s.routines.copy(
                                supported = true,
                                items = nextList,
                                sheet = null,
                                error = null,
                            ),
                            transientMessage = "Routine saved",
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { s ->
                            s.copy(
                                routines = s.routines.copy(
                                    supported = false,
                                    sheet = null,
                                    error = null,
                                ),
                            )
                        }
                    } else {
                        val message = routineErrorMessage(err)
                        uiState.update { s ->
                            s.copy(
                                routines = s.routines.copy(
                                    sheet = s.routines.sheet?.copy(saving = false, error = message),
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
        val sheet = uiState.value.routines.sheet ?: return
        if (!config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(routines = s.routines.copy(sheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.deleteRoutine(config, sheet.id)
                .onSuccess {
                    val nextList = uiState.value.routines.items.filterNot { it.id == sheet.id }
                    cache(nextList)
                    uiState.update { s ->
                        s.copy(
                            routines = s.routines.copy(items = nextList, sheet = null, error = null),
                            transientMessage = "Routine deleted",
                        )
                    }
                }
                .onFailure { err ->
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { s ->
                            s.copy(
                                routines = s.routines.copy(
                                    supported = false,
                                    sheet = null,
                                    error = null,
                                ),
                            )
                        }
                    } else {
                        val message = routineErrorMessage(err)
                        uiState.update { s ->
                            s.copy(
                                routines = s.routines.copy(
                                    sheet = s.routines.sheet?.copy(saving = false, error = message),
                                ),
                                transientMessage = message,
                            )
                        }
                    }
                }
        }
    }

    private fun mergeSavedRoutine(items: List<RoutineDto>, saved: RoutineDto): List<RoutineDto> {
        val idx = items.indexOfFirst { it.id == saved.id }
        val updated = if (idx >= 0) {
            items.toMutableList().apply { set(idx, saved) }
        } else {
            items + saved
        }
        return sortRoutines(updated)
    }

    private fun sortRoutines(items: List<RoutineDto>): List<RoutineDto> =
        items.sortedWith(compareBy<RoutineDto> { it.startTime }.thenBy { it.id })

    private suspend fun cache(items: List<RoutineDto>) {
        dao.upsertSnapshot(
            SnapshotEntity(
                key = ROUTINES_CACHE_KEY,
                payloadJson = EverythingJson.encodeToString(RoutinesListResponseDto(routines = items)),
                fetchedAtMs = System.currentTimeMillis(),
            ),
        )
    }
}
