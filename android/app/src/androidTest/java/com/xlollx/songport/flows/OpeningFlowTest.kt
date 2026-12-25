package com.xlollx.songport.flows

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch

/**
 * A phone that takes its time to read a large saved state: the first screen is there before it, says
 * nothing it does not know yet, and what was asked meanwhile is done once the state is read.
 */
@RunWith(AndroidJUnit4::class)
class OpeningFlowTest : FlowTest() {
    private val job = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip"))
    private var disk = CountDownLatch(1)

    @Before fun aSlowPhone() {
        instr.runOnMainSync { store.upsertJob(job) }
        disk = CountDownLatch(1)
        MainActivity.stateRead = { disk.count == 0L }
        MainActivity.readState = { disk.await() }
    }

    @After fun asBefore() {
        disk.countDown()
        MainActivity.stateRead = { Store.isRead }
        MainActivity.readState = { Store.get(it) }
        MainActivity.unlockedThisProcess = false
    }

    private fun opening() = compose.onAllNodesWithContentDescription(s(R.string.loading)).fetchSemanticsNodes().isNotEmpty()

    /** Only the opening: no welcome, no "no syncs", no bar, no name of a sync. */
    private fun onlyTheOpening() {
        compose.waitForIdle()
        assertTrue("the opening is drawn", opening())
        assertTrue("nothing said yet: ${screenTexts()}", screenTexts().isEmpty())
    }

    @Test fun theFirstFrameDoesNotWaitAndPromisesNothing() {
        launch()
        onlyTheOpening()
        snapshot("opening")
        Thread.sleep(1_500)
        onlyTheOpening()
        disk.countDown()
        waitText(job.name)
        assertFalse(opening())
    }

    @Test fun whatWasAskedMeanwhileIsDoneOnceTheStateIsRead() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        onlyTheOpening()
        // A link shared from a music app while the first screen waits.
        val open = main()
        instr.runOnMainSync { open.startActivity(shareIntent("https://www.deezer.com/en/playlist/${FakeWorld.PUBLIC_DEEZER}").setFlags(0)) }
        Thread.sleep(1_000)
        onlyTheOpening()
        disk.countDown()
        waitText(s(R.string.editor_title_new), ms = 20_000)
        waitText(s(R.string.share_received))
    }

    @Test fun anActivityMadeAnewBeforeTheStateWasReadKeepsWhatWasAsked() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        onlyTheOpening()
        remade()
        onlyTheOpening()
        disk.countDown()
        waitText(s(R.string.settings_theme))
    }

    @Test fun theLockIsOnBeforeAnythingShows() {
        store.updateSettings { it.copy(appLock = true) }
        launch()
        onlyTheOpening()
        disk.countDown()
        waitFor("the lock") { !opening() }
        assertFalse(exists(job.name))
    }

    /** Away for long enough (here: said so), the app is locked again on the way back, and its pages come back only with the unlock. */
    @Test fun theLockIsOnAgainAfterATimeAway() {
        store.updateSettings { it.copy(appLock = true) }
        disk.countDown()
        launch()
        waitFor("the lock at the opening") { !opening() }
        assertFalse(exists(job.name))
        // Unlocked, as the phone's own page would do.
        MainActivity.unlockedThisProcess = true
        remade()
        waitText(job.name)
        // Left for a moment: still open.
        homeAndBack()
        waitText(job.name)
        MainActivity.unlockedThisProcess = false
        homeAndBack()
        waitGone(job.name)
    }
}
