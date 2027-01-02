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
    fun bottomBarOnlyVisibleOnRootTabs() {
        val home = NavStack.Home
        assertTrue(home.isRootOnTop)

        val account = home.switchTab(NavRoute.Account)
        assertTrue(account.isRootOnTop)
        assertEquals(NavRoute.Account, account.top)
        assertTrue(account.shouldInterceptBack())

        val pushedPages = listOf(
            NavRoute.Time,
            NavRoute.Tasks,
            NavRoute.Habits,
            NavRoute.Goals,
            NavRoute.Body,
            NavRoute.Money,
            NavRoute.Projects,
            NavRoute.Contacts,
            NavRoute.Places,
            NavRoute.Settings(SettingsPage.CALENDARS),
            NavRoute.Settings(SettingsPage.SERVER),
            NavRoute.Settings(SettingsPage.TRACKING),
        )
        for (page in pushedPages) {
            val fromHome = home.push(page)
            assertFalse("bar must hide on $page from Home", fromHome.isRootOnTop)
            assertTrue("back must intercept on $page from Home", fromHome.shouldInterceptBack())
            assertEquals(page, fromHome.top)

            val fromAccount = account.push(page)
            assertFalse("bar must hide on $page from Account", fromAccount.isRootOnTop)
            assertTrue("back must intercept on $page from Account", fromAccount.shouldInterceptBack())
            assertEquals(page, fromAccount.top)
        }
    }

    @Test
    fun backOrderPopsToOriginThenAccountToHomeThenExits() {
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

        // Deep chain: Home -> Time -> Settings(Calendars) -> pops step by step
        val deep = NavStack.Home
            .push(NavRoute.Time)
            .push(NavRoute.Settings(SettingsPage.CALENDARS))
        assertEquals(SettingsPage.CALENDARS, deep.currentSettingsPage)
        assertEquals(listOf(NavRoute.Home, NavRoute.Time), deep.pop().entries)
        assertEquals(listOf(NavRoute.Home), deep.pop().pop().entries)
    }

    @Test
    fun pushingSameTopRouteIsNoOp() {
        val onTasks = NavStack.Home.push(NavRoute.Tasks)
        val pushedAgain = onTasks.push(NavRoute.Tasks)
        assertSame(onTasks, pushedAgain)
        assertEquals(2, pushedAgain.size)

        val onSettings = onTasks.push(NavRoute.Settings(SettingsPage.SERVER))
        assertSame(onSettings, onSettings.push(NavRoute.Settings(SettingsPage.SERVER)))
        // Different settings page pushes normally.
        assertEquals(4, onSettings.push(NavRoute.Settings(SettingsPage.SYNC)).size)
    }

    @Test
    fun switchingTabsResetsToRootAndExternalEntryPointsResetToRootPlusTarget() {
        val deep = NavStack.Home.push(NavRoute.Time).push(NavRoute.Contacts)
        val account = deep.switchTab(NavRoute.Account)
        assertEquals(listOf(NavRoute.Account), account.entries)
        assertTrue(account.isRootOnTop)

        val pushedFromAccount = account.push(NavRoute.Goals)
        val backHome = pushedFromAccount.push(NavRoute.Home)
        assertEquals(listOf(NavRoute.Home), backHome.entries)

        // External entry points reset cleanly so Back returns to root.
        val fromNotification = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Tasks)
        assertEquals(listOf(NavRoute.Home, NavRoute.Tasks), fromNotification.entries)
        assertEquals(listOf(NavRoute.Home), fromNotification.pop().entries)

        val fromWidget = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Time)
        assertEquals(listOf(NavRoute.Home, NavRoute.Time), fromWidget.entries)
        assertEquals(listOf(NavRoute.Home), fromWidget.pop().entries)

        val fromTrackingNotice = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING))
        assertEquals(listOf(NavRoute.Home, NavRoute.Settings(SettingsPage.TRACKING)), fromTrackingNotice.entries)
        assertEquals(listOf(NavRoute.Home), fromTrackingNotice.pop().entries)

        val fromNoCalendarNotice = pushedFromAccount.resetToRootAndPush(NavRoute.Home, NavRoute.Settings(SettingsPage.CALENDARS))
        assertEquals(listOf(NavRoute.Home, NavRoute.Settings(SettingsPage.CALENDARS)), fromNoCalendarNotice.entries)
        assertEquals(listOf(NavRoute.Home), fromNoCalendarNotice.pop().entries)
    }

    @Test
    fun homeQuickActionsAreExactlyFourShortcuts() {
        assertEquals(
            listOf("Habits", "Goals", "Projects", "Contacts"),
            HomeQuickActions.map { it.label },
        )
    }
}
