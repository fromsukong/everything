package com.fromsukong.everything

import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.components.HomeQuickActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStackTest {
    @Test
    fun startsAtHomeRootWithBarVisibleAndBackExits() {
        val stack = NavStack.Home
        assertEquals(listOf(NavRoute.Home), stack.entries)
        assertEquals(NavRoute.Home, stack.top)
        assertEquals(NavRoute.Home, stack.root)
        assertTrue(stack.isRootOnTop)
        assertFalse(stack.shouldInterceptBack())
        assertNull(stack.currentSettingsPage)
        assertEquals(NavStack.Home, stack.pop())
    }

    @Test
    fun bottomBarOnlyVisibleOnFourRootTabs() {
        val roots = listOf(NavRoute.Home, NavRoute.Time, NavRoute.Money, NavRoute.Account)
        for (root in roots) {
            val stack = NavStack.Home.switchTab(root)
            assertTrue("root $root must show bottom bar", stack.isRootOnTop)
            assertEquals(root, stack.top)
            assertEquals(root != NavRoute.Home, stack.shouldInterceptBack())
        }

        val pushedPages = listOf(
            NavRoute.Tasks,
            NavRoute.Habits,
            NavRoute.Goals,
            NavRoute.PeaceOfMind,
            NavRoute.Body,
            NavRoute.Projects,
            NavRoute.ParaDetail("p1"),
            NavRoute.Contacts,
            NavRoute.Places,
            NavRoute.Settings(SettingsPage.CALENDARS),
            NavRoute.Settings(SettingsPage.SERVER),
            NavRoute.Settings(SettingsPage.TRACKING),
        )
        for (root in roots) {
            val base = NavStack(listOf(root))
            for (page in pushedPages) {
                val pushed = base.push(page)
                assertFalse("bar must hide on $page from $root", pushed.isRootOnTop)
                assertTrue("back must intercept on $page from $root", pushed.shouldInterceptBack())
                assertEquals(page, pushed.top)
            }
        }
    }

    @Test
    fun backOrderPopsToOriginThenNonHomeRootsToHomeThenExits() {
        // Account -> Goals -> Back = Account -> Back = Home -> Back = exit
        val onGoalsFromAccount = NavStack.Home
            .switchTab(NavRoute.Account)
            .push(NavRoute.Goals)
        assertEquals(listOf(NavRoute.Account, NavRoute.Goals), onGoalsFromAccount.entries)

        val backToAccount = onGoalsFromAccount.pop()
        assertEquals(listOf(NavRoute.Account), backToAccount.entries)
        assertTrue(backToAccount.isRootOnTop)
        assertTrue(backToAccount.shouldInterceptBack())

        val backToHome = backToAccount.pop()
        assertEquals(listOf(NavRoute.Home), backToHome.entries)
        assertTrue(backToHome.isRootOnTop)
        assertFalse(backToHome.shouldInterceptBack())

        // Time and Money roots also return to Home on back.
        for (root in listOf(NavRoute.Time, NavRoute.Money)) {
            val atRoot = NavStack.Home.switchTab(root)
            assertEquals(listOf(root), atRoot.entries)
            assertTrue(atRoot.shouldInterceptBack())
            assertEquals(listOf(NavRoute.Home), atRoot.pop().entries)
        }

        // Deep chain: Account -> Projects -> ParaDetail -> pops step by step
        val deep = NavStack.Account
            .push(NavRoute.Projects)
            .push(NavRoute.ParaDetail("proj-1"))
        assertEquals(listOf(NavRoute.Account, NavRoute.Projects), deep.pop().entries)
        assertEquals(listOf(NavRoute.Account), deep.pop().pop().entries)
        assertEquals(listOf(NavRoute.Home), deep.pop().pop().pop().entries)
    }

    @Test
    fun pushingSameTopRouteIsNoOp() {
        val onTasks = NavStack.Home.push(NavRoute.Tasks)
        val pushedAgain = onTasks.push(NavRoute.Tasks)
        assertSame(onTasks, pushedAgain)
        assertEquals(2, pushedAgain.size)

        val onSettings = onTasks.push(NavRoute.Settings(SettingsPage.SERVER))
        assertSame(onSettings, onSettings.push(NavRoute.Settings(SettingsPage.SERVER)))
        assertEquals(4, onSettings.push(NavRoute.Settings(SettingsPage.SYNC)).size)
    }

    @Test
    fun switchingTabsResetsToRootAndExternalEntryPointsResetToRootPlusTarget() {
        val deep = NavStack.Home.push(NavRoute.Tasks).push(NavRoute.Contacts)
        val account = deep.switchTab(NavRoute.Account)
        assertEquals(listOf(NavRoute.Account), account.entries)
        assertTrue(account.isRootOnTop)

        val pushedFromAccount = account.push(NavRoute.Goals)
        val backHome = pushedFromAccount.push(NavRoute.Home)
        assertEquals(listOf(NavRoute.Home), backHome.entries)

        val fromNotification = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Tasks)
        assertEquals(listOf(NavRoute.Home, NavRoute.Tasks), fromNotification.entries)
        assertEquals(listOf(NavRoute.Home), fromNotification.pop().entries)

        val fromWidget = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Time)
        assertEquals(listOf(NavRoute.Time), fromWidget.entries)
        assertEquals(listOf(NavRoute.Home), fromWidget.pop().entries)

        val fromTrackingNotice = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING))
        assertEquals(listOf(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING)), fromTrackingNotice.entries)
        assertEquals(listOf(NavRoute.Home), fromTrackingNotice.pop().entries)
    }

    @Test
    fun homePillarsAreInExactOrder() {
        assertEquals(
            listOf("Health", "Purpose", "Peace of mind", "Relationship"),
            HomeQuickActions.map { it.label },
        )
    }
}
