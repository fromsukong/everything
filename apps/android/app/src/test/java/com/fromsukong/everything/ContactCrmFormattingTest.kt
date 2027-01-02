package com.fromsukong.everything

import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.money.ContactHistoryEntryDto
import com.fromsukong.everything.money.contactInitials
import com.fromsukong.everything.money.formatBirthdayCountdown
import com.fromsukong.everything.money.formatBirthdayDisplay
import com.fromsukong.everything.money.formatBlockPeopleFirstNames
import com.fromsukong.everything.money.formatBlockPeopleLine
import com.fromsukong.everything.money.formatContactHistoryMeta
import com.fromsukong.everything.money.formatContactHistoryTitle
import com.fromsukong.everything.money.formatLastMetFigure
import com.fromsukong.everything.money.formatLastMetLabel
import com.fromsukong.everything.money.formatTogetherMinutes
import com.fromsukong.everything.money.parseContactBirthday
import com.fromsukong.everything.money.resolveBirthdayForYear
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactCrmFormattingTest {
    private val today = LocalDate.of(2027, 1, 2)

    @Test
    fun initialsUseFirstTwoWordsAndFallbackToQuestionMark() {
        assertEquals("JL", contactInitials("Jordan Lee"))
        assertEquals("A", contactInitials("Alex"))
        assertEquals("MC", contactInitials("  Morgan   Cruz  "))
        assertEquals("?", contactInitials("   "))
    }

    @Test
    fun lastMetWordingCoversNeverTodayYesterdayAndDaysAgo() {
        assertNull(parseContactBirthday(""))
        assertEquals("Not met yet", formatLastMetLabel(null, today))
        assertEquals("Not met yet", formatLastMetLabel("not-a-date", today))
        assertEquals("Met today", formatLastMetLabel("2027-01-02", today))
        assertEquals("Met yesterday", formatLastMetLabel("2027-01-01", today))
        assertEquals("Met 3 days ago", formatLastMetLabel("2026-12-30", today))
        assertEquals("Met 30 days ago", formatLastMetLabel("2026-12-03", today))

        assertEquals("Not yet", formatLastMetFigure(null, today))
        assertEquals("Today", formatLastMetFigure("2027-01-02", today))
        assertEquals("Yesterday", formatLastMetFigure("2027-01-01", today))
        assertEquals("3 days ago", formatLastMetFigure("2026-12-30", today))
    }

    @Test
    fun togetherMinutesFormatCompactly() {
        assertNull(formatTogetherMinutes(null))
        assertNull(formatTogetherMinutes(-1L))
        assertEquals("0m", formatTogetherMinutes(0L))
        assertEquals("45m", formatTogetherMinutes(45L))
        assertEquals("1h", formatTogetherMinutes(60L))
        assertEquals("1h 30m", formatTogetherMinutes(90L))
        assertEquals("6h 5m", formatTogetherMinutes(365L))
    }

    @Test
    fun birthdayParsesResolvesDisplaysAndCountsDown() {
        val full = parseContactBirthday("1990-03-12")
        assertEquals(3, full?.month)
        assertEquals(12, full?.day)
        assertEquals(1990, full?.year)
        val short = parseContactBirthday("03-12")
        assertEquals(3, short?.month)
        assertEquals(12, short?.day)
        assertNull(short?.year)
        assertNull(parseContactBirthday("02-30"))
        assertNull(parseContactBirthday("13-01"))

        // Feb 29 falls on Mar 1 in non-leap years.
        assertEquals(LocalDate.of(2027, 3, 1), resolveBirthdayForYear(2, 29, 2027))
        assertEquals(LocalDate.of(2028, 2, 29), resolveBirthdayForYear(2, 29, 2028))

        assertEquals("12 Mar 1990", formatBirthdayDisplay("1990-03-12"))
        assertEquals("12 Mar", formatBirthdayDisplay("03-12"))
        assertNull(formatBirthdayDisplay("bad"))

        assertEquals("Birthday today", formatBirthdayCountdown("01-02", today))
        assertEquals("Birthday tomorrow", formatBirthdayCountdown("1990-01-03", today))
        assertEquals("Birthday in 8 days", formatBirthdayCountdown("1990-01-10", today))
        assertEquals("Birthday in 30 days", formatBirthdayCountdown("02-01", today))
        assertNull(formatBirthdayCountdown("02-02", today))
        // Year wrap: next Jan 1 is one day after Dec 31.
        assertEquals("Birthday tomorrow", formatBirthdayCountdown("1990-01-01", LocalDate.of(2026, 12, 31)))
        // Feb 29 in a non-leap year resolves to Mar 1, too far away from Jan 2 for a countdown.
        assertNull(formatBirthdayCountdown("02-29", today))
        assertEquals("Birthday in 19 days", formatBirthdayCountdown("02-29", LocalDate.of(2027, 2, 10)))
        assertEquals("Birthday tomorrow", formatBirthdayCountdown("02-29", LocalDate.of(2027, 2, 28)))
    }

    @Test
    fun blockPeopleLineAndHistoryHelpersUseFriendlyText() {
        val people = listOf(
            BlockPersonDto("c-1", "Jordan Lee"),
            BlockPersonDto("c-2", "Taylor"),
            BlockPersonDto("c-3", ""),
        )
        assertEquals("Jordan, Taylor", formatBlockPeopleFirstNames(people))
        assertEquals("with Jordan, Taylor", formatBlockPeopleLine(people))
        assertNull(formatBlockPeopleLine(emptyList()))
        assertNull(formatBlockPeopleLine(listOf(BlockPersonDto("c-3", " "))))

        val entry = ContactHistoryEntryDto(
            id = "h-1",
            date = "2026-12-30",
            startIso = "2026-12-30T09:00:00+07:00",
            minutes = 90L,
            title = "Studio session",
            source = "block",
        )
        assertEquals("Studio session", formatContactHistoryTitle(entry))
        assertEquals("30 Dec · Time block · 1h 30m", formatContactHistoryMeta(entry))
        assertEquals("Calendar", formatContactHistoryMeta(entry.copy(source = "event", minutes = null, title = "")).let {
            formatContactHistoryTitle(entry.copy(source = "event", title = ""))
        })
        assertEquals("Meeting", formatContactHistoryTitle(entry.copy(source = "log", title = " ")))
        // Redaction: history and meeting request string forms never expose private text.
        assertEquals(false, entry.toString().contains("Studio session"))
        assertEquals(false, com.fromsukong.everything.money.ContactMeetingRequest("2027-01-02", "Private note").toString().contains("Private note"))
    }
}
