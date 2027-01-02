package com.fromsukong.everything.profile

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.TriState
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val PROFILE_MAX_NAME_CHARS = 120
const val PROFILE_MAX_PHONE_CHARS = 40
const val PROFILE_MAX_EMAIL_CHARS = 200
const val PROFILE_MAX_LOCATION_CHARS = 200
const val PROFILE_MAX_PURPOSE_CHARS = 500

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
    val name: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val location: String? = null,
    val purpose: String? = null,
    val hasPhoto: Boolean = false,
    val photoUpdatedAt: String? = null,
) {
    fun hasAnyDetail(): Boolean =
        !name.isNullOrBlank() ||
            !phone.isNullOrBlank() ||
            !email.isNullOrBlank() ||
            !location.isNullOrBlank() ||
            !purpose.isNullOrBlank() ||
            !birthDate.isNullOrBlank() ||
            periods != null ||
            hasPhoto

    override fun toString(): String =
        "ProfileViewDto(" +
            "birthDate=${redactedOrNull(birthDate)}, " +
            "periods=$periods, " +
            "name=${redactedOrNull(name)}, " +
            "phone=${redactedOrNull(phone)}, " +
            "email=${redactedOrNull(email)}, " +
            "location=${redactedOrNull(location)}, " +
            "purpose=${redactedOrNull(purpose)}, " +
            "hasPhoto=$hasPhoto, " +
            "photoUpdatedAt=${photoUpdatedAt ?: "null"})"
}

@Serializable
data class ProfilePhotoMetaDto(
    val mime: String = "",
    val updatedAt: String = "",
)

@Serializable
data class ProfilePhotoResponseDto(
    val photo: ProfilePhotoMetaDto = ProfilePhotoMetaDto(),
)

data class PutProfileRequest(
    val birthDate: TriState<String> = TriState.Absent,
    val name: TriState<String> = TriState.Absent,
    val phone: TriState<String> = TriState.Absent,
    val email: TriState<String> = TriState.Absent,
    val location: TriState<String> = TriState.Absent,
    val purpose: TriState<String> = TriState.Absent,
) {
    fun isEmpty(): Boolean =
        birthDate is TriState.Absent &&
            name is TriState.Absent &&
            phone is TriState.Absent &&
            email is TriState.Absent &&
            location is TriState.Absent &&
            purpose is TriState.Absent

    fun toJsonObject(): JsonObject = buildJsonObject {
        putTriStateString("birthDate", birthDate)
        putTriStateString("name", name)
        putTriStateString("phone", phone)
        putTriStateString("email", email)
        putTriStateString("location", location)
        putTriStateString("purpose", purpose)
    }

    override fun toString(): String =
        "PutProfileRequest(" +
            "birthDate=${describeTriState(birthDate)}, " +
            "name=${describeTriState(name)}, " +
            "phone=${describeTriState(phone)}, " +
            "email=${describeTriState(email)}, " +
            "location=${describeTriState(location)}, " +
            "purpose=${describeTriState(purpose)})"
}

data class ProfileDraft(
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val location: String = "",
    val birthDate: String = "",
) {
    override fun toString(): String = "ProfileDraft(<redacted>)"
}

/** Builds a minimal tri-state patch comparing [draft] against [existing] profile fields. */
fun buildProfilePatch(
    existing: ProfileViewDto?,
    draft: ProfileDraft,
): PutProfileRequest = PutProfileRequest(
    birthDate = diffStringField(existing?.birthDate, draft.birthDate),
    name = diffStringField(existing?.name, draft.name),
    phone = diffStringField(existing?.phone, draft.phone),
    email = diffStringField(existing?.email, draft.email),
    location = diffStringField(existing?.location, draft.location),
)

private fun diffStringField(oldRaw: String?, newRaw: String): TriState<String> {
    val oldVal = oldRaw?.trim()?.takeIf { it.isNotEmpty() }
    val newVal = newRaw.trim().takeIf { it.isNotEmpty() }
    return when {
        oldVal == newVal -> TriState.Absent
        newVal == null -> TriState.Clear
        else -> TriState.Value(newVal)
    }
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putTriStateString(
    key: String,
    field: TriState<String>,
) {
    when (field) {
        TriState.Absent -> Unit
        TriState.Clear -> put(key, "")
        is TriState.Value -> put(key, field.value.replace("\r\n", "\n").trim())
    }
}

fun buildPurposePatch(existing: ProfileViewDto?, newPurpose: String): PutProfileRequest {
    val oldVal = existing?.purpose?.replace("\r\n", "\n")?.trim()?.takeIf { it.isNotEmpty() }
    val newVal = newPurpose.replace("\r\n", "\n").trim().takeIf { it.isNotEmpty() }
    val field = when {
        oldVal == newVal -> TriState.Absent
        newVal == null -> TriState.Clear
        else -> TriState.Value(newVal)
    }
    return PutProfileRequest(purpose = field)
}

private fun redactedOrNull(value: String?): String =
    if (value != null) "<redacted>" else "null"

private fun describeTriState(field: TriState<String>): String = when (field) {
    TriState.Absent -> "absent"
    TriState.Clear -> "clear"
    is TriState.Value -> "<redacted>"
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
        err.code == 400 -> "Check your details and try again."
        err.code >= 500 -> "Server had a problem. Try again."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Can't reach server."
    else -> "Could not load profile."
}
