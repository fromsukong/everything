package com.fromsukong.everything.ui

/**
 * Pure navigation destination for the single-activity stack.
 * Roots are [Home], [Time], [Money], and [Account]; every other route is pushed
 * above a root and hides the bottom navigation bar.
 */
sealed interface NavRoute {
    val id: String
    val isRoot: Boolean
        get() = false

    data object Home : NavRoute {
        override val id: String = "home"
        override val isRoot: Boolean = true
    }

    data object Time : NavRoute {
        override val id: String = "time"
        override val isRoot: Boolean = true
    }

    data object Money : NavRoute {
        override val id: String = "money"
        override val isRoot: Boolean = true
    }

    data object Account : NavRoute {
        override val id: String = "account"
        override val isRoot: Boolean = true
    }

    data object Tasks : NavRoute {
        override val id: String = "tasks"
    }

    data object Habits : NavRoute {
        override val id: String = "habits"
    }

    data object Goals : NavRoute {
        override val id: String = "goals"
    }

    data object PeaceOfMind : NavRoute {
        override val id: String = "peace_of_mind"
    }

    data object Body : NavRoute {
        override val id: String = "body"
    }

    data object Projects : NavRoute {
        override val id: String = "projects"
    }

    data class ParaDetail(val paraItemId: String) : NavRoute {
        override val id: String = "para:$paraItemId"
    }

    data object Contacts : NavRoute {
        override val id: String = "contacts"
    }

    data object Places : NavRoute {
        override val id: String = "places"
    }

    data object Routines : NavRoute {
        override val id: String = "routines"
    }

    data class ContactDetail(val contactId: String) : NavRoute {
        override val id: String = "contact:$contactId"
    }

    data class Settings(val page: SettingsPage) : NavRoute {
        override val id: String = "settings:${page.id}"
    }
}

/**
 * Immutable navigation stack.
 *
 * Invariants:
 * - [entries] is never empty.
 * - The first entry is always a root ([NavRoute.Home], [NavRoute.Time], [NavRoute.Money], or [NavRoute.Account]).
 * - Only root routes appear at index 0; pushed routes appear at index >= 1.
 */
data class NavStack(
    val entries: List<NavRoute> = listOf(NavRoute.Home),
) {
    init {
        require(entries.isNotEmpty()) { "NavStack must not be empty" }
        require(entries.first().isRoot) { "NavStack bottom entry must be a root route" }
    }

    val root: NavRoute get() = entries.first()
    val top: NavRoute get() = entries.last()
    val size: Int get() = entries.size

    /** Bottom bar is shown ONLY when a root tab is directly on top. */
    val isRootOnTop: Boolean get() = entries.size == 1 && top.isRoot

    val currentSettingsPage: SettingsPage?
        get() = (top as? NavRoute.Settings)?.page

    /** True when pressing system back should be consumed inside the app rather than exiting. */
    fun shouldInterceptBack(): Boolean = !isRootOnTop || top != NavRoute.Home

    /**
     * Pushes [route] onto the stack.
     * - Pushing a root resets to that root tab.
     * - Pushing the route already on top is a no-op.
     */
    fun push(route: NavRoute): NavStack {
        if (route.isRoot) return switchTab(route)
        if (route == top) return this
        return NavStack(entries + route)
    }

    /**
     * Pops one entry according to the back order:
     * 1. If a page is pushed above the root, remove only the top page.
     * 2. If on a non-Home root ([NavRoute.Time], [NavRoute.Money], [NavRoute.Account]), switch to [NavRoute.Home].
     * 3. If on the [NavRoute.Home] root, stay at [NavRoute.Home] (caller exits).
     */
    fun pop(): NavStack = when {
        entries.size > 1 -> NavStack(entries.dropLast(1))
        top != NavRoute.Home -> NavStack(listOf(NavRoute.Home))
        else -> this
    }

    /** Tapping a bottom-bar tab resets directly to that root. */
    fun switchTab(root: NavRoute): NavStack {
        require(root.isRoot) { "switchTab requires a root route, got $root" }
        return NavStack(listOf(root))
    }

    /**
     * Entry points from outside (notifications, widgets, banners) reset to [root] + [target]
     * so pressing Back returns predictably.
     */
    fun resetToRootAndPush(root: NavRoute, target: NavRoute): NavStack {
        require(root.isRoot) { "resetToRootAndPush requires a root route, got $root" }
        return if (target.isRoot) {
            NavStack(listOf(target))
        } else {
            NavStack(listOf(root, target))
        }
    }

    companion object {
        val Home: NavStack = NavStack(listOf(NavRoute.Home))
        val Time: NavStack = NavStack(listOf(NavRoute.Time))
        val Money: NavStack = NavStack(listOf(NavRoute.Money))
        val Account: NavStack = NavStack(listOf(NavRoute.Account))
        val RootIds: Set<String> = setOf(
            NavRoute.Home.id,
            NavRoute.Time.id,
            NavRoute.Money.id,
            NavRoute.Account.id,
        )
    }
}
