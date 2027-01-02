package com.fromsukong.everything.para

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.runCatchingNonCancellation
import com.fromsukong.everything.domain.spaceColorArgbFor
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val PARA_IMAGE_MAX_EDGE_PX = 640
const val PARA_IMAGE_MAX_BYTES = 1_048_576
private const val PARA_IMAGE_JPEG_QUALITY = 85
private const val PARA_IMAGE_FALLBACK_QUALITY = 70

data class ParaColorSwatch(
    val name: String,
    val hex: String,
    val argb: Int,
)

/** Six owner-selectable PARA accent colors stored as strict `#RRGGBB`. */
val ParaColorSwatches: List<ParaColorSwatch> = listOf(
    ParaColorSwatch(name = "Blue", hex = "#1E44E8", argb = 0xFF1E44E8.toInt()),
    ParaColorSwatch(name = "Teal", hex = "#0F766E", argb = 0xFF0F766E.toInt()),
    ParaColorSwatch(name = "Violet", hex = "#6D28D9", argb = 0xFF6D28D9.toInt()),
    ParaColorSwatch(name = "Amber", hex = "#B45309", argb = 0xFFB45309.toInt()),
    ParaColorSwatch(name = "Green", hex = "#15803D", argb = 0xFF15803D.toInt()),
    ParaColorSwatch(name = "Rose", hex = "#BE123C", argb = 0xFFBE123C.toInt()),
)

/** Tri-state color update matching server semantics: absent keeps, null/"" clears, `#RRGGBB` sets. */
sealed interface ColorPatch {
    data object Keep : ColorPatch
    data object Clear : ColorPatch
    data class Set(val hex: String) : ColorPatch

    companion object {
        fun diff(initial: String?, current: String?): ColorPatch {
            val cleanInitial = normalizeHexColor(initial)
            val cleanCurrent = normalizeHexColor(current)
            return when {
                cleanInitial == cleanCurrent -> Keep
                cleanCurrent == null -> Clear
                else -> Set(cleanCurrent)
            }
        }
    }
}

fun normalizeHexColor(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.length != 7 || trimmed[0] != '#') return null
    for (i in 1..6) {
        val c = trimmed[i]
        val isHex = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
        if (!isHex) return null
    }
    return trimmed.uppercase()
}

fun parseParaColorOrNull(raw: String?): Int? {
    val normalized = normalizeHexColor(raw) ?: return null
    val rgb = normalized.substring(1).toIntOrNull(16) ?: return null
    return (0xFF shl 24) or rgb
}

fun paraAccentArgbFor(item: ParaItemDto): Int =
    parseParaColorOrNull(item.color) ?: spaceColorArgbFor(item.id)

data class ScaledSize(
    val width: Int,
    val height: Int,
)

/** Scales dimensions proportionally so neither edge exceeds [maxEdgePx]. Never upscales. */
fun computeScaledDimensions(
    width: Int,
    height: Int,
    maxEdgePx: Int = PARA_IMAGE_MAX_EDGE_PX,
): ScaledSize {
    if (width <= 0 || height <= 0 || maxEdgePx <= 0) return ScaledSize(1, 1)
    val longest = max(width, height)
    if (longest <= maxEdgePx) return ScaledSize(width, height)
    val scale = maxEdgePx.toFloat() / longest.toFloat()
    return ScaledSize(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1),
    )
}

fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int = PARA_IMAGE_MAX_EDGE_PX): Int {
    var sample = 1
    var w = width
    var h = height
    while (max(w, h) / 2 >= maxEdgePx) {
        w /= 2
        h /= 2
        sample *= 2
    }
    return sample
}

/** Applies EXIF orientation transform values as (rotationDegrees, flipHorizontal). */
fun exifOrientationTransform(orientation: Int): Pair<Float, Boolean> = when (orientation) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
    ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
    ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
    ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
    ExifInterface.ORIENTATION_TRANSVERSE -> 270f to true
    ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
    else -> 0f to false
}

/**
 * Decodes an image from [uri], applies EXIF rotation, downscales to at most [maxEdgePx] on its
 * longest edge, and encodes to JPEG bytes within the server's 1 MiB limit.
 * Never logs filenames, URIs, or content.
 */
suspend fun processParaImageUri(
    context: Context,
    uri: Uri,
    maxEdgePx: Int = PARA_IMAGE_MAX_EDGE_PX,
): Result<ByteArray> = withContext(Dispatchers.IO) {
    runCatchingNonCancellation {
        val resolver = context.contentResolver
        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: throw IllegalStateException("Could not read image")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalStateException("Could not decode image")
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: throw IllegalStateException("Could not decode image")

        val rotated = applyExifOrientation(decoded, orientation)
        if (rotated !== decoded) decoded.recycle()

        val target = computeScaledDimensions(rotated.width, rotated.height, maxEdgePx)
        val scaled = if (target.width != rotated.width || target.height != rotated.height) {
            Bitmap.createScaledBitmap(rotated, target.width, target.height, true).also {
                if (it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }

        try {
            val encoded = encodeJpeg(scaled, PARA_IMAGE_JPEG_QUALITY)
            if (encoded.size <= PARA_IMAGE_MAX_BYTES) {
                encoded
            } else {
                encodeJpeg(scaled, PARA_IMAGE_FALLBACK_QUALITY)
                    .also { if (it.size > PARA_IMAGE_MAX_BYTES) error("Image is too large") }
            }
        } finally {
            scaled.recycle()
        }
    }
}

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val (rotation, flipHorizontal) = exifOrientationTransform(orientation)
    if (rotation == 0f && !flipHorizontal) return bitmap
    val matrix = Matrix().apply {
        if (flipHorizontal) postScale(-1f, 1f)
        if (rotation != 0f) postRotate(rotation)
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "JPEG encode failed" }
    return out.toByteArray()
}
