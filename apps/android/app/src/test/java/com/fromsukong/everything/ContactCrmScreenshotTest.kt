package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactHistoryEntryDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.ContactDetailUiState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ContactCrmScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "phone-demo",
    )

    private val now = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private val demoContacts = listOf(
        ContactDto(
            id = "c-photo",
            name = "Jordan Lee",
            note = "Ramen and route walks.",
            balanceSatang = 65_000L,
            relationship = "Friend",
            howMet = "Book club",
            firstMetOn = "2024-05-01",
            birthday = "1990-01-05",
            hasPhoto = true,
            photoUpdatedAt = "v1",
            lastMetOn = "2026-12-30",
            minutesTogether90d = 570L,
        ),
        ContactDto(
            id = "c-2",
            name = "Taylor Park",
            note = "Shared cab",
            balanceSatang = -25_000L,
            relationship = "Work",
            lastMetOn = "2027-01-01",
        ),
        ContactDto(id = "c-3", name = "Morgan Cruz", balanceSatang = 0L),
    )

    private val demoHistory = listOf(
        ContactHistoryEntryDto(
            id = "h-1",
            date = "2026-12-30",
            startIso = "2026-12-30T09:00:00+07:00",
            minutes = 90L,
            title = "Studio session",
            source = "block",
        ),
        ContactHistoryEntryDto(
            id = "h-2",
            date = "2026-12-20",
            startIso = null,
            minutes = null,
            title = "",
            source = "log",
        ),
        ContactHistoryEntryDto(
            id = "h-3",
            date = "2026-12-10",
            startIso = null,
            minutes = 45L,
            title = "Gallery opening",
            source = "event",
        ),
    )

    private lateinit var cacheDir: File
    private lateinit var photoCache: ContactPhotoCache

    @Before
    fun setUp() {
        cacheDir = Files.createTempDirectory("contact-crm-shots").toFile()
        photoCache = ContactPhotoCache(cacheDir)
        assertTrue(photoCache.write("c-photo", "v1", inventedAvatarJpeg()))
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun inventedAvatarJpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.rgb(213, 229, 216)
        canvas.drawRect(0f, 0f, 320f, 320f, paint)
        paint.color = Color.rgb(72, 132, 107)
        canvas.drawCircle(95f, 110f, 95f, paint)
        paint.color = Color.rgb(233, 164, 95)
        canvas.drawCircle(235f, 88f, 55f, paint)
        paint.color = Color.rgb(54, 92, 78)
        canvas.drawRect(0f, 238f, 320f, 320f, paint)
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
        return out.toByteArray()
    }

    private fun contactsState(): MainUiState = MainUiState(
        config = demoConfig,
        navStack = NavStack.Home.push(NavRoute.Contacts),
        moneyOwes = MoneyOwesUiState(contacts = demoContacts, photoCacheEpoch = 1L),
        nowInstant = now,
    )

    private fun contactDetailState(): MainUiState = MainUiState(
        config = demoConfig,
        navStack = NavStack.Home.push(NavRoute.Contacts).push(NavRoute.ContactDetail("c-photo")),
        moneyOwes = MoneyOwesUiState(
            contacts = demoContacts,
            photoCacheEpoch = 1L,
            contactDetails = mapOf(
                "c-photo" to ContactDetailUiState(
                    contactId = "c-photo",
                    history = demoHistory,
                    historyLoaded = true,
                ),
            ),
        ),
        nowInstant = now,
    )

    private fun blockEditorState(): MainUiState {
        val existing = PlanBlockDto(
            id = "blk-1",
            title = "Studio catch-up",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T11:00:00+07:00",
            date = "2027-01-12",
            people = listOf(
                BlockPersonDto("c-photo", "Jordan Lee"),
                BlockPersonDto("c-2", "Taylor Park"),
            ),
        )
        return MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Time),
            moneyOwes = MoneyOwesUiState(contacts = demoContacts),
            blockSheet = BlockSheetState(
                existing = existing,
                initialDraft = BlockDraft(
                    title = existing.title,
                    date = LocalDate.of(2027, 1, 12),
                    startTime = LocalTime.of(10, 0),
                    durationMinutes = 60,
                    contactIds = listOf("c-photo", "c-2"),
                ),
            ),
            nowInstant = now,
        )
    }

    private fun waitForPhoto() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("contact_avatar_photo", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun capture(name: String, dark: Boolean, state: MainUiState, awaitPhoto: Boolean) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(),
                    photoCache = photoCache,
                )
            }
        }
        if (awaitPhoto) waitForPhoto()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun contactsListLight() = capture(
        name = "crm_contacts_list_light",
        dark = false,
        state = contactsState(),
        awaitPhoto = true,
    )

    @Test
    fun contactsListDark() = capture(
        name = "crm_contacts_list_dark",
        dark = true,
        state = contactsState(),
        awaitPhoto = true,
    )

    @Test
    fun contactDetailLight() = capture(
        name = "crm_contact_detail_light",
        dark = false,
        state = contactDetailState(),
        awaitPhoto = true,
    )

    @Test
    fun contactDetailDark() = capture(
        name = "crm_contact_detail_dark",
        dark = true,
        state = contactDetailState(),
        awaitPhoto = true,
    )

    @Test
    fun blockEditorLight() = capture(
        name = "crm_block_editor_light",
        dark = false,
        state = blockEditorState(),
        awaitPhoto = false,
    )

    @Test
    fun blockEditorDark() = capture(
        name = "crm_block_editor_dark",
        dark = true,
        state = blockEditorState(),
        awaitPhoto = false,
    )
}
