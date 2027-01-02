package com.fromsukong.everything.places

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

private val BangCoordsRegex = Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)""")
private val AtCoordsRegex = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
private val PairRegex = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)(?:\s|$|,)""")
private val GeoUriRegex = Regex("""^geo:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)(?:[;?].*)?$""", RegexOption.IGNORE_CASE)

private val CoordQueryKeys = setOf("q", "ll", "query", "center", "destination")

/**
 * Returns true if [raw] looks like a Google Maps short link (`maps.app.goo.gl`, `goo.gl/maps`).
 * Short links are never fetched or expanded over the network.
 */
fun isGoogleMapsShortLink(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
    val path = uri.rawPath.orEmpty().lowercase(Locale.US)
    return host == "maps.app.goo.gl" ||
        (host == "goo.gl" && path.startsWith("/maps")) ||
        host.endsWith(".goo.gl") && path.startsWith("/maps")
}

/** Parses coordinates from a `geo:lat,lng` URI. */
fun parseGeoUriCoordinates(raw: String): Pair<Double, Double>? {
    val match = GeoUriRegex.matchEntire(raw.trim()) ?: return null
    val lat = match.groupValues[1].toDoubleOrNull() ?: return null
    val lng = match.groupValues[2].toDoubleOrNull() ?: return null
    return if (isValidLatLng(lat, lng)) lat to lng else null
}

/**
 * Extracts `(lat, lng)` from a full Google Maps URL (or `geo:` URI) without performing any
 * network request. Prefers `!3d!4d` (actual pin location) over `@lat,lng` (viewport center),
 * then falls back to query parameters (`q`, `ll`, `query`, `center`, `destination`).
 * Returns `null` for short links or unrecognized URLs.
 */
fun parseGoogleMapsCoordinates(raw: String): Pair<Double, Double>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null

    if (trimmed.startsWith("geo:", ignoreCase = true)) {
        return parseGeoUriCoordinates(trimmed)
    }
    if (isGoogleMapsShortLink(trimmed)) {
        return null
    }

    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return null
    val path = uri.rawPath.orEmpty()
    if (!isGoogleMapsHostAndPath(host, path)) return null

    val decoded = runCatching {
        URLDecoder.decode(trimmed, StandardCharsets.UTF_8.name())
    }.getOrDefault(trimmed)

    // 1. Prefer !3d<lat>!4d<lng> (pinned place marker coordinates).
    BangCoordsRegex.findAll(decoded).lastOrNull()?.let { match ->
        val lat = match.groupValues[1].toDoubleOrNull()
        val lng = match.groupValues[2].toDoubleOrNull()
        if (isValidLatLng(lat, lng)) return lat!! to lng!!
    }

    // 2. Fallback to @<lat>,<lng> (viewport center).
    AtCoordsRegex.find(decoded)?.let { match ->
        val lat = match.groupValues[1].toDoubleOrNull()
        val lng = match.groupValues[2].toDoubleOrNull()
        if (isValidLatLng(lat, lng)) return lat!! to lng!!
    }

    // 3. Fallback to query parameters such as ?q=lat,lng or ?ll=lat,lng or ?query=lat,lng.
    val rawQuery = uri.rawQuery ?: return null
    for (part in rawQuery.split('&')) {
        val eqIdx = part.indexOf('=')
        if (eqIdx <= 0) continue
        val key = part.substring(0, eqIdx).lowercase(Locale.US)
        if (key !in CoordQueryKeys) continue
        val rawVal = part.substring(eqIdx + 1)
        val decodedVal = runCatching {
            URLDecoder.decode(rawVal, StandardCharsets.UTF_8.name())
        }.getOrDefault(rawVal)
        val pairMatch = PairRegex.find(decodedVal) ?: continue
        val lat = pairMatch.groupValues[1].toDoubleOrNull()
        val lng = pairMatch.groupValues[2].toDoubleOrNull()
        if (isValidLatLng(lat, lng)) return lat!! to lng!!
    }
    return null
}

private val GoogleDomainRegex = Regex("""^(?:[a-z0-9-]+\.)*google\.[a-z]{2,3}(?:\.[a-z]{2})?$""")

private fun isGoogleMapsHostAndPath(host: String, path: String): Boolean {
    if (!GoogleDomainRegex.matches(host)) return false
    if (host.startsWith("maps.google.")) return true
    val lowerPath = path.lowercase(Locale.US)
    return lowerPath == "/maps" || lowerPath.startsWith("/maps/")
}
