package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.PlayHistory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Hopback of a home server: since when its counts are kept, the switch and the button that deletes the copies. */
@RunWith(AndroidJUnit4::class)
class PlayHistoryFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "jellyfin")
    /** What a server can tell is read off the main thread, as in the app. */
    override val drawnAsInTheApp = true
    override fun baseSettings() = super.baseSettings().copy(wrappedSource = "jellyfin")

    private fun play(n: Int, plays: Int) = Listening.Play(FakeWorld.song("jellyfin", n), plays)

    @Before fun aServerWithACopy() {
        PlayHistory.deleteAll(app.env)
        app.env.tokens.set("jellyfin", Tokens("t", userName = "alex", extra = mapOf("url" to "http://jellyfin.example.org")))
        FakeWorld.plays = listOf(play(0, 30), play(1, 12), play(2, 5))
    }

    @After fun forget() {
        PlayHistory.deleteAll(app.env)
        app.env.tokens.clear("jellyfin")
    }

    private fun day(d: LocalDate) = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(app.resources.configuration.locales[0]))

    /** A copy six weeks old: the server tells a month too, counted from that copy, and the page says since when. */
    @Test fun aMonthOfAHomeServer() {
        val then = LocalDate.now().minusDays(42)
        val account = PlayHistory.account(app.env, com.xlollx.songport.providers.Providers.byId("jellyfin")!!)!!
        val songs = listOf(play(0, 30), play(1, 10), play(2, 1)).map { PlayHistory.Song(it.track.id, it.plays, it.track.artists, it.track.title) }
        val file = java.io.File(java.io.File(app.filesDir, PlayHistory.DIR), "${then}_jellyfin_$account.json.gz").apply { parentFile!!.mkdirs() }
        val text = kotlinx.serialization.json.Json.encodeToString(PlayHistory.Copy.serializer(), PlayHistory.Copy(then.toString(), "jellyfin", account, true, songs))
        java.util.zip.GZIPOutputStream(file.outputStream()).use { it.write(text.toByteArray()) }
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        click(s(R.string.discover_wrapped_title))
        waitText(s(R.string.play_history_since, day(then)))
        click(s(R.string.hopback_page_change))
        waitText(s(R.string.hopback_new_sheet_title))
        // The segments: "All time" is one of them now.
        val month = isSelectable() and hasText(s(R.string.discover_wrapped_period_month))
        waitFor("the month") { compose.onAllNodes(month).fetchSemanticsNodes().isNotEmpty() }
        tap(compose.onAllNodes(month).onFirst(), "the month")
        snapshot("play-history-periods")
        click(s(R.string.hopback_src_make))
        waitFor("a Hopback kept", 30_000) { store.data.wrapped.size == 1 }
        val w = store.data.wrapped.single()
        assertEquals(listOf("month", then.toString()), listOf(w.period, w.since))
        assertEquals("two and four since the copy", listOf(4, 2), w.topTracks.map { it.plays })
        assertEquals("month", store.data.settings.wrappedPeriod)
    }

    @Test fun theSwitchTheDayAndTheCopiesDeleted() {
        val today = LocalDate.now()
        assertEquals(1, runBlocking { PlayHistory.look(app.env, today) })
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        click(s(R.string.discover_wrapped_title))
        waitText(s(R.string.play_history_since, day(today)))
        snapshot("play-history-since")

        click(s(R.string.hopback_page_change))
        waitText(s(R.string.hopback_new_sheet_title))
        val switch = compose.onNode(isToggleable() and hasText(s(R.string.play_history_title)))
        scrollTo(switch).assertIsOn()
        compose.waitForIdle()
        snapshot("play-history-switch")
        tap(switch, "the switch")
        waitFor("the switch off") { !store.data.settings.playHistory }
        switch.assertIsOff()
        assertEquals("off, the copies stay", 1, PlayHistory.count(app.env))

        val delete = compose.onNode(hasClickAction() and hasText(s(R.string.play_history_delete)))
        tap(scrollTo(delete), "delete the copies")
        waitText(s(R.string.play_history_delete_confirm))
        snapshot("play-history-delete")
        clickInDialog(s(R.string.delete))
        waitFor("the copies deleted") { PlayHistory.count(app.env) == 0 }
        waitGone(s(R.string.play_history_delete))
        assertFalse(store.data.settings.playHistory)
    }
}
