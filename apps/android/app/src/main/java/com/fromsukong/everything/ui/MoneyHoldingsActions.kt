package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.money.HoldingInput
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.buildHoldingRequest
import com.fromsukong.everything.money.holdingsErrorMessage
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val MONEY_HOLDINGS_CACHE_KEY = "money_holdings_latest"

internal suspend fun loadCachedMoneyHoldings(dao: OutboxDao): MoneyHoldingsDto? {
    val raw = dao.getSnapshot(MONEY_HOLDINGS_CACHE_KEY)?.payloadJson ?: return null
    return runCatching { MoneyJson.decodeFromString<MoneyHoldingsDto>(raw) }.getOrNull()
}

/** The Holdings section and its sheet. Writes need the server; only reads are cached. */
internal class HoldingsController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val api: EverythingApi,
    private val dao: OutboxDao,
) {
    private val latestFetch = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val cached = loadCachedMoneyHoldings(dao) ?: return@launch
            uiState.update { if (it.moneyHoldings == null) it.copy(moneyHoldings = cached) else it }
        }
    }

    fun refresh() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val fetch = latestFetch.incrementAndGet()
        scope.launch {
            api.fetchMoneyHoldings(config)
                .onSuccess { dto ->
                    if (latestFetch.get() != fetch) return@onSuccess
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            key = MONEY_HOLDINGS_CACHE_KEY,
                            payloadJson = MoneyJson.encodeToString(dto),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    uiState.update { it.copy(moneyHoldings = dto, moneyHoldingsError = null) }
                }
                .onFailure { err ->
                    if (latestFetch.get() != fetch) return@onFailure
                    uiState.update { it.copy(moneyHoldingsError = holdingsErrorMessage(err)) }
                }
        }
    }

    /**
     * The id is fixed while the sheet is open, so saving again after a lost reply
     * rewrites the same holding instead of adding a second one.
     */
    fun open(existing: MoneyHoldingDto?) {
        val id = existing?.id ?: UUID.randomUUID().toString()
        uiState.update { it.copy(holdingSheet = HoldingSheetState(id, existing)) }
    }

    fun close() {
        uiState.update { it.copy(holdingSheet = null) }
    }

    fun save(input: HoldingInput) = write("Holding saved") { config, id ->
        buildHoldingRequest(input).fold(
            onSuccess = { api.putMoneyHolding(config, id, it) },
            onFailure = { Result.failure(it) },
        )
    }

    fun remove() = write("Holding removed") { config, id -> api.removeMoneyHolding(config, id) }

    private fun write(done: String, call: suspend (ServerConfig, String) -> Result<Unit>) {
        val state = uiState.value
        val sheet = state.holdingSheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { it.copy(holdingSheet = sheet.copy(saving = true, error = null)) }
        scope.launch {
            call(state.config, sheet.id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(holdingSheet = s.holdingSheet?.takeIf { it.id != sheet.id }, transientMessage = done)
                    }
                    refresh()
                }
                .onFailure { err ->
                    val message = err.message?.takeIf { err is IllegalArgumentException } ?: holdingsErrorMessage(err)
                    uiState.update { s ->
                        val open = s.holdingSheet
                        if (open?.id == sheet.id) {
                            s.copy(holdingSheet = open.copy(saving = false, error = message))
                        } else {
                            // The sheet was dismissed while saving: the failure must still show.
                            s.copy(transientMessage = message)
                        }
                    }
                }
        }
    }
}
