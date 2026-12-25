package com.xlollx.songport.ui

import com.xlollx.songport.ui.ConnectPath.Account
import com.xlollx.songport.ui.ConnectPath.Next
import com.xlollx.songport.ui.ConnectPath.Start
import org.junit.Assert.assertEquals
import org.junit.Test

/** From a service chosen in "Which service?" to its key page or its sign-in. */
class ConnectPathTest {
    private fun next(auth: Boolean = true, connected: Boolean = false, configured: Boolean = true, app: Boolean = false, guide: Boolean = false) =
        ConnectPath.next(auth, connected, configured, app, guide)

    @Test fun whatOpensForAnAccount() {
        assertEquals("a file needs nothing", Next.NOTHING, next(auth = false))
        assertEquals("signed in already", Next.NOTHING, next(connected = true, configured = false, guide = true))
        assertEquals("no key yet: its page", Next.KEY, next(configured = false, guide = true))
        assertEquals("with its key: the sign-in", Next.SIGN_IN, next(guide = true))
        assertEquals("its app is not installed", Next.APP, next(configured = false, app = true, guide = true))
        assertEquals("a server: its form", Next.SIGN_IN, next(configured = false))
    }

    @Test fun theFirstAccountIsNotAskedForAName() {
        assertEquals(Start.AddFirst, ConnectPath.start("tidal", "tidal", emptyList()))
        assertEquals(Start.AddFirst, ConnectPath.start("tidal", "tidal", listOf(Account("spotify", "spotify", ready = false))))
    }

    @Test fun anAccountLeftWithoutItsKeyIsGoneOnWithNotDoubled() {
        assertEquals(Start.GoOn("tidal"), ConnectPath.start("tidal", "tidal", listOf(Account("tidal", "tidal", ready = false))))
        val two = listOf(Account("spotify", "spotify", ready = true), Account("spotify@2", "spotify", ready = false), Account("spotify@3", "spotify", ready = false))
        assertEquals("the one waiting, not the one in use", Start.GoOn("spotify@2"), ConnectPath.start("spotify", "spotify", two))
        assertEquals("the very one asked for", Start.GoOn("spotify@3"), ConnectPath.start("spotify@3", "spotify", two))
    }

    @Test fun oneMoreAccountIsNamedFirst() {
        assertEquals(Start.NameFirst, ConnectPath.start("spotify", "spotify", listOf(Account("spotify", "spotify", ready = true))))
    }
}
