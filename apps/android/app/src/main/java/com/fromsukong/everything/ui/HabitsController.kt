package com.fromsukong.everything.ui

import android.content.Context
import android.nfc.Tag
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.habits.HABITS_CACHE_KEY
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.habits.HabitsApi
import com.fromsukong.everything.habits.HabitsListResponse
import com.fromsukong.everything.habits.NfcLinkResult
import com.fromsukong.everything.habits.NfcLinkStatus
import com.fromsukong.everything.habits.NfcTapRecorder
import com.fromsukong.everything.habits.PutHabitRequest
import com.fromsukong.everything.habits.habitsErrorMessage
import com.fromsukong.everything.habits.matchHabitForTag
import com.fromsukong.everything.habits.readTagIdForFallback
import com.fromsukong.everything.habits.withAddedTagId
import com.fromsukong.everything.habits.writeOrFallbackTagId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

data class HabitSheetState(
    val id: String,
    val existing: HabitProgressDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

data class NfcLinkSheetState(
    val habit: HabitProgressDto,
    val status: NfcLinkStatus = NfcLinkStatus.Scanning,
)

/** Manages Habits list, create/edit/delete, and NFC tag linking/fallback taps. */
internal class HabitsController(
    private val appContext: Context,
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: HabitsApi = HabitsApi(),
) {
    private val latestFetch = AtomicLong(0L)
    private val nfcHandling = AtomicBoolean(false)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(HABITS_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<HabitsListResponse>(raw).habits
            }.getOrNull() ?: return@launch
            uiState.update {
                if (it.habits.isEmpty()) {
                    it.copy(habits = cached, accountStats = it.accountStats.copy(habitsLoaded = true))
                } else {
                    it
                }
            }
        }
    }

    fun refresh(days: Int = 35) {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val fetch = latestFetch.incrementAndGet()
        uiState.update { it.copy(habitsLoading = true) }
        scope.launch {
            api.fetchHabits(config, days = days)
                .onSuccess { res ->
                    if (latestFetch.get() != fetch) return@onSuccess
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            key = HABITS_CACHE_KEY,
                            payloadJson = EverythingJson.encodeToString(res),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    uiState.update {
                        it.copy(
                            habits = res.habits,
                            habitsLoading = false,
                            habitsError = null,
                            accountStats = it.accountStats.copy(habitsLoaded = true),
                        )
                    }
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    uiState.update {
                        it.copy(habitsLoading = false, habitsError = habitsErrorMessage(err))
                    }
                }
        }
    }

    fun openSheet(existing: HabitProgressDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update { it.copy(habitSheet = HabitSheetState(id = id, existing = existing)) }
    }

    fun closeSheet() {
        uiState.update { it.copy(habitSheet = null) }
    }

    fun save(request: PutHabitRequest) {
        val state = uiState.value
        val sheet = state.habitSheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(habitSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.putHabit(state.config, sheet.id, request)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            habitSheet = s.habitSheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Habit saved",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = habitsErrorMessage(err)
                    uiState.update { s ->
                        val open = s.habitSheet
                        if (open?.id == sheet.id) {
                            s.copy(habitSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun delete() {
        val state = uiState.value
        val sheet = state.habitSheet ?: return
        if (sheet.existing == null || !state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(habitSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.deleteHabit(state.config, sheet.id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            habitSheet = s.habitSheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Habit removed",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = habitsErrorMessage(err)
                    uiState.update { s ->
                        val open = s.habitSheet
                        if (open?.id == sheet.id) {
                            s.copy(habitSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun openNfcLink(habit: HabitProgressDto) {
        uiState.update { it.copy(nfcLinkSheet = NfcLinkSheetState(habit = habit)) }
    }

    fun closeNfcLink() {
        nfcHandling.set(false)
        uiState.update { it.copy(nfcLinkSheet = null) }
    }

    fun setNfcDisabledError() {
        uiState.update { s ->
            val sheet = s.nfcLinkSheet ?: return@update s
            s.copy(
                nfcLinkSheet = sheet.copy(
                    status = NfcLinkStatus.Error(
                        message = "NFC is turned off. Turn it on to link a tag.",
                        openNfcSettings = true,
                    ),
                ),
            )
        }
    }

    fun setNfcUnavailableError() {
        uiState.update { s ->
            val sheet = s.nfcLinkSheet ?: return@update s
            s.copy(
                nfcLinkSheet = sheet.copy(
                    status = NfcLinkStatus.Error(
                        message = "This phone does not have NFC.",
                        openNfcSettings = false,
                    ),
                ),
            )
        }
    }

    fun resetNfcScan() {
        nfcHandling.set(false)
        uiState.update { s ->
            val sheet = s.nfcLinkSheet ?: return@update s
            s.copy(nfcLinkSheet = sheet.copy(status = NfcLinkStatus.Scanning))
        }
    }

    fun onTagDiscoveredInForeground(tag: Tag) {
        val linkSheet = uiState.value.nfcLinkSheet
        if (linkSheet != null) {
            if (linkSheet.status !is NfcLinkStatus.Scanning) return
            if (!nfcHandling.compareAndSet(false, true)) return
            handleTagLink(linkSheet.habit, tag)
            return
        }
        // Fallback while the app is open: if a read-only/UID tag is tapped, record it.
        if (!nfcHandling.compareAndSet(false, true)) return
        scope.launch {
            try {
                val tagId = withContext(Dispatchers.IO) { readTagIdForFallback(tag) } ?: return@launch
                if (matchHabitForTag(uiState.value.habits, tagId) == null) return@launch
                val outcome = NfcTapRecorder.recordTagTap(appContext, tagId)
                if (outcome.accepted) {
                    uiState.update { it.copy(transientMessage = outcome.message) }
                    refresh()
                }
            } finally {
                nfcHandling.set(false)
            }
        }
    }

    private fun handleTagLink(habit: HabitProgressDto, tag: Tag) {
        uiState.update { s ->
            val cur = s.nfcLinkSheet ?: return@update s
            if (cur.habit.id != habit.id) return@update s
            s.copy(nfcLinkSheet = cur.copy(status = NfcLinkStatus.Writing))
        }
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { writeOrFallbackTagId(tag) }
                when (result) {
                    is NfcLinkResult.Error -> {
                        uiState.update { s ->
                            val cur = s.nfcLinkSheet ?: return@update s
                            s.copy(nfcLinkSheet = cur.copy(status = NfcLinkStatus.Error(result.message, result.openNfcSettings)))
                        }
                    }
                    is NfcLinkResult.Success -> {
                        val putBody = withAddedTagId(habit, result.tagId)
                        val config = uiState.value.config
                        if (putBody == null || !config.isConfigured) {
                            uiState.update { s ->
                                val cur = s.nfcLinkSheet ?: return@update s
                                s.copy(nfcLinkSheet = cur.copy(status = NfcLinkStatus.Error("Could not save tag to this habit.")))
                            }
                            return@launch
                        }
                        api.putHabit(config, habit.id, putBody)
                            .onSuccess {
                                val doneMsg = if (result.usedFallbackUid) {
                                    "Tag linked using its built-in ID."
                                } else {
                                    "Tag linked."
                                }
                                uiState.update { s ->
                                    val cur = s.nfcLinkSheet
                                    s.copy(
                                        nfcLinkSheet = cur?.copy(status = NfcLinkStatus.Success(doneMsg)),
                                        transientMessage = doneMsg,
                                    )
                                }
                                refresh()
                            }
                            .onFailure { err ->
                                uiState.update { s ->
                                    val cur = s.nfcLinkSheet ?: return@update s
                                    s.copy(nfcLinkSheet = cur.copy(status = NfcLinkStatus.Error(habitsErrorMessage(err))))
                                }
                            }
                    }
                }
            } finally {
                nfcHandling.set(false)
            }
        }
    }
}
