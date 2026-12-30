package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.ui.HopbackSend
import com.xlollx.songport.ui.hopbackPlaylistName
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Under a Hopback: the month before, its songs as a playlist on a service, and the way to the listens of a lifetime and back. */
@RunWith(AndroidJUnit4::class)
class HopbackMonthFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "deezer")
    override val drawnAsInTheApp = true

    @After fun phoneBack() { shell("settings put system font_scale 1.0"); HopbackSend.sent = emptyMap(); HopbackSend.error = null }

    /** A month as Last.fm's API tells it: every play of it and of the one before. */
    private fun aMonth(before: Int = 1100): Wrapped.Saved {
        val plays = (0..5).map { Listening.Play(FakeWorld.song("spotify", it), 40 - it) }
        val r = Listening.fromCounts(plays).copy(totalPlays = 1234, playsExact = true, playsBefore = before, topBefore = "Someone Else")
        val w = Wrapped.fromListening(r, Wrapped.Service("lastfm", "Last.fm", 0xFFD51007), Listening.Period.MONTH, 2026, System.currentTimeMillis())
        store.update { it.copy(wrapped = Wrapped.remember(it.wrapped, w)) }
        HopbackMonth.keep(app.env, w, r)
        return w
    }

    private fun openHopback() {
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        click(s(R.string.discover_wrapped_title))
        waitText(s(R.string.discover_wrapped_history))
    }

    private fun title(id: Int) = scrollTo(compose.onNode(hasText(s(id))))

    @Test fun theSongsBecomeAPlaylistOnTheServiceChosen() {
        val w = aMonth()
        openHopback()
        waitText(s(R.string.hopback_vs_title))
        title(R.string.hopback_vs_title)
        assertTrue(exists("(+134)", substring = true)); assertTrue(exists(s(R.string.hopback_vs_artist, "Someone Else")))
        snapshot("hopback-month-before")
        title(R.string.hopback_songs_title)
        clickTile("Deezer")
        // The service picked survives the activity made anew.
        remade()
        waitText(s(R.string.hopback_songs_title))
        waitNode("Deezer still picked", isSelected() and hasText("Deezer", substring = true))
        title(R.string.hopback_songs_title)
        snapshot("hopback-month-songs")
        val made = FakeWorld.playlists.getValue("deezer").size
        click(s(R.string.setlists_make_go))
        waitFor("the transfer done", 30_000) { store.data.jobs.any { it.oneOff && it.lastReportId != null } }
        val job = store.data.jobs.single { it.oneOff }
        assertEquals("deezer", job.target.provider)
        assertEquals(hopbackPlaylistName(main(), w), job.name)
        assertEquals("a new playlist, none touched", made + 1, FakeWorld.playlists.getValue("deezer").size)
        waitText(s(R.string.ok))
        snapshot("hopback-month-sent")
        click(s(R.string.ok))
        waitFor("the result closed") { HopbackSend.sent.isEmpty() }
    }

    @Test fun nothingToCompareIsNotSaidAndAnOlderHopbackSaysWhy() {
        val w = aMonth(before = 0)
        app.env.keyValues("hopbacksongs").clear()
        openHopback()
        waitText(s(R.string.hopback_songs_old))
        assertFalse(exists(s(R.string.hopback_vs_title))); assertFalse(exists(s(R.string.hopback_songs_title)))
        title(R.string.hopback_songs_old)
        snapshot("hopback-month-old")
        assertEquals(1, store.data.wrapped.count { it.id == w.id })
    }

    @Test fun theTwoPagesPointAtEachOther() {
        aMonth()
        openHopback()
        val there = hasClickAction() and hasText(s(R.string.discover_lifetime_title))
        tap(scrollTo(compose.onAllNodes(there).onFirst()), "the listens of a lifetime")
        waitText(s(R.string.lifetime_open))
        val back = hasClickAction() and hasText(s(R.string.lifetime_to_hopback))
        scrollTo(compose.onAllNodes(back).onFirst())
        snapshot("lifetime-to-hopback")
        tap(compose.onAllNodes(back).onFirst(), "back to Hopback")
        waitText(s(R.string.discover_wrapped_history))
    }

    @Test fun dark() {
        store.updateSettings { it.copy(themeMode = "DARK") }
        aMonth()
        openHopback()
        waitText(s(R.string.hopback_songs_title)); title(R.string.hopback_vs_title)
        snapshot("hopback-month-dark")
    }

    @Test fun twiceTheText() {
        shell("settings put system font_scale 2.0")
        Thread.sleep(1_500)
        aMonth()
        openHopback()
        waitText(s(R.string.hopback_songs_title)); title(R.string.hopback_vs_title)
        snapshot("hopback-month-200")
        scrollTo(compose.onNode(hasClickAction() and hasText(s(R.string.setlists_make_go))))
        snapshot("hopback-month-200-songs")
    }
}
