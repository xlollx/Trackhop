package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.ui.EDITOR_CLASSIC_TAG
import com.xlollx.songport.ui.EDITOR_MULTI_TAG
import com.xlollx.songport.ui.NWAY_START_TAG
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Classic sync | Multi sync" of a new sync, looked at frame by frame with the animations on, as on a phone:
 * the page that appears is made and shown once. In 2.4.6 it was there twice for the time of a fade, the copy
 * going away and the copy coming in, and making both was the wait after the tap.
 */
@RunWith(AndroidJUnit4::class)
class NewSyncOnceFlowTest : FramesFlowTest() {
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "ytm")

    @Test
    fun thePageOfTheOtherKindIsMadeAndShownOnce() {
        // A phone in use: forty syncs with their runs.
        val jobs = List(40) { SyncJob("j$it", "Sync $it", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "d$it", "List $it"), lastReportId = "r$it") }
        val reports = List(300) { SyncReport(id = "r$it", jobId = "j${it % 40}", jobName = "Sync ${it % 40}", startedEpoch = 1_800_000_000_000L + it, durationMs = 1000, sourceCount = 10, targetCount = 10, added = 1) }
        instr.runOnMainSync { store.update { it.copy(jobs = jobs, reports = reports) }; store.flush() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.new_sync))
        click(s(R.string.new_sync_classic))
        waitText(s(R.string.editor_title_new))
        val out = ArrayList<Seen>()
        repeat(4) {
            waitFor("the classic page") { runCatching { compose.onNode(androidx.compose.ui.test.hasTestTag(EDITOR_MULTI_TAG)).fetchSemanticsNode() }.isSuccess }
            Thread.sleep(1_000)
            out += Seen("Classic > Multi", tapOn(tagged(EDITOR_MULTI_TAG)), tagged(NWAY_START_TAG))
            Thread.sleep(500)
            out += Seen("Multi > Classic", tapOn(tagged(EDITOR_CLASSIC_TAG)), tagged(EDITOR_MULTI_TAG))
        }
        // Both kinds stay built: every tap shows the very same pieces, nothing is made for it.
        val rebuilt = out.groupBy { it.name }.filter { (_, l) -> l.flatMap { it.ids }.toSet().size != 1 }.keys.map { "$it: made anew at a tap" }
        val wrong = out.mapNotNull { it.wrong } + rebuilt
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
