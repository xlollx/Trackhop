package com.xlollx.songport.update

import com.xlollx.songport.model.SyncReport

/**
 * When the Google Play build may ask Google Play to show its own review prompt (update/StoreReview.kt,
 * Play build only; the other builds never ask and carry no library for it). Two questions, answered here
 * with no Android in them:
 *
 *  - [due]: has the person earned it. The welcome is behind them, the latest [GOOD_RUNS] runs all went
 *    well, it was never asked or not for [GAP_MS], and a flow that ran to its end was the one chance.
 *  - [calm]: is this the moment. Back on the Syncs tab, nothing over it, nothing running, no first-run step.
 *
 * Google Play itself decides whether anything is shown (its own quota) and never says whether a review was
 * left. No text, question or button of ours goes with it: only the official flow is launched.
 */
object ReviewPolicy {
    /**
     * This many runs, the latest ones, all without an error. An error among them (or a run that stopped
     * before writing) holds the question back until that many clean runs have followed it: a failure
     * starts the count again, it is not merely left out of it.
     */
    const val GOOD_RUNS = 5

    /** The least time between two requests, when the first did not run to its end: six months. */
    const val GAP_MS = 183L * 24 * 60 * 60 * 1000

    /** How long the screen must stay calm before the question; any change in the meantime cancels the wait. */
    const val SETTLE_MS = 3_000L

    /**
     * What is kept on this phone between two questions. [lastAskedMs]: when Google Play was last asked (0:
     * never). [done]: its flow was started and ran to its end, whether or not a prompt was shown (Google
     * Play does not say, and the one chance is used): it is never asked again.
     */
    class State(val lastAskedMs: Long, val done: Boolean)

    /**
     * Whether the person has earned the question. [reports] newest first, as the store keeps them;
     * [onboarded]: the welcome has been through (never during the first run).
     *
     * A run is a complete report: a partial one is a run still going, and one skipped because nothing had
     * changed (or because another device was writing) did nothing, so it neither counts nor hides a failure. Nor
     * does one that a service's limit cut short (a long copy to YouTube takes days): only the run that finishes it.
     * The newest run is the one that just ended and must have done something; it and the runs before it,
     * [GOOD_RUNS] in all, must be without an error: never after an error or a run that stopped before writing.
     */
    fun due(reports: List<SyncReport>, state: State, nowMs: Long, onboarded: Boolean = true): Boolean {
        if (!onboarded || state.done) return false
        if (state.lastAskedMs != 0L && nowMs - state.lastAskedMs < GAP_MS) return false
        val runs = reports.filter { !it.partial }
        val newest = runs.firstOrNull() ?: return false
        if (newest.skipped || newest.unfinished) return false
        val latest = runs.filter { !it.skipped && !(it.ok && it.unfinished) }.take(GOOD_RUNS)
        return latest.size == GOOD_RUNS && latest.all { it.ok && it.targetShrunkFrom == 0 }
    }

    /**
     * What the app is showing at the moment the question could be asked. Each one that is set holds it
     * back: the person may be in the middle of something, or a dialog may be open.
     */
    class Moment(
        /** The Syncs tab, the main screen, is showing (not another tab). */
        val onSyncsTab: Boolean,
        /** A page, the sync editor or the preview covers the tabs. */
        val pageOpen: Boolean,
        /** A dialog or sheet the screen itself shows is open (new sync, a shared link, What's new...). */
        val sheetOpen: Boolean,
        /** Any other window has the focus: a menu, a permission prompt, the lock screen, another app. */
        val covered: Boolean,
        /** A sync is running. */
        val syncRunning: Boolean,
        /** The welcome, the guided first sync or the first service's steps are on. */
        val firstRun: Boolean,
        /** Syncs are being ticked to change several at once. */
        val selecting: Boolean,
    )

    /** A calm moment: the Syncs tab with nothing over it, nothing running and nobody in the middle of a task. */
    fun calm(m: Moment): Boolean =
        m.onSyncsTab && !m.pageOpen && !m.sheetOpen && !m.covered && !m.syncRunning && !m.firstRun && !m.selecting
}
