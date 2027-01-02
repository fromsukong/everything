package com.fromsukong.everything.money

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HttpStatusException
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_PLACE_CHARS = 100
private val AssetCode = Regex("[A-Z0-9]{1,15}")
private val PlainQuantity = Regex("""(\d{0,18})(?:\.(\d{0,8}))?""")

/** Commas only as thousands separators, so "0,5" is refused instead of read as 5. */
private val GroupedInteger = Regex("""[1-9]\d{0,2}(,\d{3})+""")

private val DayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
private val PriceTime = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.US)

/** What the holding sheet has typed into it. */
data class HoldingInput(
    val asset: String,
    val place: String,
    val quantity: String,
    val asOf: String,
)

/** The server's spelling of a typed quantity ("1,500.50" is "1500.5"), or null. */
fun normalizeQuantityInput(raw: String): String? {
    val trimmed = raw.trim()
    val integer = trimmed.substringBefore('.')
    if (',' in trimmed && !GroupedInteger.matches(integer)) return null
    val match = PlainQuantity.matchEntire(trimmed.replace(",", "")) ?: return null
    val (whole, fraction) = match.destructured
    if (whole.isEmpty() && fraction.isEmpty()) return null
    val head = whole.trimStart('0').ifEmpty { "0" }
    val tail = fraction.trimEnd('0')
    return if (tail.isEmpty()) head else "$head.$tail"
}

fun formatQuantity(quantity: String): String {
    val grouped = quantity.substringBefore('.').reversed().chunked(3).joinToString(",").reversed()
    val fraction = quantity.substringAfter('.', "")
    return if (fraction.isEmpty()) grouped else "$grouped.$fraction"
}

/** A changed balance is true as of today; an untouched one keeps its date. */
fun defaultHoldingAsOf(existing: MoneyHoldingDto?, typedQuantity: String, today: LocalDate): String =
    if (existing != null && normalizeQuantityInput(typedQuantity) == existing.quantity) {
        existing.asOf
    } else {
        today.toString()
    }

fun buildHoldingRequest(input: HoldingInput): Result<PutMoneyHoldingRequest> {
    fun refuse(message: String) =
        Result.failure<PutMoneyHoldingRequest>(IllegalArgumentException(message))

    val asset = input.asset.trim().uppercase(Locale.US)
    if (!AssetCode.matches(asset)) return refuse("Asset is a short code, such as THB or BTC.")
    val place = input.place.trim()
    if (place.isEmpty() || place.length > MAX_PLACE_CHARS || place.any { it.isISOControl() }) {
        return refuse("Say where it is, in up to $MAX_PLACE_CHARS characters.")
    }
    val quantity = normalizeQuantityInput(input.quantity)
        ?: return refuse("Enter a quantity, with up to 8 decimals.")
    val asOf = runCatching { LocalDate.parse(input.asOf.trim()) }.getOrNull()
        ?.takeIf { it.year in 2000..2100 }
        ?: return refuse("As of is a date, YYYY-MM-DD.")
    return Result.success(PutMoneyHoldingRequest(asset, quantity, place, asOf.toString()))
}

fun formatHoldingDate(isoDate: String, today: LocalDate): String {
    val date = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return isoDate
    return date.format(if (date.year == today.year) DayMonth else DayMonthYear)
}

/** The oldest price in use, so a stale one is not hidden behind a fresh one. */
fun oldestPriceLabel(holdings: List<MoneyHoldingDto>): String? =
    holdings
        .mapNotNull { it.priceAsOf }
        .mapNotNull { runCatching { Instant.parse(it) }.getOrNull() }
        .minOrNull()
        ?.let { PriceTime.format(it.atZone(BangkokZone)) }

fun holdingsErrorMessage(err: Throwable): String =
    if (err is HttpStatusException && err.isNotFound) {
        "Holdings aren't on this server yet. Update the server."
    } else {
        moneyErrorMessage(err)
    }
