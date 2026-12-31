package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.HopbackNotice
import com.xlollx.songport.sync.ListeningExport
import com.xlollx.songport.sync.ListeningExport.Play
import com.xlollx.songport.ui.LifetimeKept
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale

/** Discover › Lifetime stats with the figures of a file in it, and the monthly notice of Hopback. */
@RunWith(AndroidJUnit4::class)
class LifetimeFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "deezer")
    override val drawnAsInTheApp = true

    @Before fun noFigures() { ListeningExport.keep(app.env, null); instr.runOnMainSync { LifetimeKept.work.clear() } }

    @After fun phoneBack() { shell("settings put system font_scale 1.0"); noFigures() }

    private class Listened(val title: String, val artist: String, val year: Int, val times: Int, val hour: Int)
    /** Eight years of listening of invented artists. */
    private val listened = listOf(
        Listened("Tall Grass", "Paper Owls", 2019, 46, 8), Listened("Night Ferry", "The Lanterns", 2020, 39, 22), Listened("Copper Wire", "Mina Vale", 2021, 33, 18),
        Listened("Slow Orbit", "Paper Owls", 2022, 28, 21), Listened("Harbour Song", "Northern Static", 2023, 22, 13), Listened("Sleep Sounds of the Rain", "White Noise Room", 2024, 41, 23),
        Listened("Glass Garden", "Mina Vale", 2025, 17, 17), Listened("Last Train", "Quiet Harbours", 2026, 12, 19),
    )

    private fun aLifetime(niche: Int? = 63): ListeningExport.Stats {
        val b = ListeningExport.Builder(ZoneOffset.UTC)
        listened.forEach { l ->
            val from = LocalDate.of(l.year, 3, 1).atTime(l.hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            repeat(l.times) { b.add(Play(from + it * 86_400_000L, 1_800_000, l.title, l.artist, source = ListeningExport.Source.SPOTIFY)) }
        }
        return b.build().copy(obscurity = niche).also { ListeningExport.keep(app.env, it) }
    }

    private fun openLifetime(waitFor: Int = R.string.lifetime_clock) {
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        // The cards are a lazy grid: this one is further down.
        clickTile(s(R.string.discover_lifetime_title))
        waitText(s(waitFor))
    }

    private fun title(id: Int) = scrollTo(compose.onNode(hasText(s(id))))
    private fun menuOf(name: String) = scrollTo(compose.onAllNodes(hasContentDescription(s(R.string.more_actions) + ": " + name)).onFirst())

    @Test fun withNoFileItSaysHowToAskForIt() {
        openLifetime(R.string.lifetime_open)
        assertTrue(exists(s(R.string.lifetime_steps)))
        for (id in listOf(R.string.lifetime_how_spotify, R.string.lifetime_how_youtube, R.string.lifetime_how_deezer, R.string.lifetime_how_apple)) assertTrue(s(id), exists(s(id)))
        assertEquals(4, compose.onAllNodes(hasText(s(R.string.lifetime_request))).fetchSemanticsNodes().size)
        snapshot("lifetime-empty")
    }

    @Test fun theFiguresTheirMenusAndWhatIsLeftOut() {
        val stats = aLifetime()
        openLifetime()
        assertTrue(exists(String.format("%,d", stats.hours)) && exists("63") && exists(s(R.string.lifetime_niche)))
        snapshot("lifetime-figures")
        title(R.string.discover_wrapped_top_tracks)
        snapshot("lifetime-songs")
        // An artist left out: from the lists, not from the totals of the file, and the page says so.
        tap(menuOf("White Noise Room"), "the artist's menu")
        waitText(s(R.string.hopback_leave_artist))
        snapshot("lifetime-menu")
        click(s(R.string.hopback_leave_artist))
        waitFor("the artist left out") { store.data.settings.hopbackLeftOut.size == 1 }
        waitText(s(R.string.lifetime_left_out_note))
        assertTrue("the file's hours stay", exists(String.format("%,d", stats.hours)))
        assertTrue("no row of it any more", compose.onAllNodes(hasContentDescription(s(R.string.more_actions) + ": White Noise Room")).fetchSemanticsNodes().isEmpty())
        title(R.string.lifetime_left_out_note)
        snapshot("lifetime-left-out-note")
        // The line that says it, with its Undo, stands over the rows below for a while.
        waitGone(s(R.string.unplayable_undo))
        // A year opened stays open with the activity made anew, and the figures are read back.
        title(R.string.diary_card_by_year)
        click(s(R.string.diary_card_by_year))
        waitText("2026")
        remade()
        waitText("2026")
        title(R.string.lifetime_year_songs)
        snapshot("lifetime-years")
        title(R.string.hopback_left_title)
        snapshot("lifetime-left-out")
        tap(scrollTo(compose.onAllNodes(hasClickAction() and hasText(s(R.string.hopback_left_back))).onFirst()), "put back")
        waitFor("put back") { store.data.settings.hopbackLeftOut.isEmpty() }
        waitGone(s(R.string.lifetime_left_out_note))
        click(s(R.string.lifetime_forget))
        waitText(s(R.string.lifetime_open))
        assertEquals(null, ListeningExport.kept(app.env))
    }

    @Test fun dark() {
        store.updateSettings { it.copy(themeMode = "DARK") }
        aLifetime()
        openLifetime()
        snapshot("lifetime-dark")
    }

    @Test fun twiceTheText() {
        shell("settings put system font_scale 2.0")
        Thread.sleep(1_500)
        aLifetime()
        openLifetime()
        snapshot("lifetime-200")
        title(R.string.lifetime_top_artists)
        snapshot("lifetime-200-artists")
        waitText("Sleep Sounds of the Rain")
        title(R.string.lifetime_playlist)
        snapshot("lifetime-200-buttons")
    }

    private fun looks() = kotlinx.coroutines.runBlocking { androidx.work.WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow("hopback-notice").first() }.any { !it.state.isFinished }

    @Test fun theMonthlyNoticeIsOffUntilTurnedOnAndOpensHopback() {
        launch(tabIntent(MainActivity.TAB_DISCOVER))
        waitDiscover()
        click(s(R.string.discover_wrapped_title))
        waitText(s(R.string.hopback_notice_title))
        val switch = compose.onNode(isToggleable() and hasText(s(R.string.hopback_notice_title)))
        scrollTo(switch)
        assertFalse(store.data.settings.hopbackNotice)
        snapshot("hopback-notice-off")
        tap(switch, "the monthly notice")
        waitFor("on, with its daily look") { store.data.settings.hopbackNotice && looks() }
        remade()
        waitText(s(R.string.hopback_notice_title))
        scrollTo(compose.onNode(isToggleable() and hasText(s(R.string.hopback_notice_title))))
        snapshot("hopback-notice-on")
        // The notice itself: in the bell whatever Android's own setting says, and its tap opens Hopback.
        Notifications.hopback(app, HopbackNotice.message(app.env, YearMonth.of(2026, 11), Locale.ENGLISH))
        val entry = com.xlollx.songport.notify.NotifyHistory.of(app.filesDir).entries.value.first { it.kind == HopbackNotice.KIND }
        assertEquals("Hopback · November", entry.title)
        launch(tabIntent(MainActivity.TAB_SYNCS).putExtra(MainActivity.EXTRA_TARGET, entry.target))
        waitText(s(R.string.hopback_notice_title))
        tap(scrollTo(compose.onNode(isToggleable() and hasText(s(R.string.hopback_notice_title)))), "the monthly notice, off")
        waitFor("off, and nothing looks any more") { !store.data.settings.hopbackNotice && !looks() }
    }
}
