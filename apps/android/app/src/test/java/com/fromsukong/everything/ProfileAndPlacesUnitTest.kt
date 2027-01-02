package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.PlaceResidentDto
import com.fromsukong.everything.places.PlacesApi
import com.fromsukong.everything.places.PutPlaceRequest
import com.fromsukong.everything.places.formatCoordinates
import com.fromsukong.everything.places.isGoogleMapsShortLink
import com.fromsukong.everything.places.parseCoordinatesInput
import com.fromsukong.everything.places.parseGoogleMapsCoordinates
import com.fromsukong.everything.places.safeMapOpenUri
import com.fromsukong.everything.profile.PROFILE_PHOTO_MAX_BYTES
import com.fromsukong.everything.profile.ProfileApi
import com.fromsukong.everything.profile.ProfileDraft
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.buildProfilePatch
import com.fromsukong.everything.profile.computeSampleSize
import com.fromsukong.everything.profile.computeScaledDimensions
import com.fromsukong.everything.profile.processProfilePhotoBytes
import com.fromsukong.everything.ui.components.buildPutPlaceRequest
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ProfileAndPlacesUnitTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(): ServerConfig = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "test-token",
        deviceId = "phone-test",
    )

    @Test
    fun profilePatchUsesTriStateSemanticsAndOmitsUnchangedKeys() {
        val existing = ProfileViewDto(
            birthDate = "1994-03-11",
            name = "River Chen",
            phone = "+1 555 010 0142",
            email = "river@example.invalid",
            location = "Northport",
        )
        val patch = buildProfilePatch(
            existing = existing,
            draft = ProfileDraft(
                name = "River Chen", // unchanged -> Absent
                phone = "   ", // cleared -> Clear ("")
                email = "river.chen@example.invalid", // updated -> Value
                location = "Northport", // unchanged -> Absent
                birthDate = "1994-03-11", // unchanged -> Absent
            ),
        )
        val json = patch.toJsonObject()
        assertEquals(setOf("phone", "email"), json.keys)
        assertEquals("", json.getValue("phone").jsonPrimitive.content)
        assertEquals("river.chen@example.invalid", json.getValue("email").jsonPrimitive.content)

        val noop = buildProfilePatch(
            existing = existing,
            draft = ProfileDraft(
                name = "River Chen",
                phone = "+1 555 010 0142",
                email = "river@example.invalid",
                location = "Northport",
                birthDate = "1994-03-11",
            ),
        )
        assertTrue(noop.isEmpty())
        assertTrue(noop.toJsonObject().isEmpty())
    }

    @Test
    fun placeRequestJsonSupportsTriStateSemantics() {
        val req = PutPlaceRequest(
            name = "Maple House",
            mapsUrl = TriState.Clear,
            lat = TriState.Value(12.345678),
            lng = TriState.Value(98.765432),
            note = TriState.Absent,
            contactIds = TriState.Value(listOf("c1", "c2", "c1")),
        )
        val json = req.toJsonObject()
        assertEquals(setOf("name", "mapsUrl", "lat", "lng", "contactIds"), json.keys)
        assertEquals("Maple House", json.getValue("name").jsonPrimitive.content)
        assertEquals("", json.getValue("mapsUrl").jsonPrimitive.content)
        assertEquals(12.345678, json.getValue("lat").jsonPrimitive.double, 1e-6)
        assertEquals(98.765432, json.getValue("lng").jsonPrimitive.double, 1e-6)
        assertEquals(
            listOf("c1", "c2"),
            json.getValue("contactIds").jsonArray.map { it.jsonPrimitive.content },
        )

        val clearAll = PutPlaceRequest(
            name = "Maple House",
            mapsUrl = TriState.Clear,
            lat = TriState.Clear,
            lng = TriState.Clear,
            note = TriState.Clear,
            contactIds = TriState.Clear,
        ).toJsonObject()
        assertEquals("", clearAll.getValue("mapsUrl").jsonPrimitive.content)
        assertEquals("", clearAll.getValue("note").jsonPrimitive.content)
        assertEquals(JsonNull, clearAll.getValue("lat"))
        assertEquals(JsonNull, clearAll.getValue("lng"))
        assertEquals(JsonNull, clearAll.getValue("contactIds"))
    }

    @Test
    fun buildPutPlaceRequestDiffsExistingAndValidatesInputs() {
        val existing = PlaceDto(
            id = "p1",
            name = "Cedar Workshop",
            mapsUrl = "https://www.google.com/maps/@12.5,99.5,15z",
            lat = 12.5,
            lng = 99.5,
            note = "Ring bell",
            residents = listOf(PlaceResidentDto("c1", "Maya Lin")),
        )
        val edited = buildPutPlaceRequest(
            existing = existing,
            name = "Cedar Workshop",
            mapsUrl = "https://www.google.com/maps/@12.5,99.5,15z",
            coordsText = "",
            note = "Ring bell",
            residents = listOf(PlaceResidentDto("c1", "Maya Lin")),
        ).getOrThrow()
        assertEquals(TriState.Absent, edited.mapsUrl)
        assertEquals(TriState.Absent, edited.note)
        assertEquals(TriState.Absent, edited.contactIds)
        assertEquals(TriState.Clear, edited.lat)
        assertEquals(TriState.Clear, edited.lng)

        assertTrue(
            buildPutPlaceRequest(null, "  ", "", "", "", emptyList()).isFailure,
        )
        assertTrue(
            buildPutPlaceRequest(null, "Bad URL", "javascript:alert(1)", "", "", emptyList()).isFailure,
        )
        assertTrue(
            buildPutPlaceRequest(null, "Bad Coords", "", "999, 100", "", emptyList()).isFailure,
        )
    }

    @Test
    fun googleMapsCoordinateParserHandlesFullUrlsAndIgnoresShortLinks() {
        // !3d!4d preferred over @lat,lng viewport center
        val pinned = parseGoogleMapsCoordinates(
            "https://www.google.com/maps/place/Maple+Park/@12.111111,98.222222,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d12.345678!4d98.765432",
        )
        assertNotNull(pinned)
        assertEquals(12.345678, pinned!!.first, 1e-6)
        assertEquals(98.765432, pinned.second, 1e-6)

        // @lat,lng only
        val atOnly = parseGoogleMapsCoordinates("https://www.google.com/maps/@-33.86882,151.209295,15z")
        assertNotNull(atOnly)
        assertEquals(-33.86882, atOnly!!.first, 1e-6)
        assertEquals(151.209295, atOnly.second, 1e-6)

        // Country TLD
        val intl = parseGoogleMapsCoordinates("https://www.google.co.th/maps/@10.1234,99.5678,16z")
        assertNotNull(intl)
        assertEquals(10.1234, intl!!.first, 1e-6)
        assertEquals(99.5678, intl.second, 1e-6)

        // Query params (plain and percent-encoded)
        val queryQ = parseGoogleMapsCoordinates("https://maps.google.com/?q=14.5012,100.9012")
        assertNotNull(queryQ)
        assertEquals(14.5012, queryQ!!.first, 1e-6)
        assertEquals(100.9012, queryQ.second, 1e-6)

        val queryEncoded = parseGoogleMapsCoordinates("https://www.google.com/maps/search/?api=1&query=14.5012%2C100.9012")
        assertNotNull(queryEncoded)
        assertEquals(14.5012, queryEncoded!!.first, 1e-6)
        assertEquals(100.9012, queryEncoded.second, 1e-6)

        val queryLl = parseGoogleMapsCoordinates("https://maps.google.com/maps?ll=35.6762,139.6503")
        assertNotNull(queryLl)
        assertEquals(35.6762, queryLl!!.first, 1e-6)
        assertEquals(139.6503, queryLl.second, 1e-6)

        // geo: URI
        val geo = parseGoogleMapsCoordinates("geo:48.8566,2.3522?q=48.8566,2.3522")
        assertNotNull(geo)
        assertEquals(48.8566, geo!!.first, 1e-6)
        assertEquals(2.3522, geo.second, 1e-6)

        // Short links never parsed or fetched
        assertTrue(isGoogleMapsShortLink("https://maps.app.goo.gl/abc123XYZ"))
        assertTrue(isGoogleMapsShortLink("https://goo.gl/maps/abc123XYZ"))
        assertNull(parseGoogleMapsCoordinates("https://maps.app.goo.gl/abc123XYZ"))
        assertNull(parseGoogleMapsCoordinates("https://goo.gl/maps/abc123XYZ"))

        // Non-google or invalid
        assertNull(parseGoogleMapsCoordinates("https://example.invalid/maps/@12.3,98.7"))
        assertNull(parseGoogleMapsCoordinates("https://www.google.com/maps/@95.0,10.0,12z"))
        assertNull(parseGoogleMapsCoordinates("javascript:alert(1)"))
    }

    @Test
    fun coordinatesHelpersAndSafeMapUriEnforceAllowlist() {
        assertEquals("12.345678, 98.765432", formatCoordinates(12.345678, 98.765432))
        assertEquals("12.5, 99.25", formatCoordinates(12.5, 99.25))
        assertNull(formatCoordinates(91.0, 10.0))
        assertEquals(12.345 to -98.765, parseCoordinatesInput("12.345, -98.765"))
        assertEquals(12.345 to -98.765, parseCoordinatesInput("(12.345, -98.765)"))
        assertNull(parseCoordinatesInput("12.345, 200.0"))

        assertEquals(
            "https://www.google.com/maps/@12.5,99.5,15z",
            safeMapOpenUri("https://www.google.com/maps/@12.5,99.5,15z", 12.5, 99.5),
        )
        assertEquals(
            "geo:12.5,99.5?q=12.5,99.5",
            safeMapOpenUri(null, 12.5, 99.5),
        )
        assertEquals(
            "geo:12.5,99.5?q=12.5,99.5",
            safeMapOpenUri("javascript:alert(1)", 12.5, 99.5),
        )
        assertNull(safeMapOpenUri("javascript:alert(1)", null, null))
        assertNull(safeMapOpenUri("intent://scan/#Intent;end", null, null))
        assertNull(safeMapOpenUri("file:///etc/passwd", null, null))
        assertNull(safeMapOpenUri("content://secret/1", null, null))
    }

    @Test
    fun photoDownscaleAndExifRotationWork() {
        assertEquals(640 to 320, computeScaledDimensions(2000, 1000, 640))
        assertEquals(320 to 640, computeScaledDimensions(1000, 2000, 640))
        assertEquals(300 to 200, computeScaledDimensions(300, 200, 640))
        assertEquals(2, computeSampleSize(3200, 2400, 640))

        // Encode a 1200x800 image with EXIF ROTATE_90 -> processed output should be 427x640 JPEG.
        val source = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 68, 232))
        }
        val tmp = File.createTempFile("exif_test_", ".jpg")
        try {
            tmp.outputStream().use { out ->
                source.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            source.recycle()
            ExifInterface(tmp.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val raw = tmp.readBytes()
            val processed = processProfilePhotoBytes(raw).getOrThrow()
            assertTrue(processed.size in 1..PROFILE_PHOTO_MAX_BYTES)
            // JPEG magic bytes FF D8 FF
            assertEquals(0xFF.toByte(), processed[0])
            assertEquals(0xD8.toByte(), processed[1])
            assertEquals(0xFF.toByte(), processed[2])

            val decoded = BitmapFactory.decodeByteArray(processed, 0, processed.size)
            assertNotNull(decoded)
            assertTrue("expected longest edge <= 640, got ${decoded.width}x${decoded.height}", maxOf(decoded.width, decoded.height) <= 640)
            assertTrue("expected portrait after 90-degree EXIF rotation, got ${decoded.width}x${decoded.height}", decoded.height > decoded.width)
            decoded.recycle()
        } finally {
            tmp.delete()
        }

        // Small image is not upscaled.
        val small = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 120, 80))
        }
        val smallOut = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 90, smallOut)
        small.recycle()
        val smallProcessed = processProfilePhotoBytes(smallOut.toByteArray()).getOrThrow()
        val smallDecoded = BitmapFactory.decodeByteArray(smallProcessed, 0, smallProcessed.size)
        assertEquals(240, smallDecoded.width)
        assertEquals(160, smallDecoded.height)
        smallDecoded.recycle()
    }

    @Test
    fun apiHandlesProfilePhotoAndPlacesAndTolerates404() {
        val apiProfile = ProfileApi(client)
        val apiPlaces = PlacesApi(client)
        val cfg = testConfig()

        // Photo GET 404 returns null (no error)
        server.enqueue(MockResponse().setResponseCode(404))
        val missingPhoto = runBlocking { apiProfile.fetchPhoto(cfg) }
        assertTrue(missingPhoto.isSuccess)
        assertNull(missingPhoto.getOrNull())
        val req1 = server.takeRequest()
        assertEquals("GET", req1.method)
        assertEquals("/v1/profile/photo", req1.path)

        // Photo PUT returns metadata
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"photo":{"mime":"image/jpeg","updatedAt":"2027-01-02T10:00:00.000Z"}}""",
            ),
        )
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val meta = runBlocking { apiProfile.putPhoto(cfg, fakeJpeg, "image/jpeg") }.getOrThrow()
        assertEquals("image/jpeg", meta.mime)
        assertEquals("2027-01-02T10:00:00.000Z", meta.updatedAt)
        val req2 = server.takeRequest()
        assertEquals("PUT", req2.method)
        assertEquals("/v1/profile/photo", req2.path)
        assertEquals("image/jpeg", req2.getHeader("Content-Type"))

        // Photo DELETE
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(runBlocking { apiProfile.deletePhoto(cfg) }.isSuccess)
        val req3 = server.takeRequest()
        assertEquals("DELETE", req3.method)
        assertEquals("/v1/profile/photo", req3.path)

        // Places list + PUT + DELETE
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "places": [
                    {
                      "id": "place-1",
                      "name": "Maple House",
                      "mapsUrl": "https://www.google.com/maps/@12.3456,98.7654,15z",
                      "lat": 12.3456,
                      "lng": 98.7654,
                      "note": "Blue gate",
                      "residents": [{"contactId":"c1","name":"Maya Lin"}]
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val places = runBlocking { apiPlaces.listPlaces(cfg) }.getOrThrow()
        assertEquals(1, places.size)
        assertEquals("Maple House", places[0].name)
        assertEquals(listOf("Maya Lin"), places[0].residents.map { it.name })
        val req4 = server.takeRequest()
        assertEquals("GET", req4.method)
        assertEquals("/v1/places", req4.path)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"place":{"id":"place-1","name":"Maple House","residents":[]}}""",
            ),
        )
        runBlocking {
            apiPlaces.putPlace(
                cfg,
                "place-1",
                PutPlaceRequest(name = "Maple House", contactIds = TriState.Clear),
            )
        }.getOrThrow()
        val req5 = server.takeRequest()
        assertEquals("PUT", req5.method)
        assertEquals("/v1/places/place-1", req5.path)
        assertTrue(req5.body.readUtf8().contains(""""contactIds":null"""))

        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(runBlocking { apiPlaces.deletePlace(cfg, "place-1") }.isSuccess)
        val req6 = server.takeRequest()
        assertEquals("DELETE", req6.method)
        assertEquals("/v1/places/place-1", req6.path)
    }

    @Test
    fun placeDtosRedactPrivateFieldsInToString() {
        val resident = PlaceResidentDto("c1", "Maya Lin")
        assertFalse(resident.toString().contains("Maya Lin"))
        val place = PlaceDto(
            id = "p1",
            name = "Maple House",
            mapsUrl = "https://www.google.com/maps/@12.3456,98.7654,15z",
            lat = 12.3456,
            lng = 98.7654,
            note = "Gate code 1234",
            residents = listOf(resident),
        )
        val s = place.toString()
        assertFalse(s.contains("Maple House"))
        assertFalse(s.contains("12.3456"))
        assertFalse(s.contains("98.7654"))
        assertFalse(s.contains("Gate code"))
        assertTrue(s.contains("<redacted>"))
    }
}
