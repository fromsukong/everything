package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.domain.AgendaRow
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactHistoryEntryDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.ui.BlockSheetMode
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.ContactDetailUiState
import com.fromsukong.everything.ui.ContactProfileDraft
import com.fromsukong.everything.ui.ContactSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.MoneyContactSheetContent
import com.fromsukong.everything.ui.screens.AgendaBlockItemRow
import com.fromsukong.everything.ui.screens.ContactDetailScreen
import com.fromsukong.everything.ui.screens.DraggableTimelineBlock
import com.fromsukong.everything.ui.screens.TimelineBlockCard
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ContactCrmUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2027, 1, 2)
    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "android-demo",
    )

    private fun sampleContact() = ContactDto(
        id = "c1",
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
    )

    private fun sampleHistory() = listOf(
        ContactHistoryEntryDto(
            id = "h1",
            date = "2026-12-30",
            startIso = "2026-12-30T09:00:00+07:00",
            minutes = 90L,
            title = "Studio session",
            source = "block",
        ),
        ContactHistoryEntryDto(
            id = "h2",
            date = "2026-12-20",
            startIso = null,
            minutes = null,
            title = "",
            source = "log",
        ),
        ContactHistoryEntryDto(
            id = "h3",
            date = "2026-12-10",
            startIso = null,
            minutes = 45L,
            title = "Gallery opening",
            source = "event",
        ),
    )

    private fun inventedJpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(AndroidColor.rgb(47, 158, 106))
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
        return out.toByteArray()
    }

    @Test
    fun contactDetailShowsFiguresProfileNotesHistoryAndActions() {
        var backed = false
        var edited = false
        val loadForces = mutableListOf<Boolean>()
        var loggedNote: String? = "not-called"
        var meetingCalls = 0
        var fetchedPhoto = false
        var removedPhoto = false
        var recordedCash = false
        var theyPaid = false
        val contact = sampleContact()
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                ContactDetailScreen(
                    contact = contact,
                    detail = ContactDetailUiState(
                        contactId = "c1",
                        history = sampleHistory(),
                        historyLoaded = true,
                    ),
                    today = today,
                    onBack = { backed = true },
                    onEdit = { edited = true },
                    onLoadDetail = { force -> loadForces.add(force) },
                    onLogMeeting = { note ->
                        meetingCalls += 1
                        loggedNote = note
                    },
                    onFetchPhoto = { fetchedPhoto = true },
                    onPickPhoto = { _, _ -> },
                    onRemovePhoto = { removedPhoto = true },
                    onRecordCashPayment = { recordedCash = true },
                    onTheyPaidForMe = { theyPaid = true },
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(listOf(false), loadForces)
        assertTrue(fetchedPhoto)

        composeRule.onNodeWithText("Contact").assertIsDisplayed()
        composeRule.onNodeWithText("Edit").assertIsDisplayed()
        composeRule.onNodeWithText("Jordan Lee").assertIsDisplayed()
        composeRule.onNodeWithText("Birthday in 3 days").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Last met").assertIsDisplayed()
        composeRule.onNodeWithText("3 days ago").assertIsDisplayed()
        composeRule.onNodeWithText("Together, 90 days").assertIsDisplayed()
        composeRule.onNodeWithText("9h 30m").assertIsDisplayed()
        composeRule.onNodeWithText("Change photo").assertIsDisplayed()
        composeRule.onNodeWithText("Remove photo").performClick()
        assertTrue(removedPhoto)

        composeRule.onNodeWithText("ABOUT").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Relationship").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Friend").assertIsDisplayed()
        composeRule.onNodeWithText("How we met").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Book club").assertIsDisplayed()
        composeRule.onNodeWithText("First met").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 May 2024").assertIsDisplayed()
        composeRule.onNodeWithText("Birthday").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("5 Jan 1990").assertIsDisplayed()

        composeRule.onNodeWithText("NOTES").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Ramen and route walks.").assertIsDisplayed()
        composeRule.onNodeWithText("MONEY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("owes you ฿650").assertIsDisplayed()
        composeRule.onNodeWithText("Record cash payment").performClick()
        assertTrue(recordedCash)
        composeRule.onNodeWithText("They paid for me").performClick()
        assertTrue(theyPaid)

        composeRule.onNodeWithText("HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Studio session").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("30 Dec \u00B7 Time block \u00B7 1h 30m").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("20 Dec \u00B7 Meeting").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Meeting").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Gallery opening").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("10 Dec \u00B7 Calendar \u00B7 45m").performScrollTo().assertIsDisplayed()

        // Edit and back actions live in the fixed header.
        composeRule.onNodeWithText("Edit").performClick()
        assertTrue(edited)
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(backed)

        // "We met today" opens the optional-note dialog and passes the trimmed note.
        composeRule.onNodeWithText("We met today").performScrollTo().performClick()
        composeRule.onNodeWithText("Log meeting").assertIsDisplayed()
        composeRule.onNodeWithTag("meeting_note_field").performTextInput("  Coffee catch-up  ")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(1, meetingCalls)
        assertEquals("Coffee catch-up", loggedNote)

        // Saving without a note logs the meeting with a null note.
        composeRule.onNodeWithText("We met today").performScrollTo().performClick()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(2, meetingCalls)
        assertNull(loggedNote)
    }

    @Test
    fun contactDetailHidesEmptySectionsAndUnsupportedServerFeatures() {
        var loggedMeetings = 0
        val forces = mutableListOf<Boolean>()
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                ContactDetailScreen(
                    contact = ContactDto(id = "c3", name = "Sam Rivera"),
                    detail = ContactDetailUiState(
                        contactId = "c3",
                        history = sampleHistory(),
                        historySupported = false,
                        meetingsSupported = false,
                    ),
                    today = today,
                    onBack = {},
                    onEdit = {},
                    onLoadDetail = { force -> forces.add(force) },
                    onLogMeeting = { loggedMeetings += 1 },
                    onFetchPhoto = {},
                    onPickPhoto = { _, _ -> },
                    onRemovePhoto = {},
                    onRecordCashPayment = {},
                    onTheyPaidForMe = {},
                    photoSupported = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sam Rivera").assertIsDisplayed()
        composeRule.onNodeWithText("Not yet").assertIsDisplayed()
        composeRule.onNodeWithText("Together, 90 days").assertDoesNotExist()
        composeRule.onNodeWithText("ABOUT").assertDoesNotExist()
        composeRule.onNodeWithText("NOTES").assertDoesNotExist()
        composeRule.onNodeWithText("HISTORY").assertDoesNotExist()
        composeRule.onNodeWithText("We met today").assertDoesNotExist()
        composeRule.onNodeWithText("Add photo").assertDoesNotExist()
        composeRule.onNodeWithText("Change photo").assertDoesNotExist()
        composeRule.onNodeWithText("Remove photo").assertDoesNotExist()
        composeRule.onNodeWithText("Studio session").assertDoesNotExist()
        composeRule.onNodeWithText("MONEY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Settled").assertIsDisplayed()
        assertEquals(0, loggedMeetings)
        assertEquals(listOf(false), forces)
    }

    @Test
    fun contactDetailShowsPhotoErrorUploadingAndHistoryRetry() {
        val forces = mutableListOf<Boolean>()
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                ContactDetailScreen(
                    contact = ContactDto(id = "c1", name = "Alex Kim"),
                    detail = ContactDetailUiState(
                        contactId = "c1",
                        historyError = "Couldn't load history.",
                    ),
                    today = today,
                    onBack = {},
                    onEdit = {},
                    onLoadDetail = { force -> forces.add(force) },
                    onLogMeeting = {},
                    onFetchPhoto = {},
                    onPickPhoto = { _, _ -> },
                    onRemovePhoto = {},
                    onRecordCashPayment = {},
                    onTheyPaidForMe = {},
                    photoSupported = true,
                    photoUploading = true,
                    photoError = "Photo is too large.",
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Saving photo\u2026").assertIsDisplayed()
        composeRule.onNodeWithText("Photo is too large.").assertIsDisplayed()
        composeRule.onNodeWithText("Add photo").assertDoesNotExist()
        composeRule.onNodeWithText("Change photo").assertDoesNotExist()
        composeRule.onNodeWithText("AK").assertIsDisplayed()

        composeRule.onNodeWithText("HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Couldn't load history.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false, true), forces)
    }

    @Test
    fun contactDetailShowsHistoryLoadingAndMissingContactState() {
        var contactState by mutableStateOf<ContactDto?>(ContactDto(id = "c1", name = "Alex Kim"))
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                ContactDetailScreen(
                    contact = contactState,
                    detail = ContactDetailUiState(contactId = "c1", historyLoading = true),
                    today = today,
                    onBack = {},
                    onEdit = {},
                    onLoadDetail = {},
                    onLogMeeting = {},
                    onFetchPhoto = {},
                    onPickPhoto = { _, _ -> },
                    onRemovePhoto = {},
                    onRecordCashPayment = {},
                    onTheyPaidForMe = {},
                    photoSupported = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("HISTORY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Loading\u2026").assertIsDisplayed()
        composeRule.onNodeWithText("Add photo").assertDoesNotExist()
        composeRule.onNodeWithText("We met today").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { contactState = null }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Contact not found").assertIsDisplayed()
        composeRule.onNodeWithText("Edit").assertDoesNotExist()
        composeRule.onNodeWithText("We met today").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    @Test
    fun contactEditSheetEditsProfileAndUsesDatePickers() {
        var savedId: String? = null
        var savedDraft: ContactProfileDraft? = null
        val contact = ContactDto(
            id = "c1",
            name = "Alex Kim",
            note = "Brother",
            balanceSatang = 0L,
            relationship = "Friend",
            howMet = "Book club",
            firstMetOn = "2024-05-01",
            birthday = "1990-03-12",
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxWidth().background(EverythingThemeTokens.colors.sheet)) {
                    MoneyContactSheetContent(
                        sheet = ContactSheetState(contact = contact, draftId = "draft-1"),
                        today = today,
                        onSaveContact = { id, draft ->
                            savedId = id
                            savedDraft = draft
                        },
                        onDeleteContact = {},
                        onSaveOwe = { _, _, _, _, _, _ -> },
                        onDeleteOwe = { _, _ -> },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("contact_name_field").assertTextContains("Alex Kim")
        composeRule.onNodeWithTag("contact_relationship_field").assertTextContains("Friend")
        composeRule.onNodeWithText("Family").performClick()
        composeRule.onNodeWithTag("contact_relationship_field").assertTextContains("Family")
        composeRule.onNodeWithTag("contact_relationship_field").performTextReplacement("Cousin")
        composeRule.onNodeWithTag("contact_how_met_field").performScrollTo().performTextReplacement("Running club")
        composeRule.onNodeWithTag("contact_notes_field").performScrollTo().performTextReplacement("Likes ramen")

        // Existing date picker opens and confirms the stored dates unchanged.
        composeRule.onNodeWithContentDescription("First met: 1 May 2024").performScrollTo().performClick()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Birthday: 12 Mar 1990").performScrollTo().performClick()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Save person").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("c1", savedId)
        val draft = savedDraft
        assertNotNull(draft)
        assertEquals("Alex Kim", draft?.name)
        assertEquals("Likes ramen", draft?.note)
        assertEquals("Cousin", draft?.relationship)
        assertEquals("Running club", draft?.howMet)
        assertEquals("2024-05-01", draft?.firstMetOn)
        assertEquals("1990-03-12", draft?.birthday)
    }

    @Test
    fun contactEditSheetClearsOptionalFieldsOnSave() {
        var savedDraft: ContactProfileDraft? = null
        val contact = ContactDto(
            id = "c2",
            name = "Taylor Park",
            note = "Shared cab",
            balanceSatang = 0L,
            relationship = "Family",
            howMet = "Book swap",
            firstMetOn = "2023-06-15",
            birthday = "1988-11-02",
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxWidth().background(EverythingThemeTokens.colors.sheet)) {
                    MoneyContactSheetContent(
                        sheet = ContactSheetState(contact = contact, draftId = "draft-2"),
                        today = today,
                        onSaveContact = { _, draft -> savedDraft = draft },
                        onDeleteContact = {},
                        onSaveOwe = { _, _, _, _, _, _ -> },
                        onDeleteOwe = { _, _ -> },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Tapping the selected relationship chip toggles it off.
        composeRule.onNode(hasText("Family") and !hasSetTextAction()).performClick()
        composeRule.onNodeWithTag("contact_how_met_field").performScrollTo().performTextReplacement("")
        composeRule.onNodeWithTag("contact_notes_field").performScrollTo().performTextReplacement("")
        composeRule.onNodeWithContentDescription("Clear First met").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Clear Birthday").performScrollTo().performClick()
        composeRule.onNodeWithText("Save person").performScrollTo().performClick()
        composeRule.waitForIdle()
        val draft = savedDraft
        assertNotNull(draft)
        assertNull(draft?.note)
        assertNull(draft?.relationship)
        assertNull(draft?.howMet)
        assertNull(draft?.firstMetOn)
        assertNull(draft?.birthday)
    }

    @Test
    fun contactsListShowsCachedPhotoAvatarAndInitialsFallback() {
        val root = Files.createTempDirectory("crm-avatar-test").toFile()
        try {
            val cache = ContactPhotoCache(root)
            assertTrue(cache.write("c-photo", "v1", inventedJpeg()))
            val contacts = listOf(
                ContactDto(id = "c-photo", name = "Jordan Lee", hasPhoto = true, photoUpdatedAt = "v1"),
                ContactDto(id = "c-plain", name = "Taylor Park"),
            )
            composeRule.setContent {
                EverythingTheme(darkTheme = false) {
                    EverythingApp(
                        state = MainUiState(
                            config = demoConfig,
                            navStack = NavStack.Home.push(NavRoute.Contacts),
                            moneyOwes = MoneyOwesUiState(contacts = contacts, photoCacheEpoch = 1L),
                            nowInstant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant(),
                        ),
                        actions = EverythingAppActions(),
                        photoCache = cache,
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("contact_avatar_photo", useUnmergedTree = true)
                    .fetchSemanticsNodes().size == 1
            }
            composeRule.onNodeWithText("Taylor Park").assertIsDisplayed()
            composeRule.onNodeWithText("TP").assertIsDisplayed()
            composeRule.onNodeWithText("JL").assertDoesNotExist()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun blockEditorShowsExistingPeopleAddsSelectsRemovesAndCreates() {
        val blockDate = LocalDate.of(2027, 1, 12)
        val existing = PlanBlockDto(
            id = "b-1",
            title = "Studio catch-up",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T11:00:00+07:00",
            date = "2027-01-12",
            people = listOf(
                BlockPersonDto("c-1", "Alex Old"),
                BlockPersonDto("c-ghost", "Old Friend"),
            ),
        )
        val contacts = listOf(
            ContactDto(id = "c-1", name = "Alex Kim"),
            ContactDto(id = "c-2", name = "Sam Rivera"),
        )
        var saved: BlockDraft? = null
        var createdName: String? = null
        var createdClientId: String? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = existing,
                        initialDraft = BlockDraft(
                            title = existing.title,
                            date = blockDate,
                            startTime = LocalTime.of(10, 0),
                            durationMinutes = 60,
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = blockDate,
                    onSave = { _, draft -> saved = draft },
                    onRemove = {},
                    contacts = contacts,
                    onCreateContact = { name, clientId ->
                        createdName = name
                        createdClientId = clientId
                        Result.success(ContactDto(id = "c-new", name = name))
                    },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("EDIT BLOCK").assertIsDisplayed()
        composeRule.onNodeWithText("WITH").assertIsDisplayed()
        // The contact's current name wins over the stale name stored on the old block.
        composeRule.onNodeWithText("Alex Kim").assertIsDisplayed()
        composeRule.onNodeWithText("Alex Old").assertDoesNotExist()
        // People not in the contacts list fall back to the block's stored name.
        composeRule.onNodeWithText("Old Friend").assertIsDisplayed()

        // Adding an existing contact from the picker attaches a chip.
        composeRule.onNodeWithText("+ Add").performClick()
        composeRule.onNodeWithText("Add person to block").assertIsDisplayed()
        composeRule.onNodeWithText("Sam Rivera").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Sam Rivera").fetchSemanticsNodes().isNotEmpty()
        }

        // Removing a person chip detaches it.
        composeRule.onNodeWithContentDescription("Remove Old Friend").performClick()
        composeRule.onNodeWithText("Old Friend").assertDoesNotExist()

        // Creating a new contact from the picker and attaching it.
        composeRule.onNodeWithText("+ Add").performClick()
        composeRule.onNodeWithTag("contact_picker_new_name").performTextInput("Nora Quinn")
        composeRule.onNodeWithText("Add").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Nora Quinn").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("Nora Quinn", createdName)
        assertTrue(!createdClientId.isNullOrBlank())

        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("c-1", "c-2", "c-new"), saved?.contactIds)
    }

    @Test
    fun blockEditorClearsPeopleOnSaveAndHidesWithRowForEvents() {
        val blockDate = LocalDate.of(2027, 1, 12)
        val existing = PlanBlockDto(
            id = "b-2",
            title = "Coffee",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T11:00:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-1", "Alex Kim")),
        )
        var saved: BlockDraft? = null
        var eventMode by mutableStateOf(false)
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                if (eventMode) {
                    BlockSheetContent(
                        sheet = BlockSheetState(
                            existing = null,
                            mode = BlockSheetMode.EVENT,
                            initialDraft = BlockDraft(
                                title = "Offsite",
                                date = blockDate,
                                startTime = LocalTime.of(14, 0),
                                durationMinutes = 60,
                                contactIds = listOf("c-1"),
                            ),
                        ),
                        openTasks = emptyList(),
                        paraChoices = emptyList(),
                        today = blockDate,
                        onSave = { _, _ -> },
                        onRemove = {},
                        contacts = listOf(ContactDto(id = "c-1", name = "Alex Kim")),
                    )
                } else {
                    BlockSheetContent(
                        sheet = BlockSheetState(
                            existing = existing,
                            initialDraft = BlockDraft(
                                title = existing.title,
                                date = blockDate,
                                startTime = LocalTime.of(10, 0),
                                durationMinutes = 60,
                            ),
                        ),
                        openTasks = emptyList(),
                        paraChoices = emptyList(),
                        today = blockDate,
                        onSave = { _, draft -> saved = draft },
                        onRemove = {},
                        contacts = listOf(ContactDto(id = "c-1", name = "Alex Kim")),
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Remove Alex Kim").performClick()
        composeRule.onNodeWithText("Alex Kim").assertDoesNotExist()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), saved?.contactIds)

        composeRule.runOnIdle { eventMode = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("NEW EVENT").assertIsDisplayed()
        composeRule.onNodeWithText("WITH").assertDoesNotExist()
        composeRule.onNodeWithText("+ Add").assertDoesNotExist()
    }

    @Test
    fun blockPeopleLinesShowOnAgendaAndTimelineAndStayOffShortBlocks() {
        val blockA = PlanBlockDto(
            id = "a",
            title = "Coffee",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T10:30:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-1", "Alex Kim"), BlockPersonDto("c-2", "Sam Rivera")),
        )
        val blockB = PlanBlockDto(
            id = "b",
            title = "Lunch",
            startIso = "2027-01-12T12:00:00+07:00",
            endIso = "2027-01-12T13:00:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-3", "Jordan Blake")),
        )
        val shortBlock = PlanBlockDto(
            id = "short",
            title = "Call",
            startIso = "2027-01-12T09:00:00+07:00",
            endIso = "2027-01-12T09:30:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-4", "Taylor Park")),
        )
        val longBlock = PlanBlockDto(
            id = "long",
            title = "Studio",
            startIso = "2027-01-12T14:00:00+07:00",
            endIso = "2027-01-12T15:00:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-5", "Morgan Cruz")),
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                Column {
                    AgendaBlockItemRow(
                        row = AgendaRow.BlockRow(
                            block = blockA,
                            timeLabel = "10:00",
                            sortStartMs = 0L,
                            endMs = 1L,
                            projectLabel = null,
                        ),
                        onClick = {},
                    )
                    TimelineBlockCard(
                        block = blockB,
                        projectLabel = null,
                        modifier = Modifier.size(width = 200.dp, height = 50.dp),
                        onClick = {},
                    )
                    Box(modifier = Modifier.size(width = 300.dp, height = 80.dp)) {
                        DraggableTimelineBlock(
                            block = shortBlock,
                            projectLabel = null,
                            origStartMin = 0,
                            origEndMin = 30,
                            leftDp = 0.dp,
                            colWidth = 200.dp,
                            hourHeightDp = 60.dp,
                            hourHeightPx = 60f,
                            onClick = {},
                            onMoveOrResize = {},
                        )
                    }
                    Box(modifier = Modifier.size(width = 300.dp, height = 120.dp)) {
                        DraggableTimelineBlock(
                            block = longBlock,
                            projectLabel = null,
                            origStartMin = 0,
                            origEndMin = 60,
                            leftDp = 0.dp,
                            colWidth = 200.dp,
                            hourHeightDp = 60.dp,
                            hourHeightPx = 60f,
                            onClick = {},
                            onMoveOrResize = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Coffee").assertIsDisplayed()
        composeRule.onNodeWithText("10:00").assertIsDisplayed()
        composeRule.onNodeWithText("with Alex, Sam").assertIsDisplayed()
        composeRule.onNodeWithText("Lunch").assertIsDisplayed()
        composeRule.onNodeWithText("with Jordan").assertIsDisplayed()
        // A 30-minute block is too short to show the people line; a 60-minute one fits it.
        composeRule.onNodeWithText("Call").assertExists()
        composeRule.onNodeWithText("with Taylor").assertDoesNotExist()
        composeRule.onNodeWithText("Studio").assertExists()
        composeRule.onNodeWithText("with Morgan").assertExists()
        assertFalse(shortBlock.people.isEmpty())
        assertFalse(longBlock.people.isEmpty())
    }
}
