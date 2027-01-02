package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerSummaryDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.places.PlaceResidentDto
import com.fromsukong.everything.places.PutPlaceRequest
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.PlaceSheetState
import com.fromsukong.everything.ui.PlacesUiState
import com.fromsukong.everything.ui.components.PlaceSheetContent
import com.fromsukong.everything.ui.components.ProfileEditSheetContent
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ProfileAndPlacesUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "android-demo",
    )

    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun fakeAvatarJpeg(): ByteArray {
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(30, 68, 232))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(220, 232, 255) }
        canvas.drawCircle(80f, 62f, 28f, paint)
        canvas.drawCircle(80f, 148f, 52f, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun demoProfile(): ProfileViewDto = ProfileViewDto(
        birthDate = "1996-09-15",
        periods = LifePeriodsDto(
            age = 30,
            year = DateSpanDto(start = "2026-09-15", end = "2027-09-14"),
            current = QuarterPeriodDto(number = 2, start = "2026-12-15", end = "2027-03-14"),
        ),
        name = "River Chen",
        phone = "+1 555 010 0142",
        email = "river.chen@example.invalid",
        location = "Harbor District, Northport",
        hasPhoto = true,
        photoUpdatedAt = "2027-01-02T09:00:00Z",
    )

    private fun demoPlaces(): List<PlaceDto> = listOf(
        PlaceDto(
            id = "place-home",
            name = "Maple House",
            mapsUrl = "https://www.google.com/maps/@12.345678,98.765432,16z",
            lat = 12.345678,
            lng = 98.765432,
            note = "Blue gate beside the cedar tree",
            residents = listOf(
                PlaceResidentDto("c1", "Maya Lin"),
                PlaceResidentDto("c2", "Sam Brooks"),
            ),
        ),
        PlaceDto(
            id = "place-studio",
            name = "Cedar Workshop",
            mapsUrl = "https://www.google.com/maps/place/Cedar/@12.4012,98.8024,17z",
            lat = 12.4012,
            lng = 98.8024,
            residents = listOf(PlaceResidentDto("c1", "Maya Lin")),
        ),
        PlaceDto(
            id = "place-bakery",
            name = "Harbor Bakery",
            note = "Open until 17:00",
        ),
    )

    private fun demoState(
        navStack: NavStack = NavStack.Account,
        profile: ProfileViewDto? = demoProfile(),
        profileSupported: Boolean = true,
        placesSupported: Boolean = true,
        photoBytes: ByteArray? = fakeAvatarJpeg(),
    ): MainUiState = MainUiState(
        config = demoConfig,
        navStack = navStack,
        paraItems = listOf(
            ParaItemDto(id = "proj-1", title = "Field Notes", type = "project", status = "active"),
            ParaItemDto(id = "proj-2", title = "Desk Setup", type = "project", status = "archived", updatedAt = "2026-11-10T00:00:00Z"),
        ),
        goals = listOf(
            GoalDto(id = "g1", title = "Read 12 books", status = GoalStatus.DONE, targetDate = "2026-12-20"),
        ),
        profile = profile,
        profileSupported = profileSupported,
        profilePhotoBytes = photoBytes,
        places = PlacesUiState(
            supported = placesSupported,
            items = demoPlaces(),
        ),
        career = CareerViewDto(
            roles = listOf(
                CareerRoleDto(
                    id = "r1",
                    company = "Northwind Studio",
                    title = "Product Designer",
                    startDate = "2024-03-01",
                    months = 34,
                    pay = listOf(CareerPayDto("p1", "2024-03-01", 5_400_000L)),
                ),
            ),
            summary = CareerSummaryDto(currentMonthlySatang = 5_400_000L, totalMonths = 34L),
        ),
        moneyOwes = MoneyOwesUiState(
            contacts = listOf(
                ContactDto("c1", "Maya Lin"),
                ContactDto("c2", "Sam Brooks"),
                ContactDto("c3", "Jordan Lee"),
            ),
        ),
        nowInstant = now,
    )

    @Test
    fun accountShowsDetailsCopyActionsMyWorldAndCapturesLightAndDarkScreenshots() {
        var copied: Pair<String, String>? = null
        var pickedPhoto = false
        var navigated: NavRoute? = null

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(),
                    actions = EverythingAppActions(
                        onCopyText = { label, value -> copied = label to value },
                        onPickProfilePhoto = { pickedPhoto = true },
                        onNavigate = { navigated = it },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("River Chen").assertIsDisplayed()
        composeRule.onNodeWithText("Age 30 · Q2").assertIsDisplayed()
        composeRule.onNodeWithText("+1 555 010 0142").assertIsDisplayed()
        composeRule.onNodeWithText("river.chen@example.invalid").assertIsDisplayed()
        composeRule.onNodeWithText("Harbor District, Northport").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_profile_light.png")

        composeRule.onNodeWithContentDescription("Change profile photo").performClick()
        assertTrue(pickedPhoto)

        composeRule.onNodeWithContentDescription("Copy Phone").performClick()
        assertEquals("Phone" to "+1 555 010 0142", copied)

        composeRule.onNodeWithText("MY WORLD").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Projects and areas").performScrollTo().performClick()
        assertEquals(NavRoute.Projects, navigated)

        composeRule.onNodeWithText("Places").performScrollTo().performClick()
        assertEquals(NavRoute.Places, navigated)
    }

    @Test
    fun accountProfileDarkScreenshot() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("River Chen").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_profile_dark.png")
    }

    @Test
    fun accountHidesProfileAndPlacesQuietlyWhenServerReturns404() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(profile = null, profileSupported = false, placesSupported = false, photoBytes = null),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("PROFILE").assertDoesNotExist()
        composeRule.onNodeWithText("Update the server to use profile.").assertDoesNotExist()
        composeRule.onNodeWithText("MY WORLD").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Projects and areas").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Places").assertDoesNotExist()
    }

    @Test
    fun profileEditSheetSendsTriStatePatchOnSave() {
        var saved: PutProfileRequest? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                ProfileEditSheetContent(
                    profile = demoProfile(),
                    photoBytes = null,
                    saving = false,
                    photoSaving = false,
                    error = null,
                    today = LocalDate.of(2027, 1, 2),
                    onPickPhoto = {},
                    onRemovePhoto = {},
                    onSave = { saved = it },
                )
            }
        }
        composeRule.onNodeWithText("+1 555 010 0142").performTextClearance()
        composeRule.onNodeWithText("Harbor District, Northport").performTextClearance()
        composeRule.onNodeWithText("Location").performTextInput("Westside Bay")
        composeRule.onNodeWithText("Save details").performClick()
        composeRule.waitForIdle()

        assertNotNull(saved)
        assertEquals(TriState.Absent, saved!!.name)
        assertEquals(TriState.Clear, saved!!.phone)
        assertEquals(TriState.Absent, saved!!.email)
        assertEquals(TriState.Value("Westside Bay"), saved!!.location)
    }

    @Test
    fun placesScreenShowsCardsActionsAndCapturesLightAndDarkScreenshots() {
        var copied: Pair<String, String>? = null
        var openedUri: String? = null

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(navStack = NavStack.Account.push(NavRoute.Places)),
                    actions = EverythingAppActions(
                        onCopyText = { label, value -> copied = label to value },
                        onOpenInMaps = { openedUri = it },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Places").assertIsDisplayed()
        composeRule.onNodeWithText("Maple House").assertIsDisplayed()
        composeRule.onNodeWithText("Maya Lin, Sam Brooks").assertIsDisplayed()
        composeRule.onNodeWithText("Cedar Workshop").assertIsDisplayed()
        composeRule.onNodeWithText("Harbor Bakery").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/places_light.png")

        composeRule.onAllNodesWithText("Copy link").onFirst().performClick()
        assertEquals("Link" to "https://www.google.com/maps/@12.345678,98.765432,16z", copied)

        composeRule.onAllNodesWithText("Copy coordinates").onFirst().performClick()
        assertEquals("Coordinates" to "12.345678, 98.765432", copied)

        composeRule.onAllNodesWithText("Open in Maps").onFirst().performClick()
        assertEquals("https://www.google.com/maps/@12.345678,98.765432,16z", openedUri)
    }

    @Test
    fun placesHidesOpenInMapsForUnsafeUri() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(navStack = NavStack.Account.push(NavRoute.Places)).copy(
                        places = PlacesUiState(
                            supported = true,
                            items = listOf(PlaceDto(id = "bad", name = "Unsafe Spot", mapsUrl = "javascript:alert(1)")),
                        ),
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unsafe Spot").assertIsDisplayed()
        composeRule.onNodeWithText("Open in Maps").assertDoesNotExist()
    }

    @Test
    fun placesDarkScreenshot() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(
                    state = demoState(navStack = NavStack.Account.push(NavRoute.Places)),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Maple House").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/places_dark.png")
    }

    @Test
    fun placeSheetAutoFillsCoordinatesFromGoogleMapsUrlAndConfirmsDelete() {
        var saved: PutPlaceRequest? = null
        var deleted = false

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                PlaceSheetContent(
                    sheet = PlaceSheetState(id = "p-new", existing = null),
                    contacts = listOf(ContactDto("c1", "Maya Lin")),
                    onCreateContact = { name, id -> Result.success(ContactDto(id, name)) },
                    onSave = { saved = it },
                    onDelete = { deleted = true },
                )
            }
        }
        composeRule.onNodeWithText("Name").performTextInput("Riverfront Cafe")
        composeRule.onNodeWithText("Google Maps link").performTextInput(
            "https://www.google.com/maps/place/Cafe/@12.111,98.222,16z/data=!3d12.555666!4d98.777888",
        )
        composeRule.onNodeWithText("Coordinates filled from link.").assertIsDisplayed()
        composeRule.onNodeWithText("Save place").performClick()
        composeRule.waitForIdle()

        assertNotNull(saved)
        assertEquals("Riverfront Cafe", saved!!.name)
        assertEquals(TriState.Value(12.555666), saved!!.lat)
        assertEquals(TriState.Value(98.777888), saved!!.lng)
        assertTrue(!deleted)
    }

    @Test
    fun placeSheetRequiresConfirmationBeforeDeleting() {
        var deleted = false
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                PlaceSheetContent(
                    sheet = PlaceSheetState(id = "place-home", existing = demoPlaces().first()),
                    contacts = listOf(ContactDto("c1", "Maya Lin")),
                    onCreateContact = { name, id -> Result.success(ContactDto(id, name)) },
                    onSave = {},
                    onDelete = { deleted = true },
                )
            }
        }
        composeRule.onNodeWithText("Delete place").performScrollTo().performClick()
        assertTrue(!deleted)
        composeRule.onNodeWithText("Confirm delete").performScrollTo().performClick()
        assertTrue(deleted)
    }

    @Test
    fun placeSheetShowsShortLinkHintWithoutFetching() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                PlaceSheetContent(
                    sheet = PlaceSheetState(id = "p-short", existing = null),
                    contacts = emptyList(),
                    onCreateContact = { name, id -> Result.success(ContactDto(id, name)) },
                    onSave = {},
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithText("Google Maps link").performTextInput("https://maps.app.goo.gl/abc123XYZ")
        composeRule.onNodeWithText("Short links aren't expanded. Paste coordinates if needed.").assertIsDisplayed()
    }
}
