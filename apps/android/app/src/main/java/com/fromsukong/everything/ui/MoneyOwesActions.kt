package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactsListResponse
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.MoneyOweDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.PutContactRequest
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.money.oweErrorMessage
import com.fromsukong.everything.money.parseBahtToSatang
import com.fromsukong.everything.money.spaceToMoneyParam
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

internal const val MONEY_CONTACTS_CACHE_KEY = "money_contacts_latest"

/** Open contact sheet state (history, edit, record payment, or "they paid for me"). */
data class ContactSheetState(
    val contact: ContactDto? = null,
    val draftId: String = UUID.randomUUID().toString(),
    val owes: List<MoneyOweDto> = emptyList(),
    val loadingOwes: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val initialOweMode: String? = null,
)

/** Shared money-owes and contacts state bundled neatly to keep MainUiState edits tiny. */
data class MoneyOwesUiState(
    val contacts: List<ContactDto> = emptyList(),
    val error: String? = null,
    val contactSheet: ContactSheetState? = null,
    val showQuickOweSheet: Boolean = false,
    val quickOweMode: String = OweKind.THEY_PAID,
    val quickOweError: String? = null,
    val quickOweSaving: Boolean = false,
    val txOweBusy: Boolean = false,
    val txOweError: String? = null,
)

internal suspend fun loadCachedContacts(dao: OutboxDao): List<ContactDto>? {
    val raw = dao.getSnapshot(MONEY_CONTACTS_CACHE_KEY)?.payloadJson ?: return null
    return runCatching { MoneyJson.decodeFromString<ContactsListResponse>(raw).contacts }.getOrNull()
}

/**
 * Manages contacts and money-owed entries.
 * Mirrors [HoldingsController]: reads are cached locally, writes are server-authoritative
 * with stable client-supplied UUIDs so retries are idempotent.
 */
internal class MoneyOwesController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val api: EverythingApi,
    private val dao: OutboxDao,
    private val refreshMonth: () -> Unit,
) {
    private val contactsFetchSeq = AtomicLong(0L)
    private val owesFetchSeq = AtomicLong(0L)

    fun loadCached() {
        scope.launch {
            val cached = loadCachedContacts(dao) ?: return@launch
            uiState.update { s ->
                if (s.moneyOwes.contacts.isEmpty()) {
                    s.copy(
                        moneyOwes = s.moneyOwes.copy(contacts = cached),
                        accountStats = s.accountStats.copy(contactsLoaded = true),
                    )
                } else {
                    s
                }
            }
        }
    }

    fun refreshContacts() {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val seq = contactsFetchSeq.incrementAndGet()
        scope.launch {
            api.fetchContacts(config)
                .onSuccess { res ->
                    if (contactsFetchSeq.get() != seq) return@onSuccess
                    dao.upsertSnapshot(
                        SnapshotEntity(
                            key = MONEY_CONTACTS_CACHE_KEY,
                            payloadJson = MoneyJson.encodeToString(res),
                            fetchedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    uiState.update { s ->
                        val refreshedSelected = s.moneyOwes.contactSheet?.contact?.let { cur ->
                            res.contacts.firstOrNull { it.id == cur.id } ?: cur
                        }
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = res.contacts,
                                error = null,
                                contactSheet = s.moneyOwes.contactSheet?.copy(contact = refreshedSelected),
                            ),
                            accountStats = s.accountStats.copy(contactsLoaded = true),
                        )
                    }
                }
                .onFailure { err ->
                    if (contactsFetchSeq.get() != seq) return@onFailure
                    uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(error = oweErrorMessage(err))) }
                }
        }
    }

    fun openContact(contact: ContactDto?, initialOweMode: String? = null) {
        val draftId = contact?.id ?: UUID.randomUUID().toString()
        uiState.update { s ->
            s.copy(
                moneyOwes = s.moneyOwes.copy(
                    contactSheet = ContactSheetState(
                        contact = contact,
                        draftId = draftId,
                        loadingOwes = contact != null,
                        initialOweMode = initialOweMode,
                    ),
                ),
            )
        }
        if (contact != null) refreshOwesForContact(contact.id)
    }

    fun closeContact() {
        uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = null)) }
    }

    fun openQuickOwe(kind: String) {
        uiState.update { s ->
            s.copy(
                moneyOwes = s.moneyOwes.copy(
                    showQuickOweSheet = true,
                    quickOweMode = kind,
                    quickOweError = null,
                ),
            )
        }
        refreshContacts()
    }

    fun closeQuickOwe() {
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(showQuickOweSheet = false, quickOweError = null))
        }
    }

    private fun refreshOwesForContact(contactId: String) {
        val config = uiState.value.config
        if (!config.isConfigured) return
        val seq = owesFetchSeq.incrementAndGet()
        scope.launch {
            api.fetchMoneyOwes(config, contactId = contactId)
                .onSuccess { res ->
                    if (owesFetchSeq.get() != seq) return@onSuccess
                    uiState.update { s ->
                        val open = s.moneyOwes.contactSheet
                        if (open?.contact?.id != contactId) {
                            s
                        } else {
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contactSheet = open.copy(owes = res.owes, loadingOwes = false, error = null),
                                ),
                            )
                        }
                    }
                }
                .onFailure { err ->
                    if (owesFetchSeq.get() != seq) return@onFailure
                    uiState.update { s ->
                        val open = s.moneyOwes.contactSheet
                        if (open?.contact?.id != contactId) {
                            s
                        } else {
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contactSheet = open.copy(loadingOwes = false, error = oweErrorMessage(err)),
                                ),
                            )
                        }
                    }
                }
        }
    }

    fun saveContact(id: String, rawName: String, rawNote: String?) {
        val state = uiState.value
        val sheet = state.moneyOwes.contactSheet ?: return
        val name = rawName.trim()
        if (name.isEmpty()) {
            uiState.update { s ->
                s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = sheet.copy(error = "Enter a name.")))
            }
            return
        }
        if (!state.config.isConfigured || sheet.saving) return
        val note = rawNote?.trim()?.takeIf { it.isNotEmpty() }
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.putContact(state.config, id, PutContactRequest(name = name, note = note))
                .onSuccess { res ->
                    uiState.update { s ->
                        val updatedList = s.moneyOwes.contacts.filterNot { it.id == res.contact.id } + res.contact
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = updatedList.sortedBy { it.name.lowercase() },
                                contactSheet = s.moneyOwes.contactSheet?.copy(
                                    contact = res.contact,
                                    saving = false,
                                    error = null,
                                ),
                            ),
                            transientMessage = "Person saved",
                        )
                    }
                    refreshContacts()
                    refreshMonth()
                }
                .onFailure { err ->
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contactSheet = s.moneyOwes.contactSheet?.copy(
                                    saving = false,
                                    error = oweErrorMessage(err),
                                ),
                            ),
                        )
                    }
                }
        }
    }

    suspend fun createContactInline(rawName: String, clientId: String = UUID.randomUUID().toString()): Result<ContactDto> {
        val config = uiState.value.config
        val name = rawName.trim()
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Enter a name."))
        if (!config.isConfigured) return Result.failure(IllegalStateException("Server not configured."))
        return api.putContact(config, clientId, PutContactRequest(name = name, note = null))
            .map { it.contact }
            .onSuccess { created ->
                uiState.update { s ->
                    val merged = (s.moneyOwes.contacts.filterNot { it.id == created.id } + created)
                        .sortedBy { it.name.lowercase() }
                    s.copy(moneyOwes = s.moneyOwes.copy(contacts = merged))
                }
                refreshContacts()
            }
    }

    fun deleteContact(id: String) {
        val state = uiState.value
        val sheet = state.moneyOwes.contactSheet ?: return
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = sheet.copy(saving = true, error = null)))
        }
        scope.launch {
            api.deleteContact(state.config, id)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = s.moneyOwes.contacts.filterNot { it.id == id },
                                contactSheet = null,
                            ),
                            transientMessage = "Person removed",
                        )
                    }
                    refreshContacts()
                    refreshMonth()
                }
                .onFailure { err ->
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contactSheet = s.moneyOwes.contactSheet?.copy(
                                    saving = false,
                                    error = oweErrorMessage(err, deletingContact = true),
                                ),
                            ),
                        )
                    }
                }
        }
    }

    fun saveStandaloneOwe(
        clientId: String,
        contactId: String,
        kind: String,
        rawAmount: String,
        occurredOn: String,
        rawNote: String?,
        closeQuickSheet: Boolean = false,
    ) {
        val state = uiState.value
        val satang = parseBahtToSatang(rawAmount)?.takeIf { it > 0L }
        val error = when {
            contactId.isBlank() -> "Choose a person."
            satang == null -> "Enter an amount greater than 0."
            else -> null
        }
        if (error != null) {
            setStandaloneError(closeQuickSheet, error)
            return
        }
        if (!state.config.isConfigured) return
        val spaceParam = spaceToMoneyParam(state.effectiveSpace).takeUnless { it == "all" }
        val request = PutOweRequest(
            contactId = contactId,
            kind = kind,
            amountSatang = satang ?: return,
            txId = null,
            occurredOn = occurredOn.trim().ifEmpty { LocalDate.now().toString() },
            note = rawNote?.trim()?.takeIf { it.isNotEmpty() },
            space = spaceParam,
        )
        setStandaloneSaving(closeQuickSheet, true)
        scope.launch {
            api.putMoneyOwe(state.config, clientId, request)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                quickOweSaving = false,
                                quickOweError = null,
                                showQuickOweSheet = if (closeQuickSheet) false else s.moneyOwes.showQuickOweSheet,
                                contactSheet = s.moneyOwes.contactSheet?.copy(saving = false, error = null),
                            ),
                            transientMessage = "Saved",
                        )
                    }
                    refreshContacts()
                    refreshMonth()
                    if (uiState.value.moneyOwes.contactSheet?.contact?.id == contactId) {
                        refreshOwesForContact(contactId)
                    }
                }
                .onFailure { err ->
                    setStandaloneError(closeQuickSheet, oweErrorMessage(err))
                }
        }
    }

    fun saveTxOwes(
        txId: String,
        occurredOn: String,
        spaceParam: String?,
        entries: List<Pair<String, PutOweRequest>>,
        onDone: () -> Unit = {},
    ) {
        val state = uiState.value
        if (!state.config.isConfigured || entries.isEmpty() || state.moneyOwes.txOweBusy) return
        uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(txOweBusy = true, txOweError = null)) }
        scope.launch {
            var firstError: Throwable? = null
            for ((clientId, rawReq) in entries) {
                val req = rawReq.copy(
                    txId = txId,
                    occurredOn = occurredOn.take(10),
                    space = spaceParam?.takeUnless { it == "all" },
                )
                val res = api.putMoneyOwe(state.config, clientId, req)
                if (res.isFailure) {
                    firstError = res.exceptionOrNull()
                    break
                }
            }
            if (firstError == null) {
                uiState.update { s ->
                    s.copy(
                        moneyOwes = s.moneyOwes.copy(txOweBusy = false, txOweError = null),
                        transientMessage = "Split saved",
                    )
                }
                refreshContacts()
                refreshMonth()
                onDone()
            } else {
                uiState.update { s ->
                    s.copy(
                        moneyOwes = s.moneyOwes.copy(
                            txOweBusy = false,
                            txOweError = oweErrorMessage(firstError),
                        ),
                    )
                }
                refreshContacts()
                refreshMonth()
            }
        }
    }

    fun deleteOwe(oweId: String, contactId: String? = null) {
        val state = uiState.value
        if (!state.config.isConfigured) return
        uiState.update { s ->
            s.copy(
                moneyOwes = s.moneyOwes.copy(
                    txOweBusy = true,
                    txOweError = null,
                    contactSheet = s.moneyOwes.contactSheet?.copy(saving = true, error = null),
                ),
            )
        }
        scope.launch {
            api.deleteMoneyOwe(state.config, oweId)
                .onSuccess {
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                txOweBusy = false,
                                txOweError = null,
                                contactSheet = s.moneyOwes.contactSheet?.copy(
                                    owes = s.moneyOwes.contactSheet.owes.filterNot { it.id == oweId },
                                    saving = false,
                                    error = null,
                                ),
                            ),
                            transientMessage = "Removed",
                        )
                    }
                    refreshContacts()
                    refreshMonth()
                    if (contactId != null && uiState.value.moneyOwes.contactSheet?.contact?.id == contactId) {
                        refreshOwesForContact(contactId)
                    }
                }
                .onFailure { err ->
                    val msg = oweErrorMessage(err)
                    uiState.update { s ->
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                txOweBusy = false,
                                txOweError = msg,
                                contactSheet = s.moneyOwes.contactSheet?.copy(saving = false, error = msg),
                            ),
                        )
                    }
                }
        }
    }

    fun clearTxOweError() {
        uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(txOweError = null)) }
    }

    private fun setStandaloneSaving(quickSheet: Boolean, saving: Boolean) {
        uiState.update { s ->
            if (quickSheet) {
                s.copy(moneyOwes = s.moneyOwes.copy(quickOweSaving = saving, quickOweError = null))
            } else {
                s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = s.moneyOwes.contactSheet?.copy(saving = saving, error = null)))
            }
        }
    }

    private fun setStandaloneError(quickSheet: Boolean, message: String) {
        uiState.update { s ->
            if (quickSheet) {
                s.copy(moneyOwes = s.moneyOwes.copy(quickOweSaving = false, quickOweError = message))
            } else {
                s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = s.moneyOwes.contactSheet?.copy(saving = false, error = message)))
            }
        }
    }
}
