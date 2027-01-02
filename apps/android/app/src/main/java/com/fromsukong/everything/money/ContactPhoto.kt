package com.fromsukong.everything.money

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

const val CONTACT_PHOTO_MAX_SIDE_PX = 640
const val CONTACT_PHOTO_JPEG_QUALITY = 85
const val MAX_CONTACT_PHOTO_BYTES = 1_048_576
const val MAX_CONTACT_PHOTO_INPUT_BYTES = 16 * 1024 * 1024

data class PhotoTransform(
    val rotationDegrees: Int,
    val flipHorizontal: Boolean,
)

private val IdentityTransform = PhotoTransform(rotationDegrees = 0, flipHorizontal = false)

/** Maps an EXIF orientation value to the rotation and horizontal flip needed to display it. */
fun photoTransformForExif(orientation: Int): PhotoTransform = when (orientation) {
    ExifInterface.ORIENTATION_NORMAL -> IdentityTransform
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> PhotoTransform(0, true)
    ExifInterface.ORIENTATION_ROTATE_180 -> PhotoTransform(180, false)
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> PhotoTransform(180, true)
    ExifInterface.ORIENTATION_TRANSPOSE -> PhotoTransform(90, true)
    ExifInterface.ORIENTATION_ROTATE_90 -> PhotoTransform(90, false)
    ExifInterface.ORIENTATION_TRANSVERSE -> PhotoTransform(270, true)
    ExifInterface.ORIENTATION_ROTATE_270 -> PhotoTransform(270, false)
    else -> IdentityTransform
}

/** Applies EXIF rotation/flip, downscales the longest side to 640 px and encodes JPEG (~85). */
object ContactPhotoProcessor {
    fun process(
        bytes: ByteArray,
        maxBytes: Int = MAX_CONTACT_PHOTO_BYTES,
        maxSidePx: Int = CONTACT_PHOTO_MAX_SIDE_PX,
        quality: Int = CONTACT_PHOTO_JPEG_QUALITY,
    ): ByteArray? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        val sample = sampleSizeFor(max(rawW, rawH), maxSidePx)
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        }.getOrNull() ?: return null

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val transform = photoTransformForExif(orientation)
        val oriented = applyTransform(decoded, transform) ?: return null
        var candidate = scaleToLongestSide(oriented, maxSidePx) ?: return null
        var currentQuality = quality.coerceIn(30, 100)
        repeat(12) {
            val encoded = compressJpeg(candidate, currentQuality)
            if (encoded != null && encoded.size <= maxBytes) return encoded
            if (currentQuality > 55) {
                currentQuality = (currentQuality - 15).coerceAtLeast(40)
            } else {
                val longest = max(candidate.width, candidate.height)
                if (longest <= 160) return null
                val nextLongest = max(160, (longest * 0.75f).roundToInt())
                candidate = scaleToLongestSide(candidate, nextLongest) ?: return null
                currentQuality = 70
            }
        }
        return null
    }

    private fun sampleSizeFor(longestSide: Int, maxSidePx: Int): Int {
        var sample = 1
        while (longestSide / (sample * 2) >= maxSidePx) {
            sample *= 2
        }
        return sample
    }

    private fun applyTransform(source: Bitmap, transform: PhotoTransform): Bitmap? {
        if (!transform.flipHorizontal && transform.rotationDegrees == 0) return source
        val matrix = Matrix()
        if (transform.flipHorizontal) matrix.postScale(-1f, 1f)
        if (transform.rotationDegrees != 0) matrix.postRotate(transform.rotationDegrees.toFloat())
        return runCatching {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }.getOrNull()
    }

    private fun scaleToLongestSide(source: Bitmap, maxSidePx: Int): Bitmap? {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return null
        val longest = max(w, h)
        if (longest <= maxSidePx) return source
        val scale = maxSidePx.toFloat() / longest.toFloat()
        val targetW = if (w >= h) maxSidePx else max(1, (w * scale).roundToInt())
        val targetH = if (h > w) maxSidePx else max(1, (h * scale).roundToInt())
        return runCatching { Bitmap.createScaledBitmap(source, targetW, targetH, true) }.getOrNull()
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val ok = runCatching { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }.getOrDefault(false)
        if (!ok) return null
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }
}

/** Decodes a cached 640 px contact photo (or any small JPEG) into a Bitmap. */
fun decodeContactPhotoBitmap(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
}

/** Reads a photo uri into memory, refusing streams larger than [maxBytes]. */
fun readContactPhotoBytes(
    contentResolver: ContentResolver,
    uri: Uri,
    maxBytes: Int = MAX_CONTACT_PHOTO_INPUT_BYTES,
): ByteArray? = runCatching {
    contentResolver.openInputStream(uri)?.use { stream -> readBoundedStream(stream, maxBytes) }
}.getOrNull()

fun readBoundedStream(input: InputStream, maxBytes: Int = MAX_CONTACT_PHOTO_INPUT_BYTES): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    return try {
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    } catch (_: IOException) {
        null
    }
}

/**
 * App-private on-disk cache for contact photos keyed by contact id and photo version.
 * Layout: `<root>/<sha256(contactId)>/<sha256(contactId + "\n" + version)>.jpg`.
 */
class ContactPhotoCache(
    private val rootDir: File,
) {
    fun read(contactId: String, version: String?): ByteArray? {
        val file = fileFor(contactId, version)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun write(contactId: String, version: String?, bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val dir = dirFor(contactId)
        val file = fileFor(contactId, version)
        val ok = runCatching {
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) return false
            val tmp = File(dir, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
        if (ok) keepOnly(contactId, version)
        return ok
    }

    fun keepOnly(contactId: String, version: String?) {
        val dir = dirFor(contactId)
        val keep = fileFor(contactId, version).name
        runCatching {
            dir.listFiles()?.forEach { child ->
                if (child.isFile && child.name != keep) child.delete()
            }
        }
    }

    fun clearContact(contactId: String) {
        runCatching { dirFor(contactId).deleteRecursively() }
    }

    private fun dirFor(contactId: String): File = File(rootDir, sha256Hex(contactId))

    private fun fileFor(contactId: String, version: String?): File {
        val normalized = version?.trim()?.takeIf { it.isNotEmpty() } ?: "photo"
        return File(dirFor(contactId), "${sha256Hex(contactId + "\n" + normalized)}.jpg")
    }

    private fun sha256Hex(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
}
