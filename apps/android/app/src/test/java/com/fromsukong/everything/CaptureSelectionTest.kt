package com.fromsukong.everything

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.money.BankApps
import com.fromsukong.everything.money.CaptureSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CaptureSelectionTest {
    private lateinit var context: Context
    private lateinit var selection: CaptureSelection

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("everything_money_capture", Context.MODE_PRIVATE).edit().clear().commit()
        selection = CaptureSelection(context)
    }

    @Test
    fun installedSuggestedAreWatchedByDefault() {
        val installed = setOf("com.scb.phone", "com.kasikorn.retail.mbanking.wap")
        assertEquals(installed, selection.effective(installed))
        assertTrue(selection.isWatching("com.scb.phone"))
        assertFalse(selection.isWatching("com.example.notes"))
    }

    @Test
    fun disablingSuggestedRemovesItUntilReEnabled() {
        val installed = setOf("com.scb.phone", "com.bbl.mobilebanking")
        selection.setEnabled("com.scb.phone", false)
        assertTrue("com.scb.phone" in selection.disabled())
        assertFalse("com.scb.phone" in selection.effective(installed))
        assertFalse(selection.isWatching("com.scb.phone"))
        assertTrue(selection.extra().isEmpty())

        selection.setEnabled("com.scb.phone", true)
        assertFalse("com.scb.phone" in selection.disabled())
        assertEquals(installed, selection.effective(installed))
        assertTrue(selection.isWatching("com.scb.phone"))
    }

    @Test
    fun extraPackagesAreAddedAndRemoved() {
        val installed = setOf("com.scb.phone")
        selection.setEnabled("com.example.ledger", true)
        assertTrue("com.example.ledger" in selection.extra())
        assertEquals(setOf("com.scb.phone", "com.example.ledger"), selection.effective(installed))
        assertTrue(selection.isWatching("com.example.ledger"))

        selection.setEnabled("com.example.ledger", false)
        assertFalse("com.example.ledger" in selection.extra())
        assertEquals(installed, selection.effective(installed))
        assertFalse(selection.isWatching("com.example.ledger"))
    }

    @Test
    fun effectiveIsInstalledSuggestedMinusDisabledUnionExtra() {
        val prefs = context.getSharedPreferences("everything_money_capture", Context.MODE_PRIVATE)
        prefs.edit()
            .putStringSet("disabled", setOf("com.scb.phone"))
            .putStringSet("extra", setOf("com.example.ledger", "com.scb.phone"))
            .commit()
        assertEquals(
            setOf("com.bbl.mobilebanking", "com.example.ledger", "com.scb.phone"),
            selection.effective(setOf("com.scb.phone", "com.bbl.mobilebanking")),
        )
        assertEquals(18, BankApps.SUGGESTED.size)
        assertEquals(18, BankApps.SUGGESTED.toSet().size)
    }
}
