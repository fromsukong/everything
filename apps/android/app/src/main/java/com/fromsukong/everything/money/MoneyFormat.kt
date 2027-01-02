package com.fromsukong.everything.money

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.domain.SpaceSelection
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val MonthLabelFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
private val ShortMonthFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)
private val ShortDateFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val IntFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

data class TodayMoneyDisplay(
    val primary: String,
    val subtitle: String?,
    val isOverBudget: Boolean,
)

fun formatBaht(satang: Long, showPlus: Boolean = false): String {
    val neg = satang < 0
    val mag = abs(satang)
    val baht = mag / 100L
    val rem = mag % 100L
    val number = if (rem == 0L) {
        IntFormatter.format(baht)
    } else {
        "${IntFormatter.format(baht)}.${rem.toString().padStart(2, '0')}"
    }
    val prefix = when {
        neg -> "-"
        showPlus && satang > 0 -> "+"
        else -> ""
    }
    return "${prefix}฿$number"
}

fun currentMonthKey(today: LocalDate): String =
    YearMonth.from(today).toString()

fun shiftMonthKey(monthKey: String, delta: Long): String {
    val ym = runCatching { YearMonth.parse(monthKey.trim()) }.getOrNull() ?: return monthKey
    return ym.plusMonths(delta).toString()
}

fun formatMonthLabel(monthKey: String): String {
    val ym = runCatching { YearMonth.parse(monthKey.trim()) }.getOrNull() ?: return monthKey
    return ym.format(MonthLabelFormatter)
}

fun formatShortMonth(monthKey: String): String {
    val ym = runCatching { YearMonth.parse(monthKey.trim()) }.getOrNull() ?: return monthKey
    return ym.format(ShortMonthFormatter)
}

fun formatStatementDate(isoDate: String): String {
    val d = runCatching { LocalDate.parse(isoDate.trim().take(10)) }.getOrNull() ?: return isoDate
    return d.format(ShortDateFormatter)
}

fun formatTxDateShort(occurredAt: String): String {
    val instant = runCatching { Instant.parse(occurredAt.trim()) }.getOrNull()
    if (instant != null) {
        return instant.atZone(BangkokZone).toLocalDate().format(ShortDateFormatter)
    }
    val date = runCatching { LocalDate.parse(occurredAt.trim().take(10)) }.getOrNull()
    return date?.format(ShortDateFormatter) ?: occurredAt.take(10)
}

fun parseBahtToSatang(raw: String): Long? {
    val cleaned = raw.trim().replace(",", "").replace("฿", "").trim()
    if (cleaned.isEmpty()) return null
    if (cleaned.startsWith("-")) return null
    val parts = cleaned.split('.')
    if (parts.size > 2) return null
    val intPart = parts[0].ifEmpty { "0" }
    if (!intPart.all { it.isDigit() }) return null
    val baht = intPart.toLongOrNull() ?: return null
    val satangFrac = if (parts.size == 2) {
        val frac = parts[1]
        if (frac.isEmpty() || frac.length > 2 || !frac.all { it.isDigit() }) return null
        if (frac.length == 1) frac.toLong() * 10L else frac.toLong()
    } else {
        0L
    }
    return try {
        Math.addExact(Math.multiplyExact(baht, 100L), satangFrac)
    } catch (_: ArithmeticException) {
        null
    }
}

fun spaceToMoneyParam(space: SpaceSelection): String = when (space) {
    SpaceSelection.Personal -> "personal"
    SpaceSelection.All -> "all"
    is SpaceSelection.Project -> space.projectId
}

fun treatmentLabel(treatment: String): String = when (treatment) {
    "spend" -> "Spending"
    "debt" -> "Paying off debt"
    "not_spending" -> "Not spending"
    "income" -> "Income"
    else -> treatment
}

fun moneyErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isAuthError -> "Server token needs money access. Check Settings."
        err.isNotFound -> "Transaction was not found on the server."
        err.code == 400 -> "Could not save those changes. Check the values and try again."
        err.code >= 500 -> "Server had a problem. Try again in a moment."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Couldn't reach the server. Check your connection and try again."
    else -> "Something went wrong. Please try again."
}

fun hasMoneyActivity(month: MoneyMonthDto?): Boolean {
    if (month == null) return false
    return month.budgetSatang != null ||
        month.spentSatang != 0L ||
        month.incomeSatang != 0L ||
        month.debtPaidSatang != 0L ||
        month.ownTransferSatang != 0L ||
        month.transactions.isNotEmpty() ||
        month.statementThrough != null
}

fun formatTodayMoneySummary(month: MoneyMonthDto?): TodayMoneyDisplay? {
    if (month == null || !hasMoneyActivity(month)) return null
    val subtitle = month.statementThrough?.takeIf { it.isNotBlank() }?.let {
        "statement to ${formatStatementDate(it)}"
    }
    val budget = month.budgetSatang
    val left = month.leftSatang
    return if (budget != null && left != null) {
        val isOver = left < 0L
        val primary = if (isOver) "${formatBaht(abs(left))} over" else "${formatBaht(left)} left"
        TodayMoneyDisplay(primary = primary, subtitle = subtitle, isOverBudget = isOver)
    } else {
        TodayMoneyDisplay(primary = "${formatBaht(month.spentSatang)} spent", subtitle = subtitle, isOverBudget = false)
    }
}
