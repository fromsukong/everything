package com.fromsukong.everything

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyJson
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthPayeeDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatMonthLabel
import com.fromsukong.everything.money.formatShortMonth
import com.fromsukong.everything.money.formatStatementDate
import com.fromsukong.everything.money.formatTodayMoneySummary
import com.fromsukong.everything.money.formatTxDateShort
import com.fromsukong.everything.money.moneyErrorMessage
import com.fromsukong.everything.money.parseBahtToSatang
import com.fromsukong.everything.money.shiftMonthKey
import com.fromsukong.everything.money.spaceToMoneyParam
import java.io.IOException
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyMonthTest {
    @Test
    fun formatsBahtAndDates() {
        assertEquals("฿1,234", formatBaht(123_400))
        assertEquals("฿1,234.50", formatBaht(123_450))
        assertEquals("-฿50", formatBaht(-5_000))
        assertEquals("+฿80.05", formatBaht(8_005, showPlus = true))
        assertEquals("฿0", formatBaht(0))

        assertEquals("Jan 2027", formatMonthLabel("2027-01"))
        assertEquals("Jan", formatShortMonth("2027-01"))
        assertEquals("2026-12", shiftMonthKey("2027-01", -1))
        assertEquals("2027-01", shiftMonthKey("2026-12", 1))
        assertEquals("31 Dec", formatStatementDate("2026-12-31"))
        // 2027-01-01T18:00:00Z == 2027-01-02T01:00:00+07:00
        assertEquals("2 Jan", formatTxDateShort("2027-01-01T18:00:00Z"))
    }

    @Test
    fun parsesBahtInputsSafely() {
        assertEquals(25_000_00L, parseBahtToSatang("25,000"))
        assertEquals(1_234_50L, parseBahtToSatang("฿1,234.5"))
        assertEquals(99_99L, parseBahtToSatang("99.99"))
        assertEquals(0L, parseBahtToSatang("0"))
        assertNull(parseBahtToSatang(""))
        assertNull(parseBahtToSatang("-100"))
        assertNull(parseBahtToSatang("12.345"))
        assertNull(parseBahtToSatang("abc"))
    }

    @Test
    fun mapsSpacesAndErrorsWithoutEchoingBodies() {
        assertEquals("personal", spaceToMoneyParam(SpaceSelection.Personal))
        assertEquals("all", spaceToMoneyParam(SpaceSelection.All))
        assertEquals("proj-a", spaceToMoneyParam(SpaceSelection.Project("proj-a")))

        val authMsg = moneyErrorMessage(HttpStatusException(403, "SECRET_BODY"))
        assertFalse(authMsg.contains("SECRET_BODY"))
        assertTrue(authMsg.contains("money access"))

        val offlineMsg = moneyErrorMessage(IOException("timeout"))
        assertTrue(offlineMsg.contains("connection"))

        val missingMsg = moneyErrorMessage(HttpStatusException(404, "SECRET"))
        assertFalse(missingMsg.contains("SECRET"))
    }

    @Test
    fun buildsTodaySummaryAndRoundTripsJson() {
        assertNull(formatTodayMoneySummary(null))
        assertNull(formatTodayMoneySummary(MoneyMonthDto(month = "2027-01", space = "personal")))

        val withBudget = MoneyMonthDto(
            month = "2027-01",
            space = "personal",
            budgetSatang = 1_000_000,
            spentSatang = 320_000,
            leftSatang = 680_000,
            statementThrough = "2026-12-31",
            history = listOf(MoneyHistoryPointDto("2027-01", 320_000)),
            payees = listOf(MoneyMonthPayeeDto("EXAMPLE SHOP", 2, 120_000)),
            transactions = listOf(
                MoneyMonthTxDto(
                    id = "notif:1",
                    occurredAt = "2027-01-02T10:00:00+07:00",
                    amountSatang = -120_000,
                    name = "EXAMPLE SHOP",
                    note = "lunch",
                    treatment = "spend",
                    space = "personal",
                    provisional = true,
                ),
            ),
        )
        val encoded = MoneyJson.encodeToString(withBudget)
        val decoded = MoneyJson.decodeFromString<MoneyMonthDto>(encoded)
        assertEquals(withBudget, decoded)

        val display = formatTodayMoneySummary(decoded)
        assertNotNull(display)
        assertEquals("฿6,800 left", display?.primary)
        assertEquals("statement to 31 Dec", display?.subtitle)
        assertFalse(display?.isOverBudget == true)

        val overBudget = decoded.copy(spentSatang = 1_200_000, leftSatang = -200_000)
        val overDisplay = formatTodayMoneySummary(overBudget)
        assertEquals("฿2,000 over", overDisplay?.primary)
        assertTrue(overDisplay?.isOverBudget == true)

        val noBudget = decoded.copy(budgetSatang = null, leftSatang = null)
        assertEquals("฿3,200 spent", formatTodayMoneySummary(noBudget)?.primary)
    }
}
