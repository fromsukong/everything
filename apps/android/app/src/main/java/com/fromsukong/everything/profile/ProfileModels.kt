package com.fromsukong.everything.profile

import com.fromsukong.everything.data.HttpStatusException
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.Serializable

private val ShortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val ShortDateYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

@Serializable
data class DateSpanDto(
    val start: String = "",
    val end: String = "",
)

@Serializable
data class QuarterPeriodDto(
    val number: Int = 1,
    val start: String = "",
    val end: String = "",
)

@Serializable
data class UpcomingQuarterDto(
    val age: Int = 0,
    val number: Int = 1,
    val start: String = "",
    val end: String = "",
)

@Serializable
data class LifePeriodsDto(
    val age: Int = 0,
    val year: DateSpanDto = DateSpanDto(),
    val current: QuarterPeriodDto = QuarterPeriodDto(),
    val upcoming: List<UpcomingQuarterDto> = emptyList(),
)

@Serializable
data class ProfileViewDto(
    val birthDate: String? = null,
    val periods: LifePeriodsDto? = null,
) {
    override fun toString(): String =
        "ProfileViewDto(birthDate=${if (birthDate != null) "<redacted>" else "null"}, periods=$periods)"
}

@Serializable
data class PutProfileRequest(
    val birthDate: String?,
) {
    override fun toString(): String =
        "PutProfileRequest(birthDate=${if (birthDate != null) "<redacted>" else "null"})"
}

data class ProfileSummaryDisplay(
    val headline: String,
    val quarterRange: String,
    val daysLeftLabel: String,
)

fun formatProfileSummary(
    periods: LifePeriodsDto,
    today: LocalDate,
): ProfileSummaryDisplay {
    val start = runCatching { LocalDate.parse(periods.current.start.trim().take(10)) }.getOrNull()
    val end = runCatching { LocalDate.parse(periods.current.end.trim().take(10)) }.getOrNull()
    val range = when {
        start != null && end != null && start.year == end.year ->
            "${start.format(ShortDateFormatter)} – ${end.format(ShortDateYearFormatter)}"
        start != null && end != null ->
            "${start.format(ShortDateYearFormatter)} – ${end.format(ShortDateYearFormatter)}"
        else -> "${periods.current.start} – ${periods.current.end}".trim(' ', '–')
    }
    val daysLeftLabel = if (end != null) {
        val diff = ChronoUnit.DAYS.between(today, end).coerceAtLeast(0L)
        when (diff) {
            0L -> "Last day"
            1L -> "1 day left"
            else -> "$diff days left"
        }
    } else {
        ""
    }
    return ProfileSummaryDisplay(
        headline = "Age ${periods.age} · Q${periods.current.number}",
        quarterRange = range,
        daysLeftLabel = daysLeftLabel,
    )
}

const val PROFILE_SERVER_MISSING_MESSAGE = "Update the server to use profile."

fun profileErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isNotFound -> PROFILE_SERVER_MISSING_MESSAGE
        err.isAuthError -> "Check server token access for profile."
        err.code == 400 -> "Check the birth date and try again."
        err.code >= 500 -> "Server had a problem. Try again."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Can't reach server."
    else -> "Could not load profile."
}
