package com.xlollx.songport.update

import com.xlollx.songport.model.SyncReport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When, and at which moment, the Google Play build may ask for Google Play's review prompt. */
class ReviewPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    /** A run that did something (ten songs read, two added); [skipped]: nothing read, nothing written (unchanged, or another device was writing). */
    private fun run(error: String? = null, partial: Boolean = false, shrunk: Int = 0, skipped: Boolean = false) =
        SyncReport(
            id = "r", jobId = "j", jobName = "n", startedEpoch = 0, durationMs = 1,
            sourceCount = if (skipped) 0 else 10, added = if (skipped) 0 else 2,
            error = error, partial = partial, targetShrunkFrom = shrunk,
        )
    private val never = ReviewPolicy.State(lastAskedMs = 0, done = false)
    private val good = List(ReviewPolicy.GOOD_RUNS) { run() }

    @Test fun theProductRulesStayWhereTheyWereSet() {
        // 3 to 5 syncs that went well, at least six months before a second ask, a few seconds of calm before it:
        // moving any of these is a product decision, not a tweak.
        assertTrue(ReviewPolicy.GOOD_RUNS in 3..5)
        assertTrue(ReviewPolicy.GAP_MS >= 180 * day)
        assertTrue(ReviewPolicy.SETTLE_MS in 1_000L..10_000L)
    }

    @Test fun afterEnoughSyncsThatWentWell() {
        assertTrue(ReviewPolicy.due(good, never, now))
        assertFalse("too few runs yet", ReviewPolicy.due(good.drop(1), never, now))
        assertFalse(ReviewPolicy.due(emptyList(), never, now))
        // More than enough is as good as enough.
        assertTrue(ReviewPolicy.due(good + good, never, now))
    }

    @Test fun neverDuringTheFirstRun() {
        assertFalse("the welcome is not through", ReviewPolicy.due(good, never, now, onboarded = false))
        assertTrue(ReviewPolicy.due(good, never, now, onboarded = true))
        // Not even with everything else in order, long after: onboarding is its own condition.
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(now - 400 * day, false), now, onboarded = false))
    }

    @Test fun neverAfterAnError() {
        assertFalse("the run that just ended failed", ReviewPolicy.due(listOf(run(error = "boom")) + good, never, now))
        assertFalse("one of the latest failed", ReviewPolicy.due(good.take(3) + run(error = "boom") + good, never, now))
        assertFalse("a run that stopped before writing", ReviewPolicy.due(listOf(run(error = "shrunk", shrunk = 40)) + good, never, now))
        assertFalse("even one reported without its error", ReviewPolicy.due(listOf(run(shrunk = 40)) + good, never, now))
        // A partial report is not a run: it neither counts nor hides a failure behind it.
        assertTrue(ReviewPolicy.due(listOf(run(partial = true)) + good, never, now))
        assertFalse(ReviewPolicy.due(listOf(run(partial = true), run(error = "boom")) + good, never, now))
    }

    @Test fun aCopyThatTakesDaysIsOneRunAndOnlyOnceDone() {
        val stopped = run().copy(searchInterrupted = true, dailyStop = com.xlollx.songport.model.DailyStop("youtube", 1))
        assertFalse("not done yet", ReviewPolicy.due(listOf(stopped) + good, never, now))
        assertFalse("its days are not runs of their own", ReviewPolicy.due(listOf(run()) + List(ReviewPolicy.GOOD_RUNS) { stopped }, never, now))
        assertTrue("done", ReviewPolicy.due(listOf(run(), stopped, stopped) + good.drop(1), never, now))
        assertFalse("nor do they hide a failure", ReviewPolicy.due(listOf(run(), stopped, run(error = "boom")) + good, never, now))
    }

    @Test fun anErrorStartsTheCountAgain() {
        // Decided: a failure is not just left out of the count, it restarts it. The question waits until
        // GOOD_RUNS clean runs have followed it, however many good ones came before.
        val failure = run(error = "boom")
        assertFalse("one clean run after it", ReviewPolicy.due(listOf(run()) + failure + good, never, now))
        assertFalse("one short of enough", ReviewPolicy.due(List(ReviewPolicy.GOOD_RUNS - 1) { run() } + failure + good, never, now))
        assertTrue("enough clean runs after it", ReviewPolicy.due(good + failure + good, never, now))
    }

    @Test fun aRunThatDidNothingIsNotARun() {
        // Skipped (unchanged, or another device was writing): nothing happened, so there is no good moment...
        assertFalse("the newest run did nothing", ReviewPolicy.due(listOf(run(skipped = true)) + good, never, now))
        assertFalse(ReviewPolicy.due(List(ReviewPolicy.GOOD_RUNS) { run(skipped = true) }, never, now))
        // ...it does not count towards the five either, nor hide a failure.
        assertTrue("a skipped one among them is left out", ReviewPolicy.due(good.take(2) + run(skipped = true) + good.drop(2), never, now))
        assertFalse("not counted", ReviewPolicy.due(good.drop(1) + run(skipped = true), never, now))
        assertFalse("not hiding an error", ReviewPolicy.due(listOf(run(), run(skipped = true), run(error = "boom")) + List(3) { run() }, never, now))
    }

    @Test fun atMostOnceEveryFewMonths() {
        // Six months (183 days) from the last request that did not run to its end.
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(now - 30 * day, false), now))
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(now - 121 * day, false), now))
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(now - 182 * day, false), now))
        assertTrue(ReviewPolicy.due(good, ReviewPolicy.State(now - 184 * day, false), now))
        assertTrue(ReviewPolicy.due(good, ReviewPolicy.State(now - 400 * day, false), now))
    }

    @Test fun neverAgainOnceTheFlowRanToItsEnd() {
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(now - 400 * day, done = true), now))
        assertFalse(ReviewPolicy.due(good, ReviewPolicy.State(lastAskedMs = 0, done = true), now))
    }

    private fun moment(
        onSyncsTab: Boolean = true, pageOpen: Boolean = false, sheetOpen: Boolean = false, covered: Boolean = false,
        syncRunning: Boolean = false, firstRun: Boolean = false, selecting: Boolean = false,
    ) = ReviewPolicy.Moment(onSyncsTab, pageOpen, sheetOpen, covered, syncRunning, firstRun, selecting)

    @Test fun aCalmMomentIsTheSyncsTabWithNothingOverIt() {
        assertTrue(ReviewPolicy.calm(moment()))
    }

    @Test fun neverMidFlowNorOverADialog() {
        assertFalse("another tab", ReviewPolicy.calm(moment(onSyncsTab = false)))
        assertFalse("the editor, the preview or any page", ReviewPolicy.calm(moment(pageOpen = true)))
        assertFalse("a dialog or sheet of the screen", ReviewPolicy.calm(moment(sheetOpen = true)))
        assertFalse("a menu, a permission prompt, another window", ReviewPolicy.calm(moment(covered = true)))
        assertFalse("a sync is running", ReviewPolicy.calm(moment(syncRunning = true)))
        assertFalse("the welcome, the tour, the first sync", ReviewPolicy.calm(moment(firstRun = true)))
        assertFalse("syncs are being ticked", ReviewPolicy.calm(moment(selecting = true)))
        assertFalse("everything at once", ReviewPolicy.calm(moment(false, true, true, true, true, true, true)))
    }
}
