package com.fromsukong.everything.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

const val PROFILE_PHOTO_MAX_DIMENSION = 640
const val PROFILE_PHOTO_JPEG_QUALITY = 85
const val PROFILE_PHOTO_MAX_BYTES = 1_048_576
private const val PROFILE_PHOTO_MAX_INPUT_BYTES = 25 * 1024 * 1024

/** Computes target dimensions fitting inside [maxDim] without upscaling smaller images. */
fun computeScaledDimensions(
    width: Int,
    height: Int,
    maxDim: Int = PROFILE_PHOTO_MAX_DIMENSION,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0 || maxDim <= 0) return width to height
    val longest = max(width, height)
    if (longest <= maxDim) return width to height
    val scale = maxDim.toFloat() / longest.toFloat()
    val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
    val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
    return scaledW to scaledH
}

/** Computes a power-of-two [BitmapFactory.Options.inSampleSize] to bound decoded memory. */
fun computeSampleSize(
    width: Int,
    height: Int,
    maxDim: Int = PROFILE_PHOTO_MAX_DIMENSION,
): Int {
    var sample = 1
    if (width <= 0 || height <= 0 || maxDim <= 0) return sample
    val target = maxDim * 2
    while (width / (sample * 2) >= target || height / (sample * 2) >= target) {
        sample *= 2
    }
    return sample
}

/** Maps an EXIF orientation tag to the transform matrix needed to display upright. */
fun exifOrientationMatrix(orientation: Int): Matrix = Matrix().apply {
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            postRotate(90f)
            postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            postRotate(-90f)
            postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        else -> Unit
    }
}

/**
 * Decodes an image from [rawBytes], applies EXIF rotation, downscales the longest edge to
 * [maxDim] px (without upscaling), and encodes as JPEG (quality ~85, stepped down if needed
 * to stay under [maxBytes]). Re-encoding as JPEG also strips EXIF metadata such as GPS tags.
 */
fun processProfilePhotoBytes(
    rawBytes: ByteArray,
    maxDim: Int = PROFILE_PHOTO_MAX_DIMENSION,
    jpegQuality: Int = PROFILE_PHOTO_JPEG_QUALITY,
    maxBytes: Int = PROFILE_PHOTO_MAX_BYTES,
): Result<ByteArray> = runCatching {
    require(rawBytes.isNotEmpty()) { "Empty image data" }
    val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(rawBytes))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image format" }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
    }
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        ?: throw IllegalArgumentException("Could not decode image")

    val oriented = applyExifOrientation(decoded, orientation)
    val scaled = scaleDownIfNeeded(oriented, maxDim)
    try {
        compressJpegWithinLimit(scaled, jpegQuality, maxBytes)
    } finally {
        if (scaled !== oriented && scaled !== decoded) scaled.recycle()
        if (oriented !== decoded) oriented.recycle()
        decoded.recycle()
    }
}

fun processProfilePhotoUri(
    context: Context,
    uri: Uri,
): Result<ByteArray> = runCatching {
    val rawBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        readBytesLimited(stream, PROFILE_PHOTO_MAX_INPUT_BYTES)
    } ?: throw IllegalArgumentException("Could not open selected photo")
    processProfilePhotoBytes(rawBytes).getOrThrow()
}

private fun applyExifOrientation(source: Bitmap, orientation: Int): Bitmap {
    if (orientation == ExifInterface.ORIENTATION_NORMAL ||
        orientation == ExifInterface.ORIENTATION_UNDEFINED
    ) {
        return source
    }
    val matrix = exifOrientationMatrix(orientation)
    if (matrix.isIdentity) return source
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

private fun scaleDownIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
    val (targetW, targetH) = computeScaledDimensions(source.width, source.height, maxDim)
    if (targetW == source.width && targetH == source.height) return source
    return Bitmap.createScaledBitmap(source, targetW, targetH, true)
}

private fun compressJpegWithinLimit(
    bitmap: Bitmap,
    initialQuality: Int,
    maxBytes: Int,
): ByteArray {
    val qualities = listOf(initialQuality, 75, 65, 55, 45).distinct()
    val out = ByteArrayOutputStream()
    for (q in qualities) {
        out.reset()
        val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, q.coerceIn(1, 100), out)
        if (!ok) throw IllegalStateException("Could not encode JPEG")
        if (out.size() <= maxBytes) return out.toByteArray()
    }
    throw IllegalArgumentException("Photo is too large to upload")
}

private fun readBytesLimited(stream: java.io.InputStream, maxBytes: Int): ByteArray {
    val buffer = ByteArray(8 * 1024)
    val out = ByteArrayOutputStream()
    var total = 0
    while (true) {
        val read = stream.read(buffer)
        if (read == -1) break
        total += read
        if (total > maxBytes) throw IllegalArgumentException("Selected photo is too large")
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
