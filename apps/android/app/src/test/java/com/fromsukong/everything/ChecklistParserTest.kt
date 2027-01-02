package com.fromsukong.everything

import com.fromsukong.everything.domain.parseChecklistDraft
import com.fromsukong.everything.domain.splitPastedChecklistLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChecklistParserTest {
    @Test
    fun parsesCommaSeparatedChecklist() {
        val parsed = parseChecklistDraft("Groceries: milk, eggs, bread")
        assertNotNull(parsed)
        assertEquals("Groceries", parsed?.title)
        assertEquals(listOf("milk", "eggs", "bread"), parsed?.items)
    }

    @Test
    fun parsesMultilineChecklist() {
        val parsed = parseChecklistDraft("Pack bag:\n- charger\n* adapter\npassport\n")
        assertNotNull(parsed)
        assertEquals("Pack bag", parsed?.title)
        assertEquals(listOf("charger", "adapter", "passport"), parsed?.items)
    }

    @Test
    fun parsesColonFollowedBySpaceAndNewline() {
        val parsed = parseChecklistDraft("Errands: \npost office\nbank")
        assertNotNull(parsed)
        assertEquals("Errands", parsed?.title)
        assertEquals(listOf("post office", "bank"), parsed?.items)
    }

    @Test
    fun skipsTimePrefixAndMatchesLaterRealChecklistColon() {
        val parsed = parseChecklistDraft("Trip at 10:00 groceries: snacks, water")
        assertNotNull(parsed)
        assertEquals("Trip at 10:00 groceries", parsed?.title)
        assertEquals(listOf("snacks", "water"), parsed?.items)
        // Digit directly before the colon is rejected by rule.
        assertNull(parseChecklistDraft("Trip at 10:00: snacks, water"))
    }

    @Test
    fun ignoresTimesUrlsSingleItemsAndEmptyLists() {
        assertNull(parseChecklistDraft("Meeting at 10:00"))
        assertNull(parseChecklistDraft("10:00, 11:00"))
        assertNull(parseChecklistDraft("10: 00, 11:00"))
        assertNull(parseChecklistDraft("Check https://example.com, https://example.org"))
        assertNull(parseChecklistDraft("Notes: just one thing"))
        assertNull(parseChecklistDraft(": milk, eggs"))
        assertNull(parseChecklistDraft("Groceries: , ,"))
        assertNull(parseChecklistDraft("Groceries:\n   \n"))
        assertNull(parseChecklistDraft("Buy milk tomorrow"))
    }

    @Test
    fun splitsPastedLines() {
        assertEquals(
            listOf("rice", "soy sauce", "garlic"),
            splitPastedChecklistLines("  rice  \r\n\n- soy sauce\n• garlic\n"),
        )
    }
}
