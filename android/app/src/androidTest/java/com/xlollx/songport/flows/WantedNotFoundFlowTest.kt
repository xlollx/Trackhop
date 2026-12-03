package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.notify.NotifTarget
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A "N new songs missing on <server>" notice, or a sync's not found, opens Tools › Missing on my
 * server on that sync alone; "All syncs" brings the whole list back.
 */
@RunWith(AndroidJUnit4::class)
class WantedNotFoundFlowTest : FlowTest() {
    @Before fun twoSyncsToMyServerEachMissingASong() {
        fun job(id: String) = SyncJob(id, "To $id", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("jellyfin", "t-$id", "Road Trip"), lastReportId = "r-$id")
        fun report(id: String, t: Track) = SyncReport(id = "r-$id", jobId = id, jobName = "To $id", startedEpoch = 1, durationMs = 1, sourceCount = 5, unmatched = listOf(t.toString()), unmatchedTracks = listOf(t))
        val a = Track("m1", "Hey Jude", listOf("The Beatles"))
        val b = Track("m2", "Paranoid", listOf("Black Sabbath"))
        // App state is written from the main thread.
        instr.runOnMainSync {
            store.update { d -> d.copy(jobs = listOf(job("a"), job("b")), reports = listOf(report("a", a), report("b", b))) }
        }
    }

    @Test
    fun theNoticeOpensTheListOnItsSyncAndAllSyncsBringsTheRestBack() {
        launch(mainIntent().putExtra(com.xlollx.songport.MainActivity.EXTRA_TARGET, NotifTarget.Wanted("a").encode()))
        waitText(s(R.string.tools_wanted_only_sync, "To a"))
        waitText("The Beatles – Hey Jude", substring = true)
        waitGone("Black Sabbath – Paranoid", substring = true)
        click(s(R.string.tools_wanted_all_syncs))
        waitText("Black Sabbath – Paranoid", substring = true)
        waitGone(s(R.string.tools_wanted_only_sync, "To a"))
    }
}
