package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ParaListResponse
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.periods.paraPeriodErrorMessage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

data class ParaEditSheetState(
    val item: ParaItemDto,
    val saving: Boolean = false,
    val uploadingImage: Boolean = false,
    val error: String? = null,
)

/** Manages editing PARA projects and areas (accent color, image, and project period). */
internal class ProjectsController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: EverythingApi = EverythingApi(),
) {
    private val loadedVersions = ConcurrentHashMap<String, String>()
    private val inFlightImages = ConcurrentHashMap.newKeySet<String>()

    fun refreshPara() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        scope.launch {
            api.listPara(config, limit = 200).onSuccess { res ->
                dao.upsertSnapshot(
                    SnapshotEntity(SNAPSHOT_PARA_KEY, EverythingJson.encodeToString(res), System.currentTimeMillis()),
                )
                uiState.update { it.copy(paraItems = res.items) }
                loadThumbnails(res.items)
            }
        }
    }

    fun loadThumbnails(items: List<ParaItemDto>) {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val liveIds = items.filter { it.hasImage }.map { it.id }.toSet()
        // Drop cached thumbnails for items that no longer have an image.
        val removed = loadedVersions.keys.filter { it !in liveIds }
        if (removed.isNotEmpty()) {
            removed.forEach { loadedVersions.remove(it) }
            uiState.update { s -> s.copy(paraThumbnails = s.paraThumbnails - removed.toSet()) }
        }
        items.forEach { item ->
            if (!item.hasImage) return@forEach
            val version = item.imageUpdatedAt.orEmpty()
            if (loadedVersions[item.id] == version && uiState.value.paraThumbnails.containsKey(item.id)) {
                return@forEach
            }
            if (!inFlightImages.add("${item.id}:$version")) return@forEach
            scope.launch {
                try {
                    api.getParaImage(config, item.id).onSuccess { bytes ->
                        if (bytes.isNotEmpty()) {
                            loadedVersions[item.id] = version
                            uiState.update { s ->
                                s.copy(paraThumbnails = s.paraThumbnails + (item.id to bytes))
                            }
                        }
                    }
                } finally {
                    inFlightImages.remove("${item.id}:$version")
                }
            }
        }
    }

    fun openSheet(item: ParaItemDto) {
        val isEditable = item.type.equals("project", ignoreCase = true) ||
            item.type.equals("area", ignoreCase = true)
        if (!isEditable) return
        uiState.update { it.copy(paraEditSheet = ParaEditSheetState(item = item)) }
    }

    fun closeSheet() {
        uiState.update { it.copy(paraEditSheet = null) }
    }

    fun save(
        startPatch: DatePatch,
        targetPatch: DatePatch,
        colorPatch: ColorPatch,
    ) {
        val state = uiState.value
        val sheet = state.paraEditSheet ?: return
        if (!state.config.isConfigured || sheet.saving || sheet.uploadingImage) return
        val itemId = sheet.item.id
        val isProject = sheet.item.type.equals("project", ignoreCase = true)
        uiState.update { it.copy(paraEditSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.upsertPara(
                config = state.config,
                item = sheet.item,
                startDatePatch = if (isProject) startPatch else DatePatch.Keep,
                targetDatePatch = if (isProject) targetPatch else DatePatch.Keep,
                colorPatch = colorPatch,
            ).onSuccess { saved ->
                val nextItems = uiState.value.paraItems.map { if (it.id == saved.id) saved else it }
                dao.upsertSnapshot(
                    SnapshotEntity(
                        SNAPSHOT_PARA_KEY,
                        EverythingJson.encodeToString(ParaListResponse(nextItems)),
                        System.currentTimeMillis(),
                    ),
                )
                uiState.update { s ->
                    s.copy(
                        paraItems = nextItems,
                        paraEditSheet = s.paraEditSheet?.takeIf { it.item.id != itemId },
                        transientMessage = if (isProject) "Project saved" else "Area saved",
                    )
                }
            }.onFailure { err ->
                val message = paraPeriodErrorMessage(err)
                uiState.update { s ->
                    val open = s.paraEditSheet
                    if (open?.item?.id == itemId) {
                        s.copy(paraEditSheet = open.copy(saving = false, error = message))
                    } else {
                        s.copy(transientMessage = message)
                    }
                }
            }
        }
    }

    fun uploadImage(itemId: String, jpegBytes: ByteArray) {
        val state = uiState.value
        if (!state.config.isConfigured) return
        uiState.update { s ->
            val open = s.paraEditSheet
            if (open?.item?.id == itemId) {
                s.copy(paraEditSheet = open.copy(uploadingImage = true, error = null))
            } else {
                s
            }
        }
        scope.launch {
            api.putParaImage(state.config, itemId, jpegBytes)
                .onSuccess { meta ->
                    loadedVersions[itemId] = meta.updatedAt
                    val nextItems = uiState.value.paraItems.map { item ->
                        if (item.id == itemId) {
                            item.copy(hasImage = true, imageUpdatedAt = meta.updatedAt)
                        } else {
                            item
                        }
                    }
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            SNAPSHOT_PARA_KEY,
                            EverythingJson.encodeToString(ParaListResponse(nextItems)),
                            System.currentTimeMillis(),
                        ),
                    )
                    uiState.update { s ->
                        val updatedItem = nextItems.firstOrNull { it.id == itemId }
                        val nextSheet = s.paraEditSheet?.let { open ->
                            if (open.item.id == itemId) {
                                open.copy(
                                    item = updatedItem ?: open.item.copy(hasImage = true, imageUpdatedAt = meta.updatedAt),
                                    uploadingImage = false,
                                    error = null,
                                )
                            } else {
                                open
                            }
                        }
                        s.copy(
                            paraItems = nextItems,
                            paraThumbnails = s.paraThumbnails + (itemId to jpegBytes),
                            paraEditSheet = nextSheet,
                            transientMessage = "Image updated",
                        )
                    }
                }
                .onFailure { err ->
                    val message = paraPeriodErrorMessage(err)
                    uiState.update { s ->
                        val open = s.paraEditSheet
                        if (open?.item?.id == itemId) {
                            s.copy(paraEditSheet = open.copy(uploadingImage = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun removeImage(itemId: String) {
        val state = uiState.value
        if (!state.config.isConfigured) return
        uiState.update { s ->
            val open = s.paraEditSheet
            if (open?.item?.id == itemId) {
                s.copy(paraEditSheet = open.copy(uploadingImage = true, error = null))
            } else {
                s
            }
        }
        scope.launch {
            api.deleteParaImage(state.config, itemId)
                .onSuccess {
                    loadedVersions.remove(itemId)
                    val nextItems = uiState.value.paraItems.map { item ->
                        if (item.id == itemId) {
                            item.copy(hasImage = false, imageUpdatedAt = null)
                        } else {
                            item
                        }
                    }
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            SNAPSHOT_PARA_KEY,
                            EverythingJson.encodeToString(ParaListResponse(nextItems)),
                            System.currentTimeMillis(),
                        ),
                    )
                    uiState.update { s ->
                        val updatedItem = nextItems.firstOrNull { it.id == itemId }
                        val nextSheet = s.paraEditSheet?.let { open ->
                            if (open.item.id == itemId) {
                                open.copy(
                                    item = updatedItem ?: open.item.copy(hasImage = false, imageUpdatedAt = null),
                                    uploadingImage = false,
                                    error = null,
                                )
                            } else {
                                open
                            }
                        }
                        s.copy(
                            paraItems = nextItems,
                            paraThumbnails = s.paraThumbnails - itemId,
                            paraEditSheet = nextSheet,
                            transientMessage = "Image removed",
                        )
                    }
                }
                .onFailure { err ->
                    val message = paraPeriodErrorMessage(err)
                    uiState.update { s ->
                        val open = s.paraEditSheet
                        if (open?.item?.id == itemId) {
                            s.copy(paraEditSheet = open.copy(uploadingImage = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun reportImageError(itemId: String, message: String) {
        uiState.update { s ->
            val open = s.paraEditSheet
            if (open?.item?.id == itemId) {
                s.copy(paraEditSheet = open.copy(uploadingImage = false, error = message))
            } else {
                s.copy(transientMessage = message)
            }
        }
    }
}
