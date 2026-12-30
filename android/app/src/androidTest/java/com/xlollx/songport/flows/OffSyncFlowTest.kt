package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A sync turned off asks for nothing, and its card has the way to turn it on; and what a card says of its playlist's size. */
@RunWith(AndroidJUnit4::class)
class OffSyncFlowTest : FlowTest() {
    private fun missing(i: Int) = Track("gone$i", "Example Tune $i", listOf("Example Band"))

    /** [target] and [added]: what the playlist held, and what the run put there; from 50 songs in the source, [notFound] of them not found. */
    private fun seed(enabled: Boolean, target: Int, added: Int, notFound: Int) {
        val job = SyncJob(
            "road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"),
            schedule = Schedule.HOURLY, enabled = enabled, lastReportId = "r1", lastRunEpoch = System.currentTimeMillis() - 3_600_000,
        )
        val songs = (1..notFound).map(::missing)
        val report = SyncReport(
            "r1", "road", "Road Trip", System.currentTimeMillis() - 3_600_000, 4_000, sourceCount = 50, targetCount = target, targetId = FakeWorld.DEEZER_WORKOUT,
            added = added, unmatched = songs.map { "$it" }, unmatchedTracks = songs,
        )
        store.update { d -> d.copy(jobs = listOf(job), reports = listOf(report), settings = d.settings.copy(cardSize = "large")) }
        store.flush()
    }

    @Test fun aSyncTurnedOffAsksForNothing() {
        seed(enabled = false, target = 277, added = 4, notFound = 1)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.disabled))
        waitText("281", substring = true)
        snapshot("card-off")
        assertFalse("the top line counts it", exists(plural(R.plurals.status_to_fix, 1, 1), substring = true))
        assertFalse("its card asks for it", exists(s(R.string.review_now, 1), substring = true))
        assertFalse("a share of a source smaller than the playlist", exists("100%", substring = true))
        // The figure still opens the song.
        click(s(R.string.stat_not_found))
        waitText("Example Tune 1", substring = true)
        back()
        // On again: it counts at once.
        click(s(R.string.bell_turn_on))
        waitFor("the sync on") { store.job("road")!!.enabled }
        waitText(plural(R.plurals.status_to_fix, 1, 1), substring = true)
        snapshot("card-on")
        assertTrue(store.data.reports.single().unmatchedTracks.size == 1)
    }

    @Test fun nothingFoundForAnEmptyPlaylistIsNotAllOfIt() {
        seed(enabled = true, target = 0, added = 0, notFound = 50)
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip", substring = true)
        waitText(s(R.string.coverage_matched, 0, 0, 50))
        snapshot("card-nothing-found")
        assertFalse(exists("100%", substring = true))
    }
}
