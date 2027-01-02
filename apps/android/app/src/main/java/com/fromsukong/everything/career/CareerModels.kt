package com.fromsukong.everything.career

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.domain.formatDisplayDate
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.money.parseBahtToSatang
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.Serializable

const val CAREER_MAX_AMOUNT_SATANG = 10_000_000_000_000L
const val CAREER_SERVER_MISSING_MESSAGE = "Update the server to use career."

private val MonthYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

@Serializable
data class CareerPayDto(
    val id: String,
    val effectiveDate: String,
    val monthlySatang: Long,
    val bonusSatang: Long? = null,
    val note: String? = null,
) {
    override fun toString(): String =
        "CareerPayDto(id=$id, effectiveDate=$effectiveDate, monthlySatang=<redacted>, bonusSatang=${if (bonusSatang != null) "<redacted>" else "null"}, note=${if (note != null) "<redacted>" else "null"})"
}

@Serializable
data class CareerRoleDto(
    val id: String,
    val company: String,
    val title: String,
    val startDate: String,
    val endDate: String? = null,
    val notes: String? = null,
    val months: Long = 0L,
    val pay: List<CareerPayDto> = emptyList(),
) {
    override fun toString(): String =
        "CareerRoleDto(id=$id, company=<redacted>, title=<redacted>, startDate=$startDate, endDate=$endDate, notes=${if (notes != null) "<redacted>" else "null"}, months=$months, payCount=${pay.size})"
}

@Serializable
data class CareerSummaryDto(
    val currentMonthlySatang: Long? = null,
    val firstMonthlySatang: Long? = null,
    val changePercent: Long? = null,
    val totalMonths: Long = 0L,
) {
    override fun toString(): String =
        "CareerSummaryDto(currentMonthlySatang=${if (currentMonthlySatang != null) "<redacted>" else "null"}, firstMonthlySatang=${if (firstMonthlySatang != null) "<redacted>" else "null"}, changePercent=$changePercent, totalMonths=$totalMonths)"
}

@Serializable
data class CareerViewDto(
    val roles: List<CareerRoleDto> = emptyList(),
    val summary: CareerSummaryDto = CareerSummaryDto(),
)

@Serializable
data class PutCareerRoleRequest(
    val company: String,
    val title: String,
    val startDate: String,
    val endDate: String? = null,
    val notes: String? = null,
) {
    override fun toString(): String =
        "PutCareerRoleRequest(company=<redacted>, title=<redacted>, startDate=$startDate, endDate=$endDate, notes=${if (notes != null) "<redacted>" else "null"})"
}

@Serializable
data class PutCareerPayRequest(
    val effectiveDate: String,
    val monthlySatang: Long,
    val bonusSatang: Long? = null,
    val note: String? = null,
) {
    override fun toString(): String =
        "PutCareerPayRequest(effectiveDate=$effectiveDate, monthlySatang=<redacted>, bonusSatang=${if (bonusSatang != null) "<redacted>" else "null"}, note=${if (note != null) "<redacted>" else "null"})"
}

data class SalaryStepPoint(
    val effectiveDate: String,
    val monthlySatang: Long,
) {
    override fun toString(): String =
        "SalaryStepPoint(effectiveDate=$effectiveDate, monthlySatang=<redacted>)"
}

/**
 * Parses a baht string strictly into positive integer satang (`1..=CAREER_MAX_AMOUNT_SATANG`).
 * Never uses floating point arithmetic. Returns null for empty, zero, negative, non-numeric,
 * more than 2 decimals, or values exceeding [CAREER_MAX_AMOUNT_SATANG].
 */
fun parseCareerBahtToSatang(raw: String): Long? {
    val satang = parseBahtToSatang(raw) ?: return null
    if (satang !in 1L..CAREER_MAX_AMOUNT_SATANG) return null
    return satang
}

/** Formats positive integer satang as an editable baht input string without floating point math. */
fun formatSatangForInput(satang: Long): String {
    if (satang <= 0L) return ""
    val baht = satang / 100L
    val rem = satang % 100L
    return if (rem == 0L) {
        baht.toString()
    } else {
        "$baht.${rem.toString().padStart(2, '0')}"
    }
}

/** Formats integer satang as a compact axis label (e.g. `฿40k`, `฿1.2M`) without floating point math. */
fun formatCompactBaht(satang: Long): String {
    val baht = satang / 100L
    return when {
        baht >= 1_000_000L -> {
            val whole = baht / 1_000_000L
            val tenth = (baht % 1_000_000L) / 100_000L
            if (tenth == 0L) "฿${whole}M" else "฿$whole.${tenth}M"
        }
        baht >= 1_000L -> {
            val k = baht / 1_000L
            "฿${k}k"
        }
        else -> "฿$baht"
    }
}

fun formatCareerDuration(months: Long): String {
    if (months <= 0L) return "< 1 mo"
    val years = months / 12L
    val rem = months % 12L
    return when {
        years > 0L && rem > 0L -> "$years yr $rem mo"
        years > 0L -> "$years yr"
        else -> "$rem mo"
    }
}

fun formatCareerDateRange(startDate: String, endDate: String?, today: LocalDate? = null): String {
    val start = parseIsoDateOrNull(startDate)
    val startLabel = start?.format(MonthYearFormatter) ?: startDate
    val endTrimmed = endDate?.trim()?.takeIf { it.isNotEmpty() }
    val endParsed = parseIsoDateOrNull(endTrimmed)
    val endLabel = when {
        endTrimmed == null -> "Present"
        today != null && endParsed != null && !endParsed.isBefore(today) -> "Present"
        else -> endParsed?.format(MonthYearFormatter) ?: endTrimmed
    }
    return "$startLabel – $endLabel"
}

/** True when the role is current on [today]: no last day, or its last day is today or later. */
fun isCareerRoleCurrent(role: CareerRoleDto, today: LocalDate): Boolean {
    val raw = role.endDate?.trim()
    if (raw.isNullOrEmpty()) return true
    val end = parseIsoDateOrNull(raw) ?: return false
    return !end.isBefore(today)
}

/** First current role (same rule as the server), or null when none is current. */
fun findCurrentCareerRole(roles: List<CareerRoleDto>, today: LocalDate): CareerRoleDto? =
    roles.firstOrNull { isCareerRoleCurrent(it, today) }

/** "Expected last day 8 Dec 2027" for a current role with a future last day; null otherwise. */
fun formatExpectedLastDay(role: CareerRoleDto, today: LocalDate): String? {
    if (!isCareerRoleCurrent(role, today)) return null
    val end = parseIsoDateOrNull(role.endDate) ?: return null
    if (end.isBefore(today)) return null
    return "Expected last day ${formatDisplayDate(end)}"
}

/** Lists a future pay as "From 8 Feb 2027"; past or current pay uses its date. */
fun formatCareerPayDate(effectiveDate: String, today: LocalDate): String {
    val parsed = parseIsoDateOrNull(effectiveDate)
    val display = parsed?.let(::formatDisplayDate) ?: effectiveDate
    return if (parsed != null && parsed.isAfter(today)) "From $display" else display
}

/**
 * Default date for the pay sheet: an existing entry keeps its date; a role with no pay yet
 * defaults to its start date; otherwise today. Never later than the role's last day.
 */
fun defaultCareerPayEffectiveDate(
    existing: CareerPayDto?,
    roleStartDate: String?,
    roleEndDate: String?,
    roleHasPay: Boolean,
    today: LocalDate,
): String {
    val existingDate = existing?.effectiveDate?.trim()?.takeIf { it.isNotEmpty() }
    if (existingDate != null) return existingDate
    val start = parseIsoDateOrNull(roleStartDate)
    val candidate = if (!roleHasPay && start != null) start else today
    val end = parseIsoDateOrNull(roleEndDate)
    val bounded = if (end != null && candidate.isAfter(end)) end else candidate
    return bounded.toString()
}

fun formatChangePercent(changePercent: Long): String = when {
    changePercent > 0L -> "+$changePercent%"
    else -> "$changePercent%"
}

/** Collects pay entries across all roles sorted oldest-first by effective date for step plotting. */
fun buildSalaryStepPoints(roles: List<CareerRoleDto>): List<SalaryStepPoint> =
    roles
        .flatMap { it.pay }
        .filter { it.monthlySatang > 0L && it.effectiveDate.isNotBlank() }
        .sortedWith(compareBy<CareerPayDto> { it.effectiveDate }.thenBy { it.id })
        .map { SalaryStepPoint(effectiveDate = it.effectiveDate, monthlySatang = it.monthlySatang) }

fun careerErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isNotFound -> CAREER_SERVER_MISSING_MESSAGE
        err.isAuthError -> "Check token money access in Settings."
        err.code == 400 -> "Check the details and try again."
        err.code >= 500 -> "Server had a problem. Try again."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Can't reach server."
    else -> "Could not load career."
}
