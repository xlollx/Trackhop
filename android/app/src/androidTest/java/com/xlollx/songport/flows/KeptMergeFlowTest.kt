package com.xlollx.songport.flows

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.Timing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools › New playlist from… › Merge › Keep it up to date: playlists that are new every week, merged in one
 * step into one that is made again by itself. Each screen is kept as a picture (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class KeptMergeFlowTest : FlowTest() {
    // The lists are read off the main thread.
    override val drawnAsInTheApp = true
    override val connectedAtStart = listOf("ytm")
    private val env get() = AndroidEnv.of(app)

    private fun list(name: String, songs: IntRange) = FakeWorld.FakePlaylist("PLfake" + name.filter { it.isLetter() }, name, FakeWorld.songs("ytm", songs))

    /** The Merge form with the two playlists YouTube Music makes new every week, and the tick on. */
    private fun form(theme: String) {
        FakeWorld.playlists["ytm"] = mutableListOf(list("Discover Mix", 0 until 6), list("New Release Mix", 5 until 10), list("Gym", 12 until 15))
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_make_title))
        click(s(R.string.tools_make_title))
        waitText(s(R.string.tools_make_merge))
        click(s(R.string.tools_make_merge))
        click(s(R.string.editor_choose_playlist))
        waitText("Discover Mix", ms = 30_000)
        click("Discover Mix")
        waitText(s(R.string.merge_keep))
        click(s(R.string.editor_choose_playlist))
        waitText("New Release Mix")
        click("New Release Mix")
        scrollTo(compose.onNodeWithTag("merge_keep"))
        compose.waitForIdle()
        snapshot("kept-merge-1-tick-${theme.lowercase()}")
        click(s(R.string.merge_keep))
        waitText(s(R.string.merge_keep_now))
        scrollTo(compose.onNodeWithText(s(R.string.merge_keep_all_desc)))
        compose.waitForIdle()
        snapshot("kept-merge-2-choices-${theme.lowercase()}")
    }

    @Test
    fun oneStepMakesAPlaylistThatRenewsItself() {
        form("LIGHT")
        remade()
        waitText(s(R.string.merge_keep_now))
        compose.onNode(hasSetTextAction() and hasText(s(R.string.editor_new_playlist_name))).performTextReplacement("My week")
        click(s(R.string.tools_make_run))
        waitFor("the playlist made by the first run", 60_000) { FakeWorld.playlist("ytm", "My week")?.tracks?.size == 10 }
        val job = store.data.jobs.single()
        assertEquals("Discover Mix, New Release Mix", RulesProvider.lists(env).single().from.joinToString { it.name })
        assertEquals(1440 to true, Timing.interval(job) to job.followsChanges)
        // Said on the page, with where it is changed; the form is empty again.
        waitText("My week")
        waitText(s(R.string.rules_label), substring = true)
        waitGone(s(R.string.merge_keep_often))
        scrollTo(compose.onNodeWithText("My week"))
        compose.waitForIdle()
        snapshot("kept-merge-3-made-light")
        assertFalse(exists("Discover Mix"))
        // Its own card among the syncs, one tap away.
        click(s(R.string.tab_syncs))
        waitText("My week", substring = true)
        compose.waitForIdle()
        snapshot("kept-merge-4-sync-light")
        // Next week.
        FakeWorld.playlist("ytm", "Discover Mix")!!.tracks.let { it.clear(); it += FakeWorld.songs("ytm", 10 until 16) }
        com.xlollx.songport.sync.Scheduler.runNow(app, job.id)
        waitFor("only the songs of the new week", 60_000) { FakeWorld.playlist("ytm", "My week")!!.tracks.map { it.id }.toSet() == FakeWorld.songs("ytm", 10 until 16).plus(FakeWorld.songs("ytm", 5 until 10)).map { it.id }.toSet() }
        assertTrue(RulesProvider.usedBy(env, RulesProvider.lists(env).single().id).isNotEmpty())
    }

    @Test fun theFormInTheDark() = form("DARK")
}
