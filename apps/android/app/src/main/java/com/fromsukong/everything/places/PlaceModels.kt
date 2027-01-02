package com.fromsukong.everything.places

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.TriState
import java.io.IOException
import java.net.URI
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val PLACE_MAX_NAME_CHARS = 120
const val PLACE_MAX_MAPS_URL_CHARS = 2000
const val PLACE_MAX_NOTE_CHARS = 2000
const val PLACE_MAX_RESIDENTS = 30

@Serializable
data class PlaceResidentDto(
    val contactId: String,
    val name: String,
) {
    override fun toString(): String =
        "PlaceResidentDto(contactId=$contactId, name=<redacted>)"
}

@Serializable
data class PlaceDto(
    val id: String,
    val name: String,
    val mapsUrl: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val note: String? = null,
    val residents: List<PlaceResidentDto> = emptyList(),
) {
    val hasCoordinates: Boolean
        get() = isValidLatLng(lat, lng)

    val formattedCoordinates: String?
        get() = formatCoordinates(lat, lng)

    override fun toString(): String =
        "PlaceDto(" +
            "id=$id, " +
            "name=<redacted>, " +
            "mapsUrl=${if (mapsUrl != null) "<redacted>" else "null"}, " +
            "lat=${if (lat != null) "<redacted>" else "null"}, " +
            "lng=${if (lng != null) "<redacted>" else "null"}, " +
            "note=${if (note != null) "<redacted>" else "null"}, " +
            "residentsCount=${residents.size})"
}

@Serializable
data class PlacesListResponseDto(
    val places: List<PlaceDto> = emptyList(),
)

@Serializable
data class PlaceResponseDto(
    val place: PlaceDto,
)

data class PutPlaceRequest(
    val name: String,
    val mapsUrl: TriState<String> = TriState.Absent,
    val lat: TriState<Double> = TriState.Absent,
    val lng: TriState<Double> = TriState.Absent,
    val note: TriState<String> = TriState.Absent,
    val contactIds: TriState<List<String>> = TriState.Absent,
) {
    fun toJsonObject(): JsonObject = buildJsonObject {
        put("name", name.trim())
        when (mapsUrl) {
            TriState.Absent -> Unit
            TriState.Clear -> put("mapsUrl", "")
            is TriState.Value -> put("mapsUrl", mapsUrl.value.trim())
        }
        when (lat) {
            TriState.Absent -> Unit
            TriState.Clear -> put("lat", JsonNull)
            is TriState.Value -> put("lat", lat.value)
        }
        when (lng) {
            TriState.Absent -> Unit
            TriState.Clear -> put("lng", JsonNull)
            is TriState.Value -> put("lng", lng.value)
        }
        when (note) {
            TriState.Absent -> Unit
            TriState.Clear -> put("note", "")
            is TriState.Value -> put("note", note.value.trim())
        }
        when (contactIds) {
            TriState.Absent -> Unit
            TriState.Clear -> put("contactIds", JsonNull)
            is TriState.Value -> put(
                "contactIds",
                JsonArray(contactIds.value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map(::JsonPrimitive)),
            )
        }
    }

    override fun toString(): String =
        "PutPlaceRequest(" +
            "name=<redacted>, " +
            "mapsUrl=${describeTriState(mapsUrl)}, " +
            "lat=${describeTriState(lat)}, " +
            "lng=${describeTriState(lng)}, " +
            "note=${describeTriState(note)}, " +
            "contactIds=${when (contactIds) {
                TriState.Absent -> "absent"
                TriState.Clear -> "clear"
                is TriState.Value -> "count=${contactIds.value.size}"
            }})"
}

private fun describeTriState(field: TriState<*>): String = when (field) {
    TriState.Absent -> "absent"
    TriState.Clear -> "clear"
    is TriState.Value -> "<redacted>"
}

fun isValidLatLng(lat: Double?, lng: Double?): Boolean =
    lat != null && lng != null &&
        lat.isFinite() && lng.isFinite() &&
        lat in -90.0..90.0 && lng in -180.0..180.0

/** Formats coordinates as `"13.756331, 100.501765"` with `Locale.US` decimal point. */
fun formatCoordinates(lat: Double?, lng: Double?): String? {
    if (!isValidLatLng(lat, lng)) return null
    return "${formatCoordNumber(lat!!)}, ${formatCoordNumber(lng!!)}"
}

private fun formatCoordNumber(value: Double): String {
    val raw = String.format(Locale.US, "%.6f", value)
    return raw.trimEnd('0').trimEnd('.').ifEmpty { "0" }
}

private val CoordPairRegex = Regex("""^\(?\s*(-?\d+(?:\.\d+)?)\s*[, ]\s*(-?\d+(?:\.\d+)?)\s*\)?$""")

/** Parses a `"lat, lng"` string (optionally parenthesized) into validated coordinates. */
fun parseCoordinatesInput(raw: String): Pair<Double, Double>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val match = CoordPairRegex.matchEntire(trimmed) ?: return null
    val lat = match.groupValues[1].toDoubleOrNull() ?: return null
    val lng = match.groupValues[2].toDoubleOrNull() ?: return null
    if (!isValidLatLng(lat, lng)) return null
    return lat to lng
}

/**
 * Validates that a candidate URL uses `http://` or `https://` with a non-empty host
 * (or `geo:` for open actions), and rejects control characters and whitespace.
 */
fun isAllowedHttpUrl(raw: String?): Boolean {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty() || s.length > PLACE_MAX_MAPS_URL_CHARS) return false
    if (s.any { it.isISOControl() || it.isWhitespace() }) return false
    val lower = s.lowercase(Locale.US)
    if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
    return runCatching {
        val uri = URI(s)
        !uri.host.isNullOrBlank()
    }.getOrDefault(false)
}

/**
 * Returns a safe URI string for `ACTION_VIEW` strictly limited to `http`, `https`, or `geo`.
 * Never returns `javascript:`, `intent:`, `file:`, `content:`, or malformed URIs.
 */
fun safeMapOpenUri(mapsUrl: String?, lat: Double?, lng: Double?): String? {
    val candidate = mapsUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (candidate != null && !candidate.any { it.isISOControl() || it.isWhitespace() }) {
        val lower = candidate.lowercase(Locale.US)
        when {
            lower.startsWith("https://") || lower.startsWith("http://") -> {
                if (isAllowedHttpUrl(candidate)) return candidate
            }
            lower.startsWith("geo:") -> {
                val parsed = parseGeoUriCoordinates(candidate)
                if (parsed != null) return candidate
            }
        }
    }
    if (isValidLatLng(lat, lng)) {
        val latStr = formatCoordNumber(lat!!)
        val lngStr = formatCoordNumber(lng!!)
        return "geo:$latStr,$lngStr?q=$latStr,$lngStr"
    }
    return null
}

fun placeErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isNotFound -> "Update the server to use places."
        err.isAuthError -> "Check server token access for places."
        err.code == 400 -> "Check the place details and try again."
        err.code >= 500 -> "Server had a problem. Try again."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Can't reach server."
    else -> "Could not load places."
}
