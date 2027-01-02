package com.fromsukong.everything.money

import com.fromsukong.everything.data.BlockPersonDto
import java.time.LocalDate
import java.time.Year
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

val relationshipPresets: List<String> = listOf("Friend", "Family", "Partner", "Work")

private val BirthdayShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val BirthdayWithYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
private val IsoDatePattern = Regex("""^\d{4}-\d{2}-\d{2}$""")
private val MonthDayPattern = Regex("""^\d{2}-\d{2}$""")

/** Up to two uppercase initials from the first words of [name]; blank names show "?". */
fun contactInitials(name: String): String {
    val words = name.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    return words.take(2).map { it.first().uppercaseChar() }.joinToString("")
}

private fun parseLocalDay(raw: String?): LocalDate? {
    val trimmed = raw?.trim()?.takeIf { it.length >= 10 } ?: return null
    return runCatching { LocalDate.parse(trimmed.take(10)) }.getOrNull()
}

private fun daysSince(raw: String?, today: LocalDate): Long? {
    val met = parseLocalDay(raw) ?: return null
    return ChronoUnit.DAYS.between(met, today)
}

/** List-row phrase: "Not met yet" / "Met today" / "Met yesterday" / "Met 3 days ago". */
fun formatLastMetLabel(lastMetOn: String?, today: LocalDate): String {
    val days = daysSince(lastMetOn, today) ?: return "Not met yet"
    return when {
        days <= 0L -> "Met today"
        days == 1L -> "Met yesterday"
        else -> "Met $days days ago"
    }
}

/** Contact-page figure value: "Not yet" / "Today" / "Yesterday" / "3 days ago". */
fun formatLastMetFigure(lastMetOn: String?, today: LocalDate): String {
    val days = daysSince(lastMetOn, today) ?: return "Not yet"
    return when {
        days <= 0L -> "Today"
        days == 1L -> "Yesterday"
        else -> "$days days ago"
    }
}

/** Formats minutes together as a compact value such as "0m", "45m", "1h", "6h 30m". */
fun formatTogetherMinutes(minutes: Long?): String? {
    if (minutes == null || minutes < 0L) return null
    if (minutes < 60L) return "${minutes}m"
    val hours = minutes / 60L
    val rem = minutes % 60L
    return if (rem == 0L) "${hours}h" else "${hours}h ${rem}m"
}

data class ParsedContactBirthday(
    val month: Int,
    val day: Int,
    val year: Int?,
)

/** Parses a birthday stored as `YYYY-MM-DD` or `MM-DD`; returns null when invalid. */
fun parseContactBirthday(raw: String?): ParsedContactBirthday? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (IsoDatePattern.matches(trimmed)) {
        val date = runCatching { LocalDate.parse(trimmed) }.getOrNull() ?: return null
        return ParsedContactBirthday(date.monthValue, date.dayOfMonth, date.year)
    }
    if (MonthDayPattern.matches(trimmed)) {
        val month = trimmed.substring(0, 2).toIntOrNull() ?: return null
        val day = trimmed.substring(3, 5).toIntOrNull() ?: return null
        if (month !in 1..12) return null
        // Use a leap year so Feb 29 is accepted; callers resolve the actual year separately.
        val probe = runCatching { LocalDate.of(2000, month, day) }.getOrNull() ?: return null
        return ParsedContactBirthday(probe.monthValue, probe.dayOfMonth, null)
    }
    return null
}

/** Resolves month/day to a real date in [year]; Feb 29 falls on Mar 1 in non-leap years. */
fun resolveBirthdayForYear(month: Int, day: Int, year: Int): LocalDate =
    if (month == 2 && day == 29 && !Year.isLeap(year.toLong())) {
        LocalDate.of(year, 3, 1)
    } else {
        LocalDate.of(year, month, day)
    }

/** Display value: "12 Mar" or "12 Mar 1990". */
fun formatBirthdayDisplay(raw: String?): String? {
    val parsed = parseContactBirthday(raw) ?: return null
    val date = resolveBirthdayForYear(parsed.month, parsed.day, parsed.year ?: 2000)
    return date.format(if (parsed.year != null) BirthdayWithYearFormatter else BirthdayShortFormatter)
}

/** Countdown phrase when the next birthday is within 30 days, otherwise null. */
fun formatBirthdayCountdown(raw: String?, today: LocalDate): String? {
    val parsed = parseContactBirthday(raw) ?: return null
    var next = resolveBirthdayForYear(parsed.month, parsed.day, today.year)
    if (next.isBefore(today)) {
        next = resolveBirthdayForYear(parsed.month, parsed.day, today.year + 1)
    }
    val days = ChronoUnit.DAYS.between(today, next)
    if (days > 30L) return null
    return when (days) {
        0L -> "Birthday today"
        1L -> "Birthday tomorrow"
        else -> "Birthday in $days days"
    }
}

/** First names of block people joined by ", "; null when there is nobody with a name. */
fun formatBlockPeopleFirstNames(people: List<BlockPersonDto>): String? {
    val firstNames = people.mapNotNull { person ->
        person.name.trim().split(Regex("""\s+""")).firstOrNull()?.takeIf { it.isNotEmpty() }
    }
    return firstNames.takeIf { it.isNotEmpty() }?.joinToString(", ")
}

fun formatBlockPeopleLine(people: List<BlockPersonDto>): String? =
    formatBlockPeopleFirstNames(people)?.let { "with $it" }

fun formatContactHistoryDate(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    return formatStatementDate(trimmed)
}

fun formatContactHistorySource(source: String): String = when (source.trim().lowercase(Locale.US)) {
    "block" -> "Time block"
    "event" -> "Calendar"
    "log" -> "Meeting"
    else -> source.trim()
}

fun formatContactHistoryMeta(entry: ContactHistoryEntryDto): String = buildList {
    val date = formatContactHistoryDate(entry.date.ifBlank { entry.startIso })
    if (date.isNotBlank()) add(date)
    val source = formatContactHistorySource(entry.source)
    if (source.isNotBlank()) add(source)
    formatTogetherMinutes(entry.minutes)?.let(::add)
}.joinToString(" \u00B7 ")

fun formatContactHistoryTitle(entry: ContactHistoryEntryDto): String {
    val trimmed = entry.title.trim()
    if (trimmed.isNotEmpty()) return trimmed
    return formatContactHistorySource(entry.source).ifBlank { "Meeting" }
}
