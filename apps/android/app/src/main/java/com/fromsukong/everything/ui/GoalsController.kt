package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalsApi
import com.fromsukong.everything.goals.GoalsListResponse
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.goals.goalsErrorMessage
import com.fromsukong.everything.goals.toPutRequest
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val GOALS_CACHE_KEY = "goals_latest"

data class GoalSheetState(
    val id: String,
    val existing: GoalDto? = null,
    val saving: Boolean = false,
    val error: String? = null,
)

/** Manages Goals list, create/edit/delete, step toggles, and status transitions. */
internal class GoalsController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val dao: OutboxDao,
    private val api: GoalsApi = GoalsApi(),
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val raw = dao.getSnapshot(GOALS_CACHE_KEY)?.payloadJson ?: return@launch
            val cached = runCatching {
                EverythingJson.decodeFromString<GoalsListResponse>(raw).goals
            }.getOrNull() ?: return@launch
            uiState.update {
                if (it.goals.isEmpty()) {
                    it.copy(goals = cached, accountStats = it.accountStats.copy(goalsLoaded = true))
                } else {
                    it
                }
            }
        }
    }

    fun refresh() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val fetch = latestFetch.incrementAndGet()
        uiState.update { it.copy(goalsLoading = true) }
        scope.launch {
            api.fetchGoals(config)
                .onSuccess { res ->
                    if (latestFetch.get() != fetch) return@onSuccess
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            key = GOALS_CACHE_KEY,
                            payloadJson = EverythingJson.encodeToString(res),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    uiState.update {
                        it.copy(
                            goals = res.goals,
                            goalsLoading = false,
                            goalsError = null,
                            accountStats = it.accountStats.copy(goalsLoaded = true),
                        )
                    }
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    uiState.update {
                        it.copy(goalsLoading = false, goalsError = goalsErrorMessage(err))
                    }
                }
        }
    }

    fun openSheet(existing: GoalDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update { it.copy(goalSheet = GoalSheetState(id = id, existing = existing)) }
    }

    fun closeSheet() {
        uiState.update { it.copy(goalSheet = null) }
    }

    fun save(request: PutGoalRequest) {
        val state = uiState.value
        val sheet = state.goalSheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(goalSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.putGoal(state.config, sheet.id, request)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            goalSheet = s.goalSheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Goal saved",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = goalsErrorMessage(err)
                    uiState.update { s ->
                        val open = s.goalSheet
                        if (open?.id == sheet.id) {
                            s.copy(goalSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    fun toggleStep(goal: GoalDto, stepId: String) {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val nextSteps = goal.steps.map { step ->
            if (step.id == stepId) step.copy(done = !step.done) else step
        }
        // Optimistic UI update while sending the PUT.
        uiState.update { s ->
            s.copy(goals = s.goals.map { if (it.id == goal.id) it.copy(steps = nextSteps) else it })
        }
        scope.launch {
            api.putGoal(config, goal.id, goal.toPutRequest(stepsOverride = nextSteps))
                .onSuccess { refresh() }
                .onFailure { err ->
                    uiState.update { it.copy(transientMessage = goalsErrorMessage(err)) }
                    refresh()
                }
        }
    }

    fun complete(goal: GoalDto) = runStatusAction(goal.id, "Goal completed") { cfg, id ->
        api.completeGoal(cfg, id)
    }

    fun drop(goal: GoalDto) = runStatusAction(goal.id, "Goal dropped") { cfg, id ->
        api.dropGoal(cfg, id)
    }

    fun reopen(goal: GoalDto) = runStatusAction(goal.id, "Goal reopened") { cfg, id ->
        api.reopenGoal(cfg, id)
    }

    fun delete() {
        val state = uiState.value
        val sheet = state.goalSheet ?: return
        if (sheet.existing == null || !state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(goalSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            api.deleteGoal(state.config, sheet.id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            goalSheet = s.goalSheet?.takeIf { it.id != sheet.id },
                            transientMessage = "Goal removed",
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = goalsErrorMessage(err)
                    uiState.update { s ->
                        val open = s.goalSheet
                        if (open?.id == sheet.id) {
                            s.copy(goalSheet = open.copy(saving = false, error = message))
                        } else {
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }

    private fun runStatusAction(
        id: String,
        doneMsg: String,
        call: suspend (com.fromsukong.everything.data.ServerConfig, String) -> Result<Unit>,
    ) {
        val config = uiState.value.config
        if (!config.isConfigured) return
        scope.launch {
            call(config, id)
                .onSuccess {
                    uiState.update { it.copy(transientMessage = doneMsg) }
                    refresh()
                }
                .onFailure { err ->
                    uiState.update { it.copy(transientMessage = goalsErrorMessage(err)) }
                }
        }
    }
}
