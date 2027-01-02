@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.fromsukong.everything.money

import com.fromsukong.everything.data.HttpStatusException
import java.io.IOException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.math.abs

object OweKind {
    const val THEY_OWE = "they_owe"
    const val I_OWE = "i_owe"
    const val THEY_PAID = "they_paid"
    const val I_PAID = "i_paid"

    fun isShare(kind: String): Boolean = kind == THEY_OWE
    fun isRepayment(kind: String): Boolean = kind == THEY_PAID || kind == I_PAID
}

/**
 * Lenient serializer for optional server timestamps: accepts JSON strings or numbers and maps
 * JSON `null`/objects/arrays to Kotlin null. Never used for data sent back to the server.
 */
object LenientNullableStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientNullableString", PrimitiveKind.STRING).nullable

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }

    override fun deserialize(decoder: Decoder): String? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        return when (val element: JsonElement = jsonDecoder.decodeJsonElement()) {
            is JsonNull -> null
            is JsonPrimitive -> element.content
            else -> null
        }
    }
}

@Serializable
data class ContactDto(
    val id: String,
    val name: String,
    val note: String? = null,
    val balanceSatang: Long = 0,
    val relationship: String? = null,
    val howMet: String? = null,
    val firstMetOn: String? = null,
    val birthday: String? = null,
    val hasPhoto: Boolean = false,
    @Serializable(with = LenientNullableStringSerializer::class)
    val photoUpdatedAt: String? = null,
    val lastMetOn: String? = null,
    val minutesTogether90d: Long? = null,
) {
    override fun toString(): String = "ContactDto(id=$id, name=<redacted>, balance=<redacted>)"
}

@Serializable
data class ContactsListResponse(
    val contacts: List<ContactDto> = emptyList(),
)

@Serializable
data class PutContactRequest(
    val name: String,
    val note: String? = null,
    val relationship: String? = null,
    val howMet: String? = null,
    val firstMetOn: String? = null,
    val birthday: String? = null,
) {
    override fun toString(): String = "PutContactRequest(name=<redacted>)"
}

/** Builds the explicit PUT /v1/contacts/{id} body: every optional key is present as value or null. */
fun buildPutContactJson(payload: PutContactRequest): String =
    buildJsonObject {
        put("name", JsonPrimitive(payload.name.trim()))
        put("note", nullableJsonString(payload.note))
        put("relationship", nullableJsonString(payload.relationship))
        put("howMet", nullableJsonString(payload.howMet))
        put("firstMetOn", nullableJsonString(payload.firstMetOn))
        put("birthday", nullableJsonString(payload.birthday))
    }.toString()

private fun nullableJsonString(raw: String?): JsonElement {
    val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return JsonNull
    return JsonPrimitive(cleaned)
}

@Serializable
data class ContactHistoryEntryDto(
    val id: String,
    val date: String = "",
    val startIso: String? = null,
    val minutes: Long? = null,
    val title: String = "",
    val source: String = "log",
) {
    override fun toString(): String = "ContactHistoryEntryDto(id=$id, date=$date, source=$source)"
}

@Serializable
data class ContactHistoryResponse(
    val entries: List<ContactHistoryEntryDto> = emptyList(),
)

@Serializable
data class ContactMeetingRequest(
    val date: String,
    val note: String? = null,
) {
    override fun toString(): String = "ContactMeetingRequest(date=$date, note=<redacted>)"
}

@Serializable
data class ContactResponse(
    val contact: ContactDto,
)

@Serializable
data class MoneyOweDto(
    val id: String,
    val contactId: String,
    val kind: String,
    val amountSatang: Long,
    val txId: String? = null,
    val occurredOn: String,
    val note: String? = null,
    val space: String? = null,
) {
    override fun toString(): String = "MoneyOweDto(id=$id, contactId=$contactId, kind=$kind, amount=<redacted>)"
}

@Serializable
data class OwesListResponse(
    val owes: List<MoneyOweDto> = emptyList(),
)

@Serializable
data class PutOweRequest(
    val contactId: String,
    val kind: String,
    val amountSatang: Long,
    val txId: String? = null,
    val occurredOn: String,
    val note: String? = null,
    val space: String? = null,
) {
    override fun toString(): String = "PutOweRequest(contactId=$contactId, kind=$kind, amount=<redacted>)"
}

@Serializable
data class OweResponse(
    val owe: MoneyOweDto,
)

@Serializable
data class TxOweViewDto(
    val id: String,
    val contactId: String,
    val contactName: String,
    val kind: String,
    val amountSatang: Long,
) {
    override fun toString(): String = "TxOweViewDto(id=$id, contactId=$contactId, kind=$kind, amount=<redacted>)"
}

/**
 * Computes one other person's equal share of a transaction in satang.
 * Uses integer division so N-1 shares never exceed the total (owner absorbs any remainder).
 */
fun computeEqualShareSatang(txAmountSatang: Long, peopleCount: Int): Long {
    if (peopleCount < 2) return 0L
    val mag = abs(txAmountSatang)
    return mag / peopleCount.toLong()
}

/** Total satang already assigned to owes on a transaction. */
fun existingOwesTotalSatang(existingOwes: List<TxOweViewDto>): Long =
    existingOwes.fold(0L) { acc, owe -> acc + owe.amountSatang.coerceAtLeast(0L) }

/** Remaining unassigned magnitude of a transaction after existing owes. */
fun remainingTxAmountSatang(txAmountSatang: Long, existingOwes: List<TxOweViewDto>): Long =
    (abs(txAmountSatang) - existingOwesTotalSatang(existingOwes)).coerceAtLeast(0L)

/**
 * Computes the owner's signed portion of a transaction including both saved owes and unsaved
 * draft amounts. Outgoing stays <= 0; incoming stays >= 0.
 */
fun computeEffectiveOwnerPartSatang(
    txAmountSatang: Long,
    existingOwes: List<TxOweViewDto>,
    draftAmountsSatang: List<Long>,
): Long {
    val existingSum = existingOwesTotalSatang(existingOwes)
    val draftSum = draftAmountsSatang.fold(0L) { acc, v -> acc + v.coerceAtLeast(0L) }
    val excluded = existingSum + draftSum
    return when {
        txAmountSatang < 0L -> (txAmountSatang + excluded).coerceAtMost(0L)
        txAmountSatang > 0L -> (txAmountSatang - excluded).coerceAtLeast(0L)
        else -> 0L
    }
}

/**
 * Default repayment amount when matching an incoming transaction to a person:
 * min(remaining tx amount, what they owe). Zero when they do not owe anything.
 */
fun defaultPaidBackSatang(
    txAmountSatang: Long,
    existingOwes: List<TxOweViewDto>,
    contactBalanceSatang: Long,
): Long {
    if (txAmountSatang <= 0L || contactBalanceSatang <= 0L) return 0L
    val remaining = remainingTxAmountSatang(txAmountSatang, existingOwes)
    return minOf(remaining, contactBalanceSatang)
}

/** Checks whether adding [newKind] conflicts with existing owes on the same transaction. */
fun hasMixedOweKind(existingOwes: List<TxOweViewDto>, newKind: String): Boolean {
    val newIsShare = OweKind.isShare(newKind)
    val newIsRepay = OweKind.isRepayment(newKind)
    return existingOwes.any { other ->
        (newIsShare && OweKind.isRepayment(other.kind)) ||
            (newIsRepay && OweKind.isShare(other.kind))
    }
}

/** Validates an amount before sending an owe entry. Returns an error message or null. */
fun validateOweDraft(
    contactId: String?,
    amountSatang: Long?,
    maxSatang: Long? = null,
): String? {
    if (contactId.isNullOrBlank()) return "Choose a person."
    if (amountSatang == null || amountSatang <= 0L) return "Enter an amount greater than 0."
    if (maxSatang != null && amountSatang > maxSatang) {
        return "Amount cannot exceed ${formatBaht(maxSatang)}."
    }
    return null
}

/** Computes aggregate totals (owedToMe, iOwe) directly from a contact list. */
fun computeOweTotals(contacts: List<ContactDto>): Pair<Long, Long> {
    var owedToMe = 0L
    var iOwe = 0L
    for (c in contacts) {
        if (c.balanceSatang > 0L) {
            owedToMe += c.balanceSatang
        } else if (c.balanceSatang < 0L) {
            iOwe += -c.balanceSatang
        }
    }
    return owedToMe to iOwe
}

fun formatContactBalanceStatus(balanceSatang: Long): String = when {
    balanceSatang > 0L -> "owes you ${formatBaht(balanceSatang)}"
    balanceSatang < 0L -> "you owe ${formatBaht(-balanceSatang)}"
    else -> "Settled"
}

fun oweKindLabel(kind: String): String = when (kind) {
    OweKind.THEY_OWE -> "They owe you"
    OweKind.I_OWE -> "They paid for you"
    OweKind.THEY_PAID -> "They paid you back"
    OweKind.I_PAID -> "You paid them back"
    else -> kind
}

fun formatSatangAsInput(satang: Long): String {
    if (satang <= 0L) return ""
    val baht = satang / 100L
    val rem = satang % 100L
    return if (rem == 0L) {
        baht.toString()
    } else {
        "$baht.${rem.toString().padStart(2, '0')}"
    }
}

fun oweErrorMessage(err: Throwable, deletingContact: Boolean = false): String = when (err) {
    is HttpStatusException -> when {
        err.isAuthError -> "Server token needs money access. Check Settings."
        err.isConflict && deletingContact -> "Settle this balance before removing this person."
        err.isNotFound -> "That entry was not found on the server."
        err.code == 400 -> "Could not save that. Check the values and try again."
        err.code >= 500 -> "Server had a problem. Try again in a moment."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Couldn't reach the server. Check your connection and try again."
    else -> "Something went wrong. Please try again."
}
