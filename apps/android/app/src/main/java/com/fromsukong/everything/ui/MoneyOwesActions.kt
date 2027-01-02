package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactHistoryEntryDto
import com.fromsukong.everything.money.ContactMeetingRequest
import com.fromsukong.everything.money.ContactPhotoCache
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

/** Per-contact detail page state: meeting history and logging support. */
data class ContactDetailUiState(
    val contactId: String,
    val history: List<ContactHistoryEntryDto> = emptyList(),
    val historyLoading: Boolean = false,
    val historyLoaded: Boolean = false,
    val historySupported: Boolean = true,
    val meetingsSupported: Boolean = true,
    val historyError: String? = null,
    val savingMeeting: Boolean = false,
    val meetingError: String? = null,
)

/** Editable profile fields sent to PUT /v1/contacts/{id}. */
data class ContactProfileDraft(
    val name: String,
    val note: String? = null,
    val relationship: String? = null,
    val howMet: String? = null,
    val firstMetOn: String? = null,
    val birthday: String? = null,
) {
    override fun toString(): String = "ContactProfileDraft(name=<redacted>)"
}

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
    val photoCacheEpoch: Long = 0L,
    val contactDetails: Map<String, ContactDetailUiState> = emptyMap(),
    val photoSupported: Boolean = true,
    val photoUploadingContactId: String? = null,
    val photoError: String? = null,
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
    private val photoCache: ContactPhotoCache? = null,
    private val onContactsChanged: () -> Unit = {},
) {
    private val contactsFetchSeq = AtomicLong(0L)
    private val owesFetchSeq = AtomicLong(0L)
    private val photoFetchInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val photoFetchFailed: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
            onContactsChanged()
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
                        val presentIds = res.contacts.mapTo(HashSet()) { it.id }
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = res.contacts,
                                error = null,
                                contactSheet = s.moneyOwes.contactSheet?.copy(contact = refreshedSelected),
                                contactDetails = s.moneyOwes.contactDetails.filterKeys { it in presentIds },
                            ),
                            accountStats = s.accountStats.copy(contactsLoaded = true),
                        )
                    }
                    onContactsChanged()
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

    fun saveContact(id: String, draft: ContactProfileDraft) {
        val state = uiState.value
        val sheet = state.moneyOwes.contactSheet ?: return
        val name = draft.name.trim()
        if (name.isEmpty()) {
            uiState.update { s ->
                s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = sheet.copy(error = "Enter a name.")))
            }
            return
        }
        if (!state.config.isConfigured || sheet.saving) return
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(contactSheet = sheet.copy(saving = true, error = null)))
        }
        val request = PutContactRequest(
            name = name,
            note = draft.note?.trim()?.takeIf { it.isNotEmpty() },
            relationship = draft.relationship?.trim()?.takeIf { it.isNotEmpty() },
            howMet = draft.howMet?.trim()?.takeIf { it.isNotEmpty() },
            firstMetOn = draft.firstMetOn?.trim()?.takeIf { it.isNotEmpty() },
            birthday = draft.birthday?.trim()?.takeIf { it.isNotEmpty() },
        )
        scope.launch {
            api.putContact(state.config, id, request)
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
                    onContactsChanged()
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
                onContactsChanged()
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
                    photoCache?.clearContact(id)
                    uiState.update { s ->
                        val stack = NavStack(
                            s.navStack.entries.filterNot { it is NavRoute.ContactDetail && it.contactId == id },
                        )
                        s.copy(
                            navStack = stack,
                            moneyOwes = s.moneyOwes.copy(
                                contacts = s.moneyOwes.contacts.filterNot { it.id == id },
                                contactSheet = null,
                                contactDetails = s.moneyOwes.contactDetails - id,
                                photoCacheEpoch = s.moneyOwes.photoCacheEpoch + 1L,
                            ),
                            transientMessage = "Person removed",
                        )
                    }
                    onContactsChanged()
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

    fun setPhotoError(message: String?) {
        uiState.update { s -> s.copy(moneyOwes = s.moneyOwes.copy(photoError = message)) }
    }

    fun fetchContactPhoto(contactId: String) {
        val state = uiState.value
        val contact = state.moneyOwes.contacts.firstOrNull { it.id == contactId } ?: return
        if (!contact.hasPhoto || !state.moneyOwes.photoSupported) return
        val cache = photoCache ?: return
        val version = contact.photoUpdatedAt
        val key = photoKey(contactId, version)
        if (key in photoFetchFailed) return
        if (!photoFetchInFlight.add(key)) return
        val config = state.config
        scope.launch {
            val cached = withContext(Dispatchers.IO) { cache.read(contactId, version) }
            if (cached != null) {
                photoFetchInFlight.remove(key)
                bumpPhotoEpoch()
                return@launch
            }
            if (!config.isConfigured) {
                photoFetchInFlight.remove(key)
                return@launch
            }
            api.fetchContactPhoto(config, contactId)
                .onSuccess { bytes ->
                    photoFetchInFlight.remove(key)
                    if (bytes.isEmpty()) {
                        photoFetchFailed.add(key)
                        return@onSuccess
                    }
                    val wrote = withContext(Dispatchers.IO) { cache.write(contactId, version, bytes) }
                    if (wrote) {
                        bumpPhotoEpoch()
                    } else {
                        photoFetchFailed.add(key)
                    }
                }
                .onFailure { err ->
                    photoFetchInFlight.remove(key)
                    if (err is HttpStatusException && err.isNotFound) {
                        uiState.update { s ->
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    photoSupported = false,
                                    photoError = null,
                                ),
                            )
                        }
                    } else {
                        photoFetchFailed.add(key)
                    }
                }
        }
    }

    fun uploadContactPhoto(contactId: String, jpegBytes: ByteArray) {
        val state = uiState.value
        if (!state.config.isConfigured || state.moneyOwes.photoUploadingContactId != null) return
        if (jpegBytes.isEmpty()) {
            setPhotoError("Couldn't process that photo.")
            return
        }
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(photoUploadingContactId = contactId, photoError = null))
        }
        scope.launch {
            api.putContactPhoto(state.config, contactId, jpegBytes)
                .onSuccess { returned ->
                    val current = uiState.value.moneyOwes.contacts.firstOrNull { it.id == contactId }
                    val version = returned?.photoUpdatedAt?.trim()?.takeIf { it.isNotEmpty() }
                        ?: current?.photoUpdatedAt?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "photo"
                    photoCache?.let { cache ->
                        withContext(Dispatchers.IO) { cache.write(contactId, version, jpegBytes) }
                    }
                    photoFetchFailed.remove(photoKey(contactId, version))
                    uiState.update { s ->
                        val nextContacts = s.moneyOwes.contacts.map { c ->
                            if (c.id == contactId) {
                                c.copy(hasPhoto = true, photoUpdatedAt = version)
                            } else {
                                c
                            }
                        }
                        val nextSheetContact = s.moneyOwes.contactSheet?.contact?.let { cur ->
                            nextContacts.firstOrNull { it.id == cur.id } ?: cur
                        }
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = nextContacts,
                                contactSheet = s.moneyOwes.contactSheet?.copy(contact = nextSheetContact),
                                photoUploadingContactId = null,
                                photoError = null,
                                photoSupported = true,
                                photoCacheEpoch = s.moneyOwes.photoCacheEpoch + 1L,
                            ),
                            transientMessage = "Photo saved",
                        )
                    }
                    onContactsChanged()
                    refreshContacts()
                }
                .onFailure { err ->
                    when {
                        err is HttpStatusException && err.isNotFound -> {
                            uiState.update { s ->
                                s.copy(
                                    moneyOwes = s.moneyOwes.copy(
                                        photoUploadingContactId = null,
                                        photoSupported = false,
                                        photoError = null,
                                    ),
                                )
                            }
                        }
                        else -> {
                            val message = if (err is HttpStatusException && err.code == 413) {
                                "Photo is too large."
                            } else {
                                oweErrorMessage(err)
                            }
                            uiState.update { s ->
                                s.copy(
                                    moneyOwes = s.moneyOwes.copy(
                                        photoUploadingContactId = null,
                                        photoError = message,
                                    ),
                                )
                            }
                        }
                    }
                }
        }
    }

    fun removeContactPhoto(contactId: String) {
        val state = uiState.value
        if (!state.config.isConfigured || state.moneyOwes.photoUploadingContactId != null) return
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(photoUploadingContactId = contactId, photoError = null))
        }
        scope.launch {
            api.deleteContactPhoto(state.config, contactId)
                .onSuccess {
                    photoCache?.let { cache -> withContext(Dispatchers.IO) { cache.clearContact(contactId) } }
                    uiState.update { s ->
                        val nextContacts = s.moneyOwes.contacts.map { c ->
                            if (c.id == contactId) c.copy(hasPhoto = false, photoUpdatedAt = null) else c
                        }
                        val nextSheetContact = s.moneyOwes.contactSheet?.contact?.let { cur ->
                            nextContacts.firstOrNull { it.id == cur.id } ?: cur
                        }
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contacts = nextContacts,
                                contactSheet = s.moneyOwes.contactSheet?.copy(contact = nextSheetContact),
                                photoUploadingContactId = null,
                                photoError = null,
                                photoCacheEpoch = s.moneyOwes.photoCacheEpoch + 1L,
                            ),
                            transientMessage = "Photo removed",
                        )
                    }
                    onContactsChanged()
                    refreshContacts()
                }
                .onFailure { err ->
                    when {
                        err is HttpStatusException && err.isNotFound -> {
                            photoCache?.let { cache -> withContext(Dispatchers.IO) { cache.clearContact(contactId) } }
                            uiState.update { s ->
                                val nextContacts = s.moneyOwes.contacts.map { c ->
                                    if (c.id == contactId) c.copy(hasPhoto = false, photoUpdatedAt = null) else c
                                }
                                s.copy(
                                    moneyOwes = s.moneyOwes.copy(
                                        contacts = nextContacts,
                                        photoUploadingContactId = null,
                                        photoSupported = false,
                                        photoError = null,
                                        photoCacheEpoch = s.moneyOwes.photoCacheEpoch + 1L,
                                    ),
                                )
                            }
                        }
                        else -> {
                            uiState.update { s ->
                                s.copy(
                                    moneyOwes = s.moneyOwes.copy(
                                        photoUploadingContactId = null,
                                        photoError = oweErrorMessage(err),
                                    ),
                                )
                            }
                        }
                    }
                }
        }
    }

    fun loadContactDetail(contactId: String, force: Boolean = false) {
        val state = uiState.value
        val existing = state.moneyOwes.contactDetails[contactId]
        if (existing != null) {
            if (existing.historyLoading) return
            if (existing.historyLoaded && !force) return
            if (!existing.historySupported && !force) return
        }
        val config = state.config
        if (!config.isConfigured) return
        val base = existing ?: ContactDetailUiState(contactId = contactId)
        uiState.update { s ->
            s.copy(
                moneyOwes = s.moneyOwes.copy(
                    contactDetails = s.moneyOwes.contactDetails +
                        (contactId to base.copy(historyLoading = true, historyError = null)),
                ),
            )
        }
        scope.launch {
            api.fetchContactHistory(config, contactId)
                .onSuccess { res ->
                    uiState.update { s ->
                        val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contactDetails = s.moneyOwes.contactDetails +
                                    (contactId to cur.copy(
                                        history = res.entries,
                                        historyLoading = false,
                                        historyLoaded = true,
                                        historySupported = true,
                                        historyError = null,
                                    )),
                            ),
                        )
                    }
                }
                .onFailure { err ->
                    if (err is HttpStatusException && err.isNotFound) {
                        uiState.update { s ->
                            val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contactDetails = s.moneyOwes.contactDetails +
                                        (contactId to cur.copy(
                                            historyLoading = false,
                                            historySupported = false,
                                            meetingsSupported = false,
                                            historyError = null,
                                        )),
                                ),
                            )
                        }
                    } else {
                        uiState.update { s ->
                            val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contactDetails = s.moneyOwes.contactDetails +
                                        (contactId to cur.copy(
                                            historyLoading = false,
                                            historyError = oweErrorMessage(err),
                                        )),
                                ),
                            )
                        }
                    }
                }
        }
    }

    fun logMeetingToday(contactId: String, note: String?) {
        val state = uiState.value
        if (!state.config.isConfigured) return
        val detail = state.moneyOwes.contactDetails[contactId]
        if (detail?.savingMeeting == true) return
        val today = state.todayBkk
        val previousLastMet = state.moneyOwes.contacts.firstOrNull { it.id == contactId }?.lastMetOn
        val meetingId = UUID.randomUUID().toString()
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        uiState.update { s ->
            val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
            s.copy(
                moneyOwes = s.moneyOwes.copy(
                    contacts = s.moneyOwes.contacts.map { c ->
                        if (c.id == contactId) c.copy(lastMetOn = today.toString()) else c
                    },
                    contactDetails = s.moneyOwes.contactDetails +
                        (contactId to cur.copy(savingMeeting = true, meetingError = null)),
                ),
            )
        }
        scope.launch {
            api.putContactMeeting(
                state.config,
                contactId,
                meetingId,
                ContactMeetingRequest(date = today.toString(), note = cleanNote),
            )
                .onSuccess {
                    uiState.update { s ->
                        val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                        s.copy(
                            moneyOwes = s.moneyOwes.copy(
                                contactDetails = s.moneyOwes.contactDetails +
                                    (contactId to cur.copy(savingMeeting = false, meetingError = null)),
                            ),
                            transientMessage = "Meeting logged",
                        )
                    }
                    onContactsChanged()
                    refreshContacts()
                    loadContactDetail(contactId, force = true)
                }
                .onFailure { err ->
                    if (err is HttpStatusException && err.isNotFound) {
                        uiState.update { s ->
                            val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contacts = s.moneyOwes.contacts.map { c ->
                                        if (c.id == contactId) c.copy(lastMetOn = previousLastMet) else c
                                    },
                                    contactDetails = s.moneyOwes.contactDetails +
                                        (contactId to cur.copy(
                                            savingMeeting = false,
                                            meetingsSupported = false,
                                            meetingError = null,
                                        )),
                                ),
                            )
                        }
                    } else {
                        uiState.update { s ->
                            val cur = s.moneyOwes.contactDetails[contactId] ?: ContactDetailUiState(contactId)
                            s.copy(
                                moneyOwes = s.moneyOwes.copy(
                                    contacts = s.moneyOwes.contacts.map { c ->
                                        if (c.id == contactId) c.copy(lastMetOn = previousLastMet) else c
                                    },
                                    contactDetails = s.moneyOwes.contactDetails +
                                        (contactId to cur.copy(
                                            savingMeeting = false,
                                            meetingError = oweErrorMessage(err),
                                        )),
                                ),
                            )
                        }
                    }
                }
        }
    }

    private fun photoKey(contactId: String, version: String?): String =
        contactId + "\n" + (version?.trim()?.takeIf { it.isNotEmpty() } ?: "photo")

    private fun bumpPhotoEpoch() {
        uiState.update { s ->
            s.copy(moneyOwes = s.moneyOwes.copy(photoCacheEpoch = s.moneyOwes.photoCacheEpoch + 1L))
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
