package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Missing on my server: offered in Tools only on a server of one's own (not on Spotify), each song
 * has a small buy menu (Bandcamp, Qobuz: plain search links), and "Where the list goes" with no Trackhop
 * server linked says so and offers the link, never a phone folder instead.
 */
@RunWith(AndroidJUnit4::class)
class WantedBuyFlowTest : FlowTest() {
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "jellyfin")

    @Before fun aSyncToMyServerMissingASong() {
        val job = SyncJob("j", "To Jelly", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("jellyfin", "t", "Road Trip"), lastReportId = "r")
        val missing = listOf(Track("m1", "Hey Jude", listOf("The Beatles")))
        // App state is written from the main thread.
        instr.runOnMainSync {
            store.update { d -> d.copy(jobs = listOf(job), reports = listOf(SyncReport(id = "r", jobId = "j", jobName = "To Jelly", startedEpoch = 1, durationMs = 1, sourceCount = 5, unmatched = missing.map { it.toString() }, unmatchedTracks = missing))) }
        }
    }

    @Test
    fun theBuyMenuAndTheFolderPointerShow() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        // Spotify, the first service, is chosen, and it shows all the same: it is about the server the syncs go to, not
        // about the service chosen for the tools (before 2.6.0 it showed only with a server chosen).
        waitText(s(R.string.tools_wanted_title))
        click(s(R.string.tools_wanted_title))
        // Where the list goes is a page of its own, a row away: nothing set up yet, and it says so.
        waitText(s(R.string.wanted_not_set))
        click(s(R.string.wanted_where_title))
        // Each place on its own: the server first. None linked: said, with the way to link it.
        waitText(s(R.string.wanted_where_server))
        waitText(s(R.string.server_err_off, s(R.string.server_locks_title)))
        waitFor("the way to link it") { compose.onAllNodes(hasClickAction() and hasText(s(R.string.server_locks_title))).fetchSemanticsNodes().isNotEmpty() }
        org.junit.Assert.assertFalse("nothing to send to", exists(s(R.string.wanted_where_send_now)))
        // The phone's own folder is its own entry.
        waitText(s(R.string.wanted_where_phone))
        waitText(s(R.string.wanted_folder_title))
        waitText(s(R.string.wanted_phone_hint))
        // Back leads to the songs, not out of the tool.
        back()
        waitText("Hey Jude")
        clickDesc(s(R.string.wanted_buy))
        waitText(s(R.string.wanted_buy_bandcamp))
        waitText(s(R.string.wanted_buy_qobuz))
        // The menu closes with Back, as on a phone; the page stays (its arrow would leave it).
        androidx.test.espresso.Espresso.pressBack()
        waitGone(s(R.string.wanted_buy_bandcamp))
        waitText(s(R.string.wanted_where_title))
    }
}
