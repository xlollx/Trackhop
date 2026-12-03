package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.automation.Automation
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * MainActivity is exported, so any app can send it "Sync all" or "Run this sync". With automation
 * off (the default), only our own shortcuts (their token) run at once; anything else asks with one
 * tap, a question that survives the activity being made anew.
 */
@RunWith(AndroidJUnit4::class)
class ShortcutRunFlowTest : FlowTest() {
    private val job = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip"))

    private fun ran() = store.data.reports.any { it.jobId == job.id && !it.partial }

    private fun runIntent(token: String?) = mainIntent().setAction(MainActivity.ACTION_RUN_SYNC)
        .putExtra(Automation.EXTRA_SYNC, job.id).apply { token?.let { putExtra(Automation.EXTRA_TOKEN, it) } }

    @Test
    fun syncAllFromOutsideAsksFirstAndRunsOnTheTap() {
        instr.runOnMainSync { store.upsertJob(job) }
        launch(mainIntent().setAction(MainActivity.ACTION_SYNC_ALL))
        waitText(s(R.string.shortcut_sync_all_long))
        Thread.sleep(2_000)
        assertFalse("nothing runs before the tap", ran())
        // Made anew while asking: still asking, and still nothing ran.
        remade()
        waitText(s(R.string.shortcut_sync_all_long))
        assertFalse(ran())
        clickInDialog(s(R.string.sync_all))
        waitFor("the run's report", 60_000) { ran() }
    }

    @Test
    fun ourOwnShortcutRunsAtOnce() {
        instr.runOnMainSync { store.upsertJob(job) }
        launch(runIntent(Automation.shortcutToken(app)))
        waitFor("the run's report", 60_000) { ran() }
        assertFalse("not asked", exists(s(R.string.automation_shortcut_run, job.name)))
    }

    @Test
    fun anotherAppsRunIsAskedAndCancelRunsNothing() {
        instr.runOnMainSync { store.upsertJob(job) }
        launch(runIntent("not-the-token"))
        waitText(s(R.string.automation_shortcut_run, job.name))
        clickInDialog(s(R.string.cancel))
        Thread.sleep(2_000)
        assertFalse(ran())
        assertTrue(store.job(job.id) != null)
    }

    @Test
    fun withAutomationOnSyncAllRunsAtOnceAsForTasker() {
        instr.runOnMainSync {
            store.upsertJob(job)
            store.updateSettings { it.copy(automation = true) }
        }
        launch(mainIntent().setAction(MainActivity.ACTION_SYNC_ALL))
        waitFor("the run's report", 60_000) { ran() }
        assertFalse("not asked", exists(s(R.string.shortcut_sync_all_long)))
    }
}
