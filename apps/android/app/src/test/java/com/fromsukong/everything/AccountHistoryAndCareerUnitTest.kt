package com.fromsukong.everything

import com.fromsukong.everything.career.CAREER_MAX_AMOUNT_SATANG
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerSummaryDto
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.career.SalaryStepPoint
import com.fromsukong.everything.career.buildSalaryStepPoints
import com.fromsukong.everything.career.careerErrorMessage
import com.fromsukong.everything.career.defaultCareerPayEffectiveDate
import com.fromsukong.everything.career.findCurrentCareerRole
import com.fromsukong.everything.career.formatCareerDateRange
import com.fromsukong.everything.career.formatCareerDuration
import com.fromsukong.everything.career.formatCareerPayDate
import com.fromsukong.everything.career.formatChangePercent
import com.fromsukong.everything.career.formatCompactBaht
import com.fromsukong.everything.career.formatExpectedLastDay
import com.fromsukong.everything.career.formatSatangForInput
import com.fromsukong.everything.career.isCareerRoleCurrent
import com.fromsukong.everything.career.parseCareerBahtToSatang
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.domain.HistoryEntryKind
import com.fromsukong.everything.domain.buildAccountHistory
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.PutProfileRequest
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.profile.formatProfileSummary
import com.fromsukong.everything.profile.profileErrorMessage
import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountHistoryAndCareerUnitTest {
    @Test
    fun parseCareerBahtToSatangUsesExactIntegerMathAndRejectsInvalidValues() {
        assertEquals(6_500_000L, parseCareerBahtToSatang("65000"))
        assertEquals(6_500_000L, parseCareerBahtToSatang("65,000"))
        assertEquals(6_500_000L, parseCareerBahtToSatang("฿65,000"))
        assertEquals(6_500_050L, parseCareerBahtToSatang("65000.5"))
        assertEquals(6_500_025L, parseCareerBahtToSatang("65,000.25"))
        assertEquals(1L, parseCareerBahtToSatang("0.01"))
        assertEquals(CAREER_MAX_AMOUNT_SATANG, parseCareerBahtToSatang("100000000000"))

        assertNull(parseCareerBahtToSatang(""))
        assertNull(parseCareerBahtToSatang("   "))
        assertNull(parseCareerBahtToSatang("0"))
        assertNull(parseCareerBahtToSatang("0.00"))
        assertNull(parseCareerBahtToSatang("-5000"))
        assertNull(parseCareerBahtToSatang("5000.123"))
        assertNull(parseCareerBahtToSatang("abc"))
        assertNull(parseCareerBahtToSatang("100000000001"))
    }

    @Test
    fun formatSatangForInputAndCompactBahtAvoidFloats() {
        assertEquals("", formatSatangForInput(0L))
        assertEquals("65000", formatSatangForInput(6_500_000L))
        assertEquals("65000.05", formatSatangForInput(6_500_005L))
        assertEquals("65000.50", formatSatangForInput(6_500_050L))

        assertEquals("฿850", formatCompactBaht(85_000L))
        assertEquals("฿45k", formatCompactBaht(4_500_000L))
        assertEquals("฿1M", formatCompactBaht(100_000_000L))
        assertEquals("฿1.2M", formatCompactBaht(120_000_000L))
    }

    @Test
    fun sensitiveFieldsAreRedactedInToString() {
        val pay = CareerPayDto(
            id = "p1",
            effectiveDate = "2026-01-01",
            monthlySatang = 6_800_000L,
            bonusSatang = 1_500_000L,
            note = "Annual review",
        )
        val payStr = pay.toString()
        assertFalse(payStr.contains("6800000"))
        assertFalse(payStr.contains("1500000"))
        assertFalse(payStr.contains("Annual review"))
        assertTrue(payStr.contains("<redacted>"))

        val role = CareerRoleDto(
            id = "r1",
            company = "Example Corp",
            title = "Senior Builder",
            startDate = "2024-03-01",
            endDate = null,
            notes = "Secret note",
            months = 22,
            pay = listOf(pay),
        )
        val roleStr = role.toString()
        assertFalse(roleStr.contains("Example Corp"))
        assertFalse(roleStr.contains("Senior Builder"))
        assertFalse(roleStr.contains("Secret note"))
        assertTrue(roleStr.contains("<redacted>"))

        val summary = CareerSummaryDto(
            currentMonthlySatang = 6_800_000L,
            firstMonthlySatang = 3_500_000L,
            changePercent = 94L,
            totalMonths = 48L,
        )
        val summaryStr = summary.toString()
        assertFalse(summaryStr.contains("6800000"))
        assertFalse(summaryStr.contains("3500000"))
        assertTrue(summaryStr.contains("<redacted>"))

        val roleReq = PutCareerRoleRequest(
            company = "Example Corp",
            title = "Lead Builder",
            startDate = "2024-03-01",
            notes = "Private note",
        )
        assertFalse(roleReq.toString().contains("Example Corp"))
        assertFalse(roleReq.toString().contains("Lead Builder"))
        assertFalse(roleReq.toString().contains("Private note"))

        val payReq = PutCareerPayRequest(
            effectiveDate = "2026-01-01",
            monthlySatang = 7_000_000L,
            bonusSatang = 500_000L,
            note = "Promotion",
        )
        assertFalse(payReq.toString().contains("7000000"))
        assertFalse(payReq.toString().contains("500000"))
        assertFalse(payReq.toString().contains("Promotion"))

        val step = SalaryStepPoint(effectiveDate = "2026-01-01", monthlySatang = 7_000_000L)
        assertFalse(step.toString().contains("7000000"))

        val profile = ProfileViewDto(
            birthDate = "1996-05-10",
            periods = null,
            name = "Alex Rivera",
            phone = "+1 555 010 0199",
            email = "alex@example.invalid",
            location = "Harbor City",
        )
        val profileStr = profile.toString()
        assertFalse(profileStr.contains("1996-05-10"))
        assertFalse(profileStr.contains("Alex Rivera"))
        assertFalse(profileStr.contains("0199"))
        assertFalse(profileStr.contains("alex@example.invalid"))
        assertFalse(profileStr.contains("Harbor City"))
        assertTrue(profileStr.contains("<redacted>"))

        val profileReq = PutProfileRequest(
            birthDate = TriState.Value("1996-05-10"),
            name = TriState.Value("Alex Rivera"),
            phone = TriState.Value("+1 555 010 0199"),
            email = TriState.Value("alex@example.invalid"),
            location = TriState.Value("Harbor City"),
        )
        val reqStr = profileReq.toString()
        assertFalse(reqStr.contains("1996-05-10"))
        assertFalse(reqStr.contains("Alex Rivera"))
        assertFalse(reqStr.contains("0199"))
        assertFalse(reqStr.contains("alex@example.invalid"))
        assertFalse(reqStr.contains("Harbor City"))
        assertTrue(reqStr.contains("<redacted>"))
    }

    @Test
    fun careerFormattersAndStepPointSortingWork() {
        assertEquals("< 1 mo", formatCareerDuration(0L))
        assertEquals("8 mo", formatCareerDuration(8L))
        assertEquals("2 yr", formatCareerDuration(24L))
        assertEquals("2 yr 4 mo", formatCareerDuration(28L))

        assertEquals("Mar 2024 – Present", formatCareerDateRange("2024-03-01", null))
        assertEquals("Jan 2022 – Feb 2024", formatCareerDateRange("2022-01-15", "2024-02-28"))
        assertEquals(
            "Mar 2024 – Present",
            formatCareerDateRange("2024-03-01", "2027-12-08", LocalDate.of(2027, 1, 2)),
        )
        assertEquals(
            "Jan 2022 – Feb 2024",
            formatCareerDateRange("2022-01-15", "2024-02-28", LocalDate.of(2027, 1, 2)),
        )

        assertEquals("+42%", formatChangePercent(42L))
        assertEquals("0%", formatChangePercent(0L))
        assertEquals("-5%", formatChangePercent(-5L))

        val roles = listOf(
            CareerRoleDto(
                id = "r2",
                company = "Northwind Demo",
                title = "Senior Engineer",
                startDate = "2024-03-01",
                pay = listOf(
                    CareerPayDto(id = "p3", effectiveDate = "2026-01-01", monthlySatang = 6_800_000L),
                    CareerPayDto(id = "p2", effectiveDate = "2024-03-01", monthlySatang = 5_200_000L),
                ),
            ),
            CareerRoleDto(
                id = "r1",
                company = "Contoso Demo",
                title = "Engineer",
                startDate = "2022-01-01",
                endDate = "2024-02-28",
                pay = listOf(
                    CareerPayDto(id = "p1", effectiveDate = "2022-01-01", monthlySatang = 3_500_000L),
                ),
            ),
        )
        val steps = buildSalaryStepPoints(roles)
        assertEquals(listOf("2022-01-01", "2024-03-01", "2026-01-01"), steps.map { it.effectiveDate })
        assertEquals(listOf(3_500_000L, 5_200_000L, 6_800_000L), steps.map { it.monthlySatang })
    }

    @Test
    fun currentRoleFutureLastDayFuturePayAndPayDefaultsWork() {
        val today = LocalDate.of(2027, 1, 2)
        val currentWithLastDay = CareerRoleDto(
            id = "r-future",
            company = "Northwind Studio",
            title = "Product Engineer",
            startDate = "2024-03-01",
            endDate = "2027-12-08",
            pay = listOf(
                CareerPayDto(id = "p-old", effectiveDate = "2024-03-01", monthlySatang = 5_200_000L),
                CareerPayDto(id = "p-future", effectiveDate = "2027-02-08", monthlySatang = 7_400_000L),
            ),
        )
        val pastRole = CareerRoleDto(
            id = "r-past",
            company = "Contoso Labs",
            title = "Engineer",
            startDate = "2022-01-01",
            endDate = "2024-02-28",
        )
        val roles = listOf(pastRole, currentWithLastDay)

        // Current role is found by the server rule, not by a missing end date.
        assertFalse(isCareerRoleCurrent(pastRole, today))
        assertTrue(isCareerRoleCurrent(currentWithLastDay, today))
        assertEquals("r-future", findCurrentCareerRole(roles, today)?.id)
        assertEquals("Expected last day 8 Dec 2027", formatExpectedLastDay(currentWithLastDay, today))
        assertNull(formatExpectedLastDay(pastRole, today))

        // Future pay is listed as "From ..." and the current-rate default ignores it.
        assertEquals("From 8 Feb 2027", formatCareerPayDate("2027-02-08", today))
        assertEquals("2 Jan 2027", formatCareerPayDate("2027-01-02", today))
        assertEquals("1 Mar 2024", formatCareerPayDate("2024-03-01", today))

        // Pay form defaults: role start when no pay yet, otherwise today, never after last day.
        assertEquals(
            "2024-03-01",
            defaultCareerPayEffectiveDate(null, "2024-03-01", null, roleHasPay = false, today = today),
        )
        assertEquals(
            "2027-01-02",
            defaultCareerPayEffectiveDate(null, "2024-03-01", null, roleHasPay = true, today = today),
        )
        assertEquals(
            "2024-02-28",
            defaultCareerPayEffectiveDate(null, "2022-01-01", "2024-02-28", roleHasPay = true, today = today),
        )
        assertEquals(
            "2022-01-01",
            defaultCareerPayEffectiveDate(null, "2022-01-01", "2024-02-28", roleHasPay = false, today = today),
        )
        assertEquals(
            "2026-05-01",
            defaultCareerPayEffectiveDate(
                CareerPayDto(id = "p1", effectiveDate = "2026-05-01", monthlySatang = 5_000_000L),
                "2024-03-01",
                "2027-12-08",
                roleHasPay = true,
                today = today,
            ),
        )
        assertEquals(
            "2027-01-02",
            defaultCareerPayEffectiveDate(null, null, null, roleHasPay = false, today = today),
        )
    }

    @Test
    fun profileSummaryFormatsAgeQuarterRangeAndDaysLeft() {
        val periods = LifePeriodsDto(
            age = 30,
            year = DateSpanDto(start = "2026-09-15", end = "2027-09-14"),
            current = QuarterPeriodDto(number = 2, start = "2026-12-15", end = "2027-03-14"),
        )
        val display = formatProfileSummary(periods, LocalDate.of(2027, 1, 2))
        assertEquals("Age 30 · Q2", display.headline)
        assertEquals("15 Dec 2026 – 14 Mar 2027", display.quarterRange)
        assertEquals("71 days left", display.daysLeftLabel)

        val oneDay = formatProfileSummary(periods, LocalDate.of(2027, 3, 13))
        assertEquals("1 day left", oneDay.daysLeftLabel)

        val lastDay = formatProfileSummary(periods, LocalDate.of(2027, 3, 14))
        assertEquals("Last day", lastDay.daysLeftLabel)
    }

    @Test
    fun errorMessagesHandle403And404AndOffline() {
        assertEquals("Check token money access in Settings.", careerErrorMessage(HttpStatusException(403, "nope")))
        assertEquals("Update the server to use career.", careerErrorMessage(HttpStatusException(404, "missing")))
        assertEquals("Can't reach server.", careerErrorMessage(IOException("offline")))

        assertEquals("Check server token access for profile.", profileErrorMessage(HttpStatusException(403, "nope")))
        assertEquals("Update the server to use profile.", profileErrorMessage(HttpStatusException(404, "missing")))
        assertEquals("Can't reach server.", profileErrorMessage(IOException("offline")))
    }

    @Test
    fun buildAccountHistoryFiltersAndSortsNewestFirst() {
        val goals = listOf(
            GoalDto(id = "g1", title = "Active goal", status = GoalStatus.ACTIVE, targetDate = "2027-02-01"),
            GoalDto(id = "g2", title = "Dropped goal", status = GoalStatus.DROPPED, targetDate = "2026-11-01"),
            GoalDto(id = "g3", title = "Finish marathon", status = GoalStatus.DONE, targetDate = "2026-10-15"),
            GoalDto(id = "g4", title = "Build desk", status = GoalStatus.DONE, startDate = "2026-12-20"),
        )
        val para = listOf(
            ParaItemDto(id = "p1", title = "Active project", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
            ParaItemDto(id = "p2", title = "Health area", type = "area", status = "archived", updatedAt = "2026-12-28T00:00:00Z"),
            ParaItemDto(id = "p3", title = "Home remodel", type = "project", status = "done", updatedAt = "2026-12-01T00:00:00Z"),
            ParaItemDto(id = "p4", title = "Old blog", type = "project", status = "archived", lastActivityAt = "2026-08-10T00:00:00Z"),
        )
        val history = buildAccountHistory(goals, para)
        assertEquals(
            listOf("Build desk", "Home remodel", "Finish marathon", "Old blog"),
            history.map { it.title },
        )
        assertEquals(HistoryEntryKind.GOAL, history[0].kind)
        assertEquals("Project · Done", history[1].statusLabel)
        assertEquals("Project · Archived", history[3].statusLabel)
        assertEquals("Dec 2026", history[0].displayDate)

        assertTrue(buildAccountHistory(listOf(goals[0]), listOf(para[0])).isEmpty())
    }
}
