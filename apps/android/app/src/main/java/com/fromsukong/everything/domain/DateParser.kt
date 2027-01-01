package com.fromsukong.everything.domain

import java.time.DayOfWeek
import java.time.LocalDate

data class ParsedDateMatch(
    val date: LocalDate,
    val startIndex: Int,
    val endIndexExclusive: Int,
    val matchedText: String,
)

data class ParsedQuickCapture(
    val cleanTitle: String,
    val dueDate: LocalDate?,
    val match: ParsedDateMatch?,
)

private val EnglishDayRegex = Regex(
    pattern = """(?<![A-Za-z])(today|tomorrow|monday|mon|tuesday|tue|tues|wednesday|wed|thursday|thu|thur|thurs|friday|fri|saturday|sat|sunday|sun)(?![A-Za-z])""",
    option = RegexOption.IGNORE_CASE,
)

private val ThaiDayTokens: List<Pair<String, Int>> = listOf(
    "พรุ่งนี้" to 1,
    "วันนี้" to 0,
)

/**
 * Pure parser for quick capture due dates relative to `today` (in Asia/Bangkok).
 * Supports English `today`, `tomorrow`, `mon..sun` (plus full weekday names),
 * and Thai `วันนี้`, `พรุ่งนี้`.
 *
 * When a weekday matches `today`'s day of week, the next occurrence (+7 days) is chosen.
 */
fun parseQuickCaptureDate(rawInput: String, today: LocalDate): ParsedQuickCapture {
    val match = findDateToken(rawInput, today)
    if (match == null) {
        return ParsedQuickCapture(
            cleanTitle = rawInput.trim(),
            dueDate = null,
            match = null,
        )
    }

    val before = rawInput.substring(0, match.startIndex)
    val after = rawInput.substring(match.endIndexExclusive)
    val stripped = "$before $after".replace(Regex("""\s{2,}"""), " ").trim()
    val cleanTitle = stripped.ifEmpty { rawInput.trim() }

    return ParsedQuickCapture(
        cleanTitle = cleanTitle,
        dueDate = match.date,
        match = match,
    )
}

fun findDateToken(rawInput: String, today: LocalDate): ParsedDateMatch? {
    if (rawInput.isEmpty()) return null

    val englishMatch = EnglishDayRegex.find(rawInput)?.let { found ->
        val date = resolveEnglishToken(found.value.lowercase(), today) ?: return@let null
        ParsedDateMatch(
            date = date,
            startIndex = found.range.first,
            endIndexExclusive = found.range.last + 1,
            matchedText = found.value,
        )
    }

    val thaiMatch = ThaiDayTokens.mapNotNull { (token, offsetDays) ->
        val idx = rawInput.indexOf(token)
        if (idx < 0) null else ParsedDateMatch(
            date = today.plusDays(offsetDays.toLong()),
            startIndex = idx,
            endIndexExclusive = idx + token.length,
            matchedText = token,
        )
    }.minByOrNull { it.startIndex }

    return listOfNotNull(englishMatch, thaiMatch).minByOrNull { it.startIndex }
}

private fun resolveEnglishToken(token: String, today: LocalDate): LocalDate? = when (token) {
    "today" -> today
    "tomorrow" -> today.plusDays(1)
    "mon", "monday" -> nextWeekday(today, DayOfWeek.MONDAY)
    "tue", "tues", "tuesday" -> nextWeekday(today, DayOfWeek.TUESDAY)
    "wed", "wednesday" -> nextWeekday(today, DayOfWeek.WEDNESDAY)
    "thu", "thur", "thurs", "thursday" -> nextWeekday(today, DayOfWeek.THURSDAY)
    "fri", "friday" -> nextWeekday(today, DayOfWeek.FRIDAY)
    "sat", "saturday" -> nextWeekday(today, DayOfWeek.SATURDAY)
    "sun", "sunday" -> nextWeekday(today, DayOfWeek.SUNDAY)
    else -> null
}

private fun nextWeekday(today: LocalDate, target: DayOfWeek): LocalDate {
    val diff = (target.value - today.dayOfWeek.value + 7) % 7
    val daysAhead = if (diff == 0) 7L else diff.toLong()
    return today.plusDays(daysAhead)
}
