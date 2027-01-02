package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.money.CONTACT_PHOTO_MAX_SIDE_PX
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.ContactPhotoProcessor
import com.fromsukong.everything.money.decodeContactPhotoBitmap
import com.fromsukong.everything.money.photoTransformForExif
import com.fromsukong.everything.money.readBoundedStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ContactPhotoTest {
    private fun jpeg(width: Int, height: Int, color: Int = Color.rgb(40, 90, 160)): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
        return out.toByteArray()
    }

    @Test
    fun exifOrientationMapsAllEightCases() {
        assertEquals(0 to false, photoTransformForExif(ExifInterface.ORIENTATION_NORMAL).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(0 to true, photoTransformForExif(ExifInterface.ORIENTATION_FLIP_HORIZONTAL).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(180 to false, photoTransformForExif(ExifInterface.ORIENTATION_ROTATE_180).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(180 to true, photoTransformForExif(ExifInterface.ORIENTATION_FLIP_VERTICAL).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(90 to false, photoTransformForExif(ExifInterface.ORIENTATION_ROTATE_90).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(270 to false, photoTransformForExif(ExifInterface.ORIENTATION_ROTATE_270).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(90 to true, photoTransformForExif(ExifInterface.ORIENTATION_TRANSPOSE).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(270 to true, photoTransformForExif(ExifInterface.ORIENTATION_TRANSVERSE).let { it.rotationDegrees to it.flipHorizontal })
        assertEquals(0 to false, photoTransformForExif(99).let { it.rotationDegrees to it.flipHorizontal })
    }

    @Test
    fun processDownscalesLongestSideTo640AndProducesSmallJpeg() {
        val source = jpeg(2000, 1000)
        val processed = ContactPhotoProcessor.process(source)
        assertNotNull(processed)
        assertTrue(processed!!.size <= 1_048_576)
        // JPEG magic bytes.
        assertEquals(0xFF.toByte(), processed[0])
        assertEquals(0xD8.toByte(), processed[1])
        val decoded = BitmapFactory.decodeByteArray(processed, 0, processed.size)
        assertNotNull(decoded)
        assertEquals(CONTACT_PHOTO_MAX_SIDE_PX, maxOf(decoded.width, decoded.height))
        assertEquals(640, decoded.width)
        assertEquals(320, decoded.height)
    }

    @Test
    fun processAppliesExifRotationBeforeDownscale() {
        val base = jpeg(320, 160)
        val tmp = Files.createTempFile("contact-exif", ".jpg").toFile()
        val withExif = try {
            tmp.writeBytes(base)
            val exif = ExifInterface(tmp.absolutePath)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            exif.saveAttributes()
            tmp.readBytes()
        } finally {
            tmp.delete()
        }
        val decodedOriginal = BitmapFactory.decodeByteArray(withExif, 0, withExif.size)
        assertNotNull(decodedOriginal)
        assertEquals(320, decodedOriginal.width)
        assertEquals(160, decodedOriginal.height)

        val processed = ContactPhotoProcessor.process(withExif)
        assertNotNull(processed)
        val decoded = BitmapFactory.decodeByteArray(processed!!, 0, processed.size)
        assertNotNull(decoded)
        assertEquals(160, decoded.width)
        assertEquals(320, decoded.height)
        // Orientation is baked in and not left to the image viewer.
        val orientation = ExifInterface(ByteArrayInputStream(processed))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val outTransform = photoTransformForExif(orientation)
        assertEquals(0, outTransform.rotationDegrees)
        assertFalse(outTransform.flipHorizontal)
    }

    @Test
    fun processRejectsEmptyAndNonImageAndHonorsByteCapWithFallback() {
        assertNull(ContactPhotoProcessor.process(ByteArray(0)))
        assertNull(ContactPhotoProcessor.process("not an image".toByteArray()))

        val noisy = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888)
        for (y in 0 until noisy.height step 3) {
            for (x in 0 until noisy.width step 3) {
                noisy.setPixel(x, y, Color.rgb((x * 7) % 255, (y * 11) % 255, ((x + y) * 13) % 255))
            }
        }
        val out = ByteArrayOutputStream()
        noisy.compress(Bitmap.CompressFormat.PNG, 100, out)
        // A tight cap forces quality/scale fallback and still returns a valid JPEG under the cap.
        val capped = ContactPhotoProcessor.process(out.toByteArray(), maxBytes = 20_000)
        assertNotNull(capped)
        assertTrue(capped!!.size <= 20_000)
        assertTrue(decodeContactPhotoBitmap(capped) != null)
    }

    @Test
    fun boundedStreamAndDecodeFailSafely() {
        assertArrayEquals(byteArrayOf(1, 2, 3), readBoundedStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), maxBytes = 3))
        assertNull(readBoundedStream(ByteArrayInputStream(ByteArray(5)), maxBytes = 4))
        assertNull(readBoundedStream(ByteArrayInputStream(ByteArray(1)), maxBytes = 0))
        assertArrayEquals(ByteArray(0), readBoundedStream(ByteArrayInputStream(ByteArray(0)), maxBytes = 4))
        assertNull(decodeContactPhotoBitmap(ByteArray(0)))
        assertNull(decodeContactPhotoBitmap(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun photoCacheKeysByVersionPrunesOldAndClearsContact() {
        val root = Files.createTempDirectory("contact-photo-cache").toFile()
        try {
            val cache = ContactPhotoCache(root)
            val v1 = byteArrayOf(1, 2, 3)
            val v2 = byteArrayOf(4, 5)
            assertNull(cache.read("c-1", "v1"))
            assertTrue(cache.write("c-1", "v1", v1))
            assertArrayEquals(v1, cache.read("c-1", "v1"))
            assertTrue(cache.write("c-1", "v2", v2))
            assertArrayEquals(v2, cache.read("c-1", "v2"))
            // Keeping only the current version removes the previous version.
            assertNull(cache.read("c-1", "v1"))
            // Null/blank version normalizes to "photo".
            assertTrue(cache.write("c-2", null, v1))
            assertArrayEquals(v1, cache.read("c-2", "  "))
            // Different contacts do not collide.
            assertTrue(cache.write("c-3", null, v2))
            assertArrayEquals(v2, cache.read("c-3", null))
            assertArrayEquals(v2, cache.read("c-1", "v2"))
            cache.clearContact("c-1")
            assertNull(cache.read("c-1", "v2"))
            assertArrayEquals(v2, cache.read("c-3", null))
            // Cache filenames do not expose the contact id.
            val names = root.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().map { child -> child.name } }
            assertFalse(names.any { it.contains("c-1") || it.contains("c-3") })
            assertFalse(cache.write("c-4", "v1", ByteArray(0)))
        } finally {
            root.deleteRecursively()
        }
    }
}
