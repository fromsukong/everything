package com.fromsukong.everything.career

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.money.parseBahtToSatang
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.Serializable

const val CAREER_MASKED_PAY = "฿••,•••"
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

fun formatCareerDateRange(startDate: String, endDate: String?): String {
    val start = runCatching { LocalDate.parse(startDate.trim().take(10)) }.getOrNull()
    val startLabel = start?.format(MonthYearFormatter) ?: startDate
    val endTrimmed = endDate?.trim()?.takeIf { it.isNotEmpty() }
    val endLabel = if (endTrimmed == null) {
        "Present"
    } else {
        runCatching { LocalDate.parse(endTrimmed.take(10)) }.getOrNull()?.format(MonthYearFormatter) ?: endTrimmed
    }
    return "$startLabel – $endLabel"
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
