package com.fromsukong.everything

import android.provider.CalendarContract
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventPeopleKey
import com.fromsukong.everything.calendar.EventPersonDto
import com.fromsukong.everything.calendar.formatEventStartIso
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.TxOweViewDto
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.EventPeopleUiState
import com.fromsukong.everything.ui.EventSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.ZonedDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MoneyOwedAndPeopleScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "phone-demo",
    )

    private val demoProjects = listOf(
        ParaItemDto(id = "proj-a", slug = "project-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private val demoContacts = listOf(
        ContactDto(id = "c-1", name = "Alex", note = "Brother", balanceSatang = 6_000L),
        ContactDto(id = "c-2", name = "Sam", note = "Coffee club", balanceSatang = -4_000L),
        ContactDto(id = "c-3", name = "Jordan", balanceSatang = 0L),
    )

    private val splitTx = MoneyMonthTxDto(
        id = "tx-split-1",
        occurredAt = "2027-01-02T12:15:00+07:00",
        amountSatang = -12_000L,
        myAmountSatang = -6_000L,
        name = "Sample Noodle Shop",
        note = "lunch",
        treatment = "spend",
        space = "personal",
        provisional = false,
        owes = listOf(
            TxOweViewDto(
                id = "owe-1",
                contactId = "c-1",
                contactName = "Alex",
                kind = OweKind.THEY_OWE,
                amountSatang = 6_000L,
            ),
        ),
    )

    private val demoMonth = MoneyMonthDto(
        month = "2027-01",
        space = "personal",
        budgetSatang = 2_500_000L,
        spentSatang = 680_000L,
        leftSatang = 1_820_000L,
        owedToMeSatang = 6_000L,
        iOweSatang = 4_000L,
        statementThrough = "2026-12-31",
        history = listOf(
            MoneyHistoryPointDto("2026-11", 1_900_000L),
            MoneyHistoryPointDto("2026-12", 1_780_000L),
            MoneyHistoryPointDto("2027-01", 680_000L),
        ),
        transactions = listOf(
            splitTx,
            MoneyMonthTxDto(
                id = "tx-2",
                occurredAt = "2027-01-01T09:00:00+07:00",
                amountSatang = -4_500L,
                myAmountSatang = -4_500L,
                name = "Sample Cafe",
                treatment = "spend",
                space = "personal",
            ),
        ),
    )

    private fun capture(name: String, dark: Boolean, state: MainUiState, scrollToText: String? = null) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        if (scrollToText != null) {
            composeRule.onNodeWithText(scrollToText).performScrollTo()
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun moneyState(selectedTx: MoneyMonthTxDto? = null): MainUiState = MainUiState(
        config = demoConfig,
        navStack = NavStack.Home.push(NavRoute.Money),
        paraItems = demoProjects,
        moneyAccessGranted = true,
        moneyApps = listOf(BankAppEntry("com.example.bank", "Example Bank", suggested = true, enabled = true)),
        moneyMonthKey = "2027-01",
        moneyMonth = demoMonth,
        selectedMoneyTx = selectedTx,
        moneyOwes = MoneyOwesUiState(contacts = demoContacts),
        nowInstant = Instant.parse("2027-01-02T06:00:00Z"),
    )

    private fun eventState(): MainUiState {
        val startMs = ZonedDateTime.of(2027, 1, 2, 12, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val endMs = ZonedDateTime.of(2027, 1, 2, 13, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val cal = DeviceCalendarInfo(
            id = 7L,
            displayName = "Life",
            accountName = "sample@example.invalid",
            color = 0xFFE0762B.toInt(),
            visible = true,
            accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER,
        )
        val ev = DeviceCalendarEvent(
            id = 42L,
            calendarId = 7L,
            calendarName = "Life",
            color = 0xFFE0762B.toInt(),
            title = "Lunch with brother",
            startEpochMs = startMs,
            endEpochMs = endMs,
            allDay = false,
        )
        val key = EventPeopleKey(
            calendarKey = "phone-demo:7",
            eventId = 42L,
            startIso = formatEventStartIso(startMs, allDay = false),
        )
        return MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Time),
            paraItems = demoProjects,
            deviceCalendars = listOf(cal),
            eventSheet = EventSheetState(event = ev, calendar = cal),
            moneyOwes = MoneyOwesUiState(contacts = demoContacts),
            eventPeople = EventPeopleUiState(
                supported = true,
                byEvent = mapOf(
                    key to listOf(
                        EventPersonDto("c-1", "Alex"),
                        EventPersonDto("c-2", "Sam"),
                    ),
                ),
            ),
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        )
    }

    @Test
    fun splitSheetLight() = capture("money_split_sheet_light", dark = false, state = moneyState(splitTx))

    @Test
    fun splitSheetDark() = capture("money_split_sheet_dark", dark = true, state = moneyState(splitTx))

    @Test
    fun owedSectionLight() = capture("money_owed_section_light", dark = false, state = moneyState(), scrollToText = "Sample Cafe")

    @Test
    fun owedSectionDark() = capture("money_owed_section_dark", dark = true, state = moneyState(), scrollToText = "Sample Cafe")

    @Test
    fun eventPeopleSheetLight() = capture("event_people_sheet_light", dark = false, state = eventState())

    @Test
    fun eventPeopleSheetDark() = capture("event_people_sheet_dark", dark = true, state = eventState())
}
