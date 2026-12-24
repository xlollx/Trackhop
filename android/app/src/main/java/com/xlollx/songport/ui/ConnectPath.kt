package com.xlollx.songport.ui

/**
 * From a service chosen in "Which service?" to its sign-in: which account it is for, and what opens.
 * The rules as plain Kotlin; AccountsScreen follows them for its own "+" and for the service picked in the
 * sync editor. Covered by tests.
 */
internal object ConnectPath {
    /** What opens for an account: nothing to do, the page of the app it comes from, its key page, its sign-in. */
    enum class Next { NOTHING, APP, KEY, SIGN_IN }

    fun next(requiresAuth: Boolean, connected: Boolean, configured: Boolean, app: Boolean, guide: Boolean): Next = when {
        !requiresAuth || connected -> Next.NOTHING
        !configured && app -> Next.APP
        !configured && guide -> Next.KEY
        else -> Next.SIGN_IN
    }

    /** An account in Accounts: its connector [id], its [service], whether it is signed in (or needs no sign-in). */
    class Account(val id: String, val service: String, val ready: Boolean)

    sealed interface Start {
        /** Added before and never signed in (a key page left midway): that one, not a second card beside it. */
        data class GoOn(val id: String) : Start
        /** The first account of the service takes its name: nothing to ask. */
        data object AddFirst : Start
        /** One more account beside those in use: named first, to tell them apart. */
        data object NameFirst : Start
    }

    /** For the sync editor. [picked]: the service, or the very account ("spotify@2"), asked for. */
    fun start(picked: String, service: String, accounts: List<Account>): Start {
        val mine = accounts.filter { it.service == service }
        val waiting = mine.filter { !it.ready }
        return when {
            waiting.isNotEmpty() -> Start.GoOn((waiting.firstOrNull { it.id == picked } ?: waiting.first()).id)
            mine.isEmpty() -> Start.AddFirst
            else -> Start.NameFirst
        }
    }
}
