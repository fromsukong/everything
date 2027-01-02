package com.fromsukong.everything.ui

import com.fromsukong.everything.career.CareerApi
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.career.careerErrorMessage
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val CAREER_CACHE_KEY = "career_latest"

data class CareerRoleSheetState(
    val id: String,
    val existing: CareerRoleDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    override fun toString(): String =
        "CareerRoleSheetState(id=$id, isNew=${existing == null}, saving=$saving, hasError=${error != null})"
}

data class CareerPaySheetState(
    val roleId: String,
    val id: String,
    val existing: CareerPayDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    override fun toString(): String =
        "CareerPaySheetState(roleId=$roleId, id=$id, isNew=${existing == null}, saving=$saving, hasError=${error != null})"
}

/**
 * Manages Career roles and pay history CRUD. Pay visibility (revealed/hidden) is never stored
 * here or persisted anywhere; it stays strictly transient inside the screen composable.
 */
internal class CareerController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: CareerApi = CareerApi(),
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(CAREER_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<CareerViewDto>(raw)
            }.getOrNull() ?: return@launch
            uiState.update {
                if (it.career == null) it.copy(career = cached) else it
            }
        }
    }

    fun refresh() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val fetch = latestFetch.incrementAndGet()
        uiState.update { it.copy(careerLoading = true) }
        scope.launch {
            api.fetchCareer(config)
                .onSuccess { view ->
                    if (latestFetch.get() != fetch) return@onSuccess
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            key = CAREER_CACHE_KEY,
                            payloadJson = EverythingJson.encodeToString(view),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    uiState.update { s ->
                        val updatedRoleSheet = s.careerRoleSheet?.let { open ->
                            val fresh = view.roles.firstOrNull { it.id == open.id }
                            if (fresh != null) open.copy(existing = fresh) else open
                        }
                        s.copy(
                            career = view,
                            careerLoading = false,
                            careerError = null,
                            careerRoleSheet = updatedRoleSheet,
                        )
                    }
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    uiState.update {
                        it.copy(
                            careerLoading = false,
                            careerError = careerErrorMessage(err),
                        )
                    }
                }
        }
    }

    fun openRoleSheet(existing: CareerRoleDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update {
            it.copy(
                careerRoleSheet = CareerRoleSheetState(id = id, existing = existing),
                careerPaySheet = null,
            )
        }
    }

    fun closeRoleSheet() {
        uiState.update { it.copy(careerRoleSheet = null, careerPaySheet = null) }
    }

    fun saveRole(request: PutCareerRoleRequest) {
        val state = uiState.value
        val sheet = state.careerRoleSheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(careerRoleSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.putRole(state.config, sheet.id, request)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            careerRoleSheet = s.careerRoleSheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Role saved",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = careerErrorMessage(err)
                    uiState.update { s ->
                        val open = s.careerRoleSheet
                        if (open?.id == sheet.id) {
                            s.copy(careerRoleSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun deleteRole() {
        val state = uiState.value
        val sheet = state.careerRoleSheet ?: return
        if (sheet.existing == null || !state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(careerRoleSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.deleteRole(state.config, sheet.id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            careerRoleSheet = s.careerRoleSheet?.takeIf { it.id != sheet.id },
                            careerPaySheet = s.careerPaySheet?.takeIf { it.roleId != sheet.id },
                            transientMessage = "Role removed",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = careerErrorMessage(err)
                    uiState.update { s ->
                        val open = s.careerRoleSheet
                        if (open?.id == sheet.id) {
                            s.copy(careerRoleSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun openPaySheet(roleId: String, existing: CareerPayDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update {
            it.copy(careerPaySheet = CareerPaySheetState(roleId = roleId, id = id, existing = existing))
        }
    }

    fun closePaySheet() {
        uiState.update { it.copy(careerPaySheet = null) }
    }

    fun savePay(request: PutCareerPayRequest) {
        val state = uiState.value
        val sheet = state.careerPaySheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(careerPaySheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.putPay(state.config, sheet.roleId, sheet.id, request)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            careerPaySheet = s.careerPaySheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Pay saved",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = careerErrorMessage(err)
                    uiState.update { s ->
                        val open = s.careerPaySheet
                        if (open?.id == sheet.id) {
                            s.copy(careerPaySheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun deletePay() {
        val state = uiState.value
        val sheet = state.careerPaySheet ?: return
        if (sheet.existing == null || !state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(careerPaySheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.deletePay(state.config, sheet.roleId, sheet.id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            careerPaySheet = s.careerPaySheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Pay removed",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = careerErrorMessage(err)
                    uiState.update { s ->
                        val open = s.careerPaySheet
                        if (open?.id == sheet.id) {
                            s.copy(careerPaySheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }
}
