package com.xlollx.songport.flows

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.StatusBarNotification
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Constraints
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.xlollx.songport.MainActivity
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.OfflineQueue
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.SyncWorker
import com.xlollx.songport.ui.PAUSED_BAR_TAG
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Several syncs started at once share one ongoing notification: "3 syncs running", a line per
 * sync with its step, Pause all and Stop all. No second entry next to it (the bare "Syncing…" bar
 * WorkManager used to leave), and nothing ongoing once they are done.
 *
 * Pause is cooperative (the engine parks at its next step), and every surface tells the two
 * moments apart: "Pausing" while a step finishes, "Paused" once the engine waits, never "Syncing".
 */
@RunWith(AndroidJUnit4::class)
class SyncNotificationFlowTest : FlowTest() {
    // The sync pauses on its worker's thread with the screen open: "Paused" was once never drawn (see launchAsInTheApp).
    override val drawnAsInTheApp = true

    private val nm: NotificationManager get() = app.getSystemService(NotificationManager::class.java)

    /** The app's ongoing entries in the shade: progress, foreground service. */
    private fun ongoing(): List<StatusBarNotification> =
        nm.activeNotifications.filter { it.notification.flags and Notification.FLAG_ONGOING_EVENT != 0 || it.notification.channelId == Notifications.PROGRESS_CHANNEL_ID }

    private fun StatusBarNotification.title() = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun StatusBarNotification.actionTitles() = notification.actions.orEmpty().map { it.title.toString() }
    private fun StatusBarNotification.action(title: String) = notification.actions.orEmpty().first { it.title.toString() == title }
    private fun StatusBarNotification.lines() = notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() }
    private fun StatusBarNotification.text() = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    /** Nodes showing exactly [text]: the cards' status pills ("Syncing", "Pausing", "Paused"). */
    private fun count(text: String) = compose.onAllNodes(hasText(text, substring = false), useUnmergedTree = true).fetchSemanticsNodes().size

    /** Anything on screen still spinning or sweeping: an indeterminate progress indicator. */
    private fun indeterminate() = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate), useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    /**
     * A style whose cards draw the progress as a bar: on Vinyl, the default, it is the ring of the card's record, with
     * no bar to look at.
     */
    private fun cardsWithABar() = instr.runOnMainSync { store.updateSettings { it.copy(themeStyle = "satin") } }

    /** What the header's round Sync all button says it is doing ("3 syncs paused"): words for TalkBack, not a text. */
    private fun waitHeader(words: String) = waitNode("the header saying \"$words\"", hasContentDescription(words))

    @Test
    fun threeSyncsAtOnceShowOneOngoingNotification() {
        // Each target already exists, so each sync reads it too: a second place to hold them.
        synchronized(FakeWorld) {
            (1..3).forEach { i -> FakeWorld.playlists.getValue("deezer").add(FakeWorld.FakePlaylist("road-$i", "Road Trip $i", mutableListOf())) }
        }
        val jobs = (1..3).map { i ->
            SyncJob("job-$i", "Sync number $i", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "road-$i", "Road Trip $i"))
        }
        val ids = jobs.map { it.id }.toSet()
        // App state is written from the main thread.
        instr.runOnMainSync { store.update { it.copy(jobs = jobs) }; store.flush() }
        cardsWithABar()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Sync number 1")

        // Each sync waits at its first read until the test lets it go: all three run together.
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            jobs.forEach { Scheduler.runNow(app, it.id) }
            waitFor("three syncs running", 30_000) { SyncState.running.value.keys == jobs.map { it.id }.toSet() }
            // At their reads for real: paused before, each would wait at its first step, with nothing left to finish.
            waitFor("each reading its source", 30_000) { FakeWorld.heldReads.get() >= 3 }

            val title = plural(R.plurals.syncs_running, 3, 3)
            waitFor("one notification for the three syncs", 20_000) { ongoing().singleOrNull()?.title() == title }
            // The status line at the head of the list says it too, in its shorter words.
            waitText(plural(R.plurals.status_running, 3, 3))
            // It stays one: no late placeholder from another worker turns up beside it.
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) {
                val now = ongoing()
                assertEquals("ongoing notifications: ${now.map { "${it.id} ${it.title()}" }}", 1, now.size)
                Thread.sleep(200)
            }
            val n = ongoing().single()
            assertEquals(Notifications.PROGRESS_ID, n.id)
            assertEquals(Notifications.PROGRESS_CHANNEL_ID, n.notification.channelId)
            val lines = n.notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() }
            assertEquals(lines.toString(), 3, lines.size)
            jobs.forEach { j -> assertTrue("${j.name} in $lines", lines.any { it.startsWith(j.name) && it.contains(s(R.string.progress_fetch_source)) }) }
            assertEquals(listOf(s(R.string.sync_pause_all), s(R.string.sync_stop_all)), n.actionTitles())

            // Pause all, from the notification, while each sync is still reading its source: asked
            // for, not reached. "Pausing" everywhere, nothing says "Paused" yet, Resume all offered.
            n.action(s(R.string.sync_pause_all)).actionIntent.send()
            waitFor("all three pausing") { SyncState.paused.value == ids && jobs.all { SyncState.run(it.id) == SyncState.Run.PAUSING } }
            waitText(s(R.string.pill_pausing))
            assertEquals("no card says Syncing while pausing", 0, count(s(R.string.pill_running)))
            assertEquals("no card says Paused before the engine waits", 0, count(s(R.string.sync_paused)))
            waitFor("notification lines say Pausing…") {
                val now = ongoing().singleOrNull()
                now != null && now.title() == title && now.lines().size == 3 &&
                    now.lines().all { it.contains(s(R.string.sync_pausing_short)) && !it.contains(s(R.string.sync_paused)) } &&
                    now.actionTitles().contains(s(R.string.sync_resume_all))
            }

            // The reads end: each engine reaches its next step and waits there. Now they are paused.
            val second = CompletableDeferred<Unit>()
            FakeWorld.hold = second
            hold.complete(Unit)
            waitFor("all three parked", 20_000) { SyncState.parked.value == ids && jobs.all { SyncState.run(it.id) == SyncState.Run.PAUSED } }
            val pausedTitle = plural(R.plurals.syncs_paused, 3, 3)
            waitHeader(pausedTitle)
            waitText(plural(R.plurals.status_paused, 3, 3))
            waitText(s(R.string.sync_paused))
            waitGone(s(R.string.pill_pausing))
            assertEquals("no card says Syncing while paused", 0, count(s(R.string.pill_running)))
            assertEquals("the header no longer says running", 0, compose.onAllNodes(hasContentDescription(title), useUnmergedTree = true).fetchSemanticsNodes().size)
            waitNode("a frozen bar", hasTestTag(PAUSED_BAR_TAG))
            // Nothing spins: no spinner in the header, no sweeping card bar.
            waitFor("no moving progress indicator") { indeterminate() == 0 }
            waitFor("the notification says paused") {
                val now = ongoing().singleOrNull()
                now != null && now.title() == pausedTitle && now.lines().size == 3 &&
                    now.lines().all { it.contains(s(R.string.sync_paused) + " · ") && !it.contains(s(R.string.sync_pausing_short)) } &&
                    now.actionTitles() == listOf(s(R.string.sync_resume_all), s(R.string.sync_stop_all)) &&
                    !now.notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
            }
            assertEquals(1, ongoing().size)

            // A tap on the header's button resumes them all: back to running, held at the target's read.
            click(pausedTitle)
            waitFor("all three resumed") { SyncState.paused.value.isEmpty() && SyncState.parked.value.isEmpty() && SyncState.running.value.keys == ids }
            waitHeader(title)
            waitText(s(R.string.pill_running))
            assertEquals(0, count(s(R.string.sync_paused)))
            assertEquals(0, count(s(R.string.pill_pausing)))
            waitFor("the notification says running again") {
                val now = ongoing().singleOrNull()
                now != null && now.title() == title && now.actionTitles() == listOf(s(R.string.sync_pause_all), s(R.string.sync_stop_all)) &&
                    now.lines().none { it.contains(s(R.string.sync_paused)) || it.contains(s(R.string.sync_pausing_short)) }
            }
            assertEquals(1, ongoing().size)

            second.complete(Unit)
            waitFor("the three syncs done", 60_000) { SyncState.running.value.isEmpty() && store.data.reports.count { !it.partial } >= 3 }
            waitFor("no ongoing notification left", 20_000) { ongoing().isEmpty() }
        } finally {
            hold.complete(Unit)
            FakeWorld.hold?.complete(Unit)
            FakeWorld.hold = null
            SyncState.running.value.keys.forEach { SyncState.stop(it) }
            runCatching { waitFor("syncs finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
        jobs.forEach { j -> assertTrue("${j.name} ran", store.data.reports.any { it.jobId == j.id && it.ok }) }
    }

    /** Sync now tapped while the work of the last run is still closing: WorkManager took it for the same one, and it never ran. */
    @Test
    fun askedForAgainWhileTheLastRunClosesItRunsOnceMore() {
        val job = SyncJob("job-again", "Asked again", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip again"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(job.name)
        fun runs() = store.data.reports.count { it.jobId == job.id && !it.partial }
        var asked = false
        SyncWorker.beforeEnd = { id ->
            if (id == job.id && !asked) {
                asked = true
                assertFalse("the last run is over", job.id in SyncState.running.value)
                repeat(3) { Scheduler.runNow(app, job.id) }
            }
        }
        try {
            Scheduler.runNow(app, job.id)
            waitFor("the second run", 60_000) { runs() == 2 && SyncState.running.value.isEmpty() }
            Thread.sleep(1_500)
            assertEquals("three taps, one run", 2, runs())
        } finally { SyncWorker.beforeEnd = null }
    }

    /**
     * Stop while paused: one sync, paused from its card while it reads (Pausing), parked at its next
     * step (Paused, a still bar, Resume on the card), then stopped from the card. It ends.
     */
    @Test
    fun stopWhilePausedEndsTheSync() {
        val job = SyncJob("job-stop", "Paused then stopped", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip stop"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
        cardsWithABar()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(job.name)
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            Scheduler.runNow(app, job.id)
            waitFor("the sync running", 30_000) { job.id in SyncState.running.value }
            // Paused before its read it would never be "Pausing": see aPauseBeforeTheFirstStepWaitsThere.
            waitFor("reading its source", 30_000) { FakeWorld.heldReads.get() >= 1 }
            waitText(s(R.string.pill_running))
            clickDesc(s(R.string.sync_pause))
            waitFor("pausing") { SyncState.run(job.id) == SyncState.Run.PAUSING }
            waitText(s(R.string.pill_pausing))
            waitText(s(R.string.sync_pausing), substring = true)
            assertEquals(0, count(s(R.string.pill_running)))

            FakeWorld.hold = null
            hold.complete(Unit)
            waitFor("paused for real", 20_000) { SyncState.run(job.id) == SyncState.Run.PAUSED }
            waitText(s(R.string.sync_paused))
            waitText(s(R.string.sync_paused) + " · ", substring = true)
            waitNode("a frozen bar", hasTestTag(PAUSED_BAR_TAG))
            waitFor("no moving progress indicator") { indeterminate() == 0 }
            assertEquals(0, count(s(R.string.pill_running)))
            // The single-sync notification: "Paused · …", a still bar, Resume and Stop.
            waitFor("the notification says paused", 20_000) {
                val now = ongoing().singleOrNull()
                now != null && now.text().startsWith(s(R.string.sync_paused) + " · ") &&
                    now.actionTitles() == listOf(s(R.string.sync_resume), s(R.string.sync_stop)) &&
                    !now.notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
            }

            clickDesc(s(R.string.sync_stop))
            waitFor("the paused sync stopped", 30_000) { SyncState.running.value.isEmpty() }
            waitGone(s(R.string.sync_paused))
            waitGone(s(R.string.pill_running))
            waitFor("no ongoing notification left", 20_000) { ongoing().isEmpty() }
            assertFalse(SyncState.isPaused(job.id))
            assertTrue(SyncState.parked.value.isEmpty())
        } finally {
            hold.complete(Unit)
            FakeWorld.hold = null
            if (job.id in SyncState.running.value) SyncState.stop(job.id)
            runCatching { waitFor("sync finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }

    /** Pause tapped before the sync has come to its first step: it waits there, with nothing read, and Resume lets it go to its end. */
    @Test
    fun aPauseBeforeTheFirstStepWaitsThere() {
        val job = SyncJob("job-early", "Paused at once", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", null, "Road Trip early"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
        cardsWithABar()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(job.name)
        val start = CompletableDeferred<Unit>()
        val read = CompletableDeferred<Unit>()
        FakeWorld.holdStart = start
        FakeWorld.hold = read
        try {
            Scheduler.runNow(app, job.id)
            waitFor("the sync running", 30_000) { job.id in SyncState.running.value }
            clickDesc(s(R.string.sync_pause))
            waitFor("asked to pause") { SyncState.run(job.id) == SyncState.Run.PAUSING }
            start.complete(Unit)
            waitFor("paused at its first step", 20_000) { SyncState.run(job.id) == SyncState.Run.PAUSED }
            waitText(s(R.string.sync_paused))
            assertEquals("nothing is being read", 0, FakeWorld.heldReads.get())
            clickDesc(s(R.string.sync_resume))
            waitFor("reading its source", 20_000) { FakeWorld.heldReads.get() >= 1 }
            read.complete(Unit)
            waitFor("done", 60_000) { SyncState.running.value.isEmpty() && store.data.reports.any { it.jobId == job.id && it.ok && !it.partial } }
        } finally {
            start.complete(Unit); read.complete(Unit)
            FakeWorld.holdStart = null; FakeWorld.hold = null
            if (job.id in SyncState.running.value) SyncState.stop(job.id)
            runCatching { waitFor("sync finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }

    /**
     * Sync all with three syncs between the same two accounts: one at work, two that wait their turn, and one that
     * waits for the connection. The notification of the one at work offers Stop all as well; pressed, none of the
     * others starts, their history says stopped, and nothing is said to have failed.
     */
    @Test
    fun stopAllReachesTheSyncsThatWaitTheirTurn() {
        synchronized(FakeWorld) {
            (1..3).forEach { i -> FakeWorld.playlists.getValue("deezer").add(FakeWorld.FakePlaylist("turn-$i", "In turn $i", mutableListOf())) }
        }
        val jobs = (1..3).map { i ->
            SyncJob("turn-$i", "In turn $i", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "turn-$i", "In turn $i"))
        }
        // Turned off, so not of Sync all: asked for by itself without a connection.
        val offline = SyncJob("turn-net", "Without internet", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "turn-net", "Net"), enabled = false)
        instr.runOnMainSync { store.update { it.copy(jobs = jobs + offline) }; store.flush() }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("In turn 1")
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            OfflineQueue.add(app, offline.id)
            Scheduler.runNow(app, SyncWorker.ALL)
            waitFor("the first reading its source", 30_000) { FakeWorld.heldReads.get() >= 1 }
            val first = SyncState.running.value.keys.single()
            val others = jobs.map { it.id } - first
            // The very one seen is pressed: read again, it can be the bare one of the work's start, which WorkManager's service
            // puts up a moment late and SyncNotice replaces within 0.6 s (UI tests 51826862861).
            var offered: StatusBarNotification? = null
            waitFor("Stop all offered beside its own Stop", 20_000) {
                offered = ongoing().singleOrNull()?.takeIf { it.actionTitles() == listOf(s(R.string.sync_pause), s(R.string.sync_stop), s(R.string.sync_stop_all)) }
                offered != null
            }
            offered!!.action(s(R.string.sync_stop_all)).actionIntent.send()
            waitFor("the one at work asked to stop") { first in SyncState.stopping.value }
            waitFor("the others in the history as stopped") { others.all { id -> store.data.reports.any { it.jobId == id && it.stopped && it.ok } } }
            hold.complete(Unit)
            waitFor("the first ended", 30_000) { SyncState.running.value.isEmpty() && store.data.reports.any { it.jobId == first && !it.ok } }
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) { assertTrue("none starts after it", SyncState.running.value.isEmpty()); Thread.sleep(100) }
            assertTrue("nothing written", jobs.all { FakeWorld.playlist("deezer", it.name)!!.tracks.isEmpty() })
            assertFalse("nor does it start once the connection is back", offline.id in OfflineQueue.waiting.value)
            assertTrue(store.data.jobs.filter { it.id != offline.id }.all { it.enabled })
            waitFor("no ongoing notification left", 20_000) { ongoing().isEmpty() }
        } finally {
            hold.complete(Unit)
            FakeWorld.hold = null
            OfflineQueue.cancel(app, offline.id)
            SyncState.running.value.keys.forEach { SyncState.stop(it) }
            runCatching { waitFor("syncs finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
        // The next Sync all is whole.
        Scheduler.runNow(app, SyncWorker.ALL)
        waitFor("all three copied", 90_000) { jobs.all { FakeWorld.playlist("deezer", it.name)!!.tracks.isNotEmpty() } && SyncState.running.value.isEmpty() }
    }

    /** Android takes some seconds to say that a phone plugged in again charges: unplugged before that, nothing changes for it, and it stops no work. */
    private fun waitForCharging() {
        val waited = runCatching { waitFor("a phone that charges", 60_000) { app.getSystemService(android.os.BatteryManager::class.java).isCharging } }
        // A real phone of a test farm hangs on its charger with a full battery, and Android does not call that charging: nothing to try there.
        if (android.os.Build.HARDWARE != "ranchu") org.junit.Assume.assumeTrue("this phone does not charge", waited.isSuccess)
        waited.getOrThrow()
    }

    /**
     * A sync paused for longer than Android lets its work last (ten minutes for a scheduled one): the work is stopped,
     * and started again while the sync still waits for Resume, with nothing to do. Resumed, the sync goes on to its end;
     * it stopped there without a word, until its next schedule, if it had one. Here the work asks for a phone that charges:
     * that is how the test has Android stop it and start it again (never a low battery: the system's own dialog about it
     * stays over the tests that follow).
     */
    @Test
    fun aPausedRunThatAndroidStoppedGoesOnWhenResumed() {
        waitForCharging()
        val job = SyncJob("job-long-pause", "Paused for long", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "long-pause", "Paused for long"))
        synchronized(FakeWorld) { FakeWorld.playlists.getValue("deezer").add(FakeWorld.FakePlaylist("long-pause", job.name, mutableListOf())) }
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
        val wm = WorkManager.getInstance(app)
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setInputData(workDataOf(SyncWorker.KEY_JOB to job.id, SyncWorker.KEY_SCHEDULED to true))
            .build()
        fun state() = wm.getWorkInfoById(work.id).get()?.state
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            wm.enqueue(work)
            waitFor("reading its source", 60_000) { FakeWorld.heldReads.get() >= 1 }
            SyncState.pause(job.id)
            FakeWorld.hold = null
            hold.complete(Unit)
            waitFor("paused for real", 20_000) { SyncState.run(job.id) == SyncState.Run.PAUSED }
            waitForCharging()
            shell("dumpsys battery unplug"); shell("dumpsys battery set status 3")
            waitFor("its work stopped by Android", 60_000) { state() == WorkInfo.State.ENQUEUED }
            assertEquals("still paused", SyncState.Run.PAUSED, SyncState.run(job.id))
            shell("dumpsys battery reset")
            waitFor("its work started again, and over", 180_000) { state() == WorkInfo.State.SUCCEEDED }
            assertEquals("still paused", SyncState.Run.PAUSED, SyncState.run(job.id))
            SyncState.resume(job.id)
            waitFor("it goes on to its end", 60_000) { SyncState.running.value.isEmpty() && store.data.reports.any { it.jobId == job.id && it.ok && !it.partial } }
            assertEquals(6, FakeWorld.playlist("deezer", job.name)!!.tracks.size)
            assertEquals("once", 1, store.data.reports.count { it.jobId == job.id })
        } finally {
            shell("dumpsys battery reset")
            hold.complete(Unit)
            FakeWorld.hold = null
            wm.cancelWorkById(work.id)
            SyncState.running.value.keys.forEach { SyncState.stop(it) }
            runCatching { waitFor("syncs finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }

    /** Paused, its work stopped by Android, then Stop: the start Android still owes that work is not a new run. It ran again, though the person had stopped it. */
    @Test
    fun aPausedRunStoppedByThePersonDoesNotStartAgain() {
        val job = SyncJob("job-pause-stop", "Paused then stopped", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "pause-stop", "Paused then stopped"))
        synchronized(FakeWorld) { FakeWorld.playlists.getValue("deezer").add(FakeWorld.FakePlaylist("pause-stop", job.name, mutableListOf())) }
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
        val wm = WorkManager.getInstance(app)
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setInputData(workDataOf(SyncWorker.KEY_JOB to job.id, SyncWorker.KEY_SCHEDULED to true))
            .build()
        fun state() = wm.getWorkInfoById(work.id).get()?.state
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            wm.enqueue(work)
            waitFor("reading its source", 60_000) { FakeWorld.heldReads.get() >= 1 }
            SyncState.pause(job.id)
            FakeWorld.hold = null
            hold.complete(Unit)
            waitFor("paused for real", 20_000) { SyncState.run(job.id) == SyncState.Run.PAUSED }
            waitForCharging()
            shell("dumpsys battery unplug"); shell("dumpsys battery set status 3")
            waitFor("its work stopped by Android", 60_000) { state() == WorkInfo.State.ENQUEUED }
            SyncState.stop(job.id)
            waitFor("stopped", 20_000) { SyncState.running.value.isEmpty() }
            shell("dumpsys battery reset")
            waitFor("its work started again, and over", 180_000) { state() == WorkInfo.State.SUCCEEDED }
            assertTrue("nothing runs", SyncState.running.value.isEmpty())
            assertTrue("nothing written", FakeWorld.playlist("deezer", job.name)!!.tracks.isEmpty())
            assertTrue("no run after the stop", store.data.reports.none { it.jobId == job.id && it.ok })
        } finally {
            shell("dumpsys battery reset")
            hold.complete(Unit)
            FakeWorld.hold = null
            wm.cancelWorkById(work.id)
            SyncState.running.value.keys.forEach { SyncState.stop(it) }
            runCatching { waitFor("syncs finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }

    /** The same of three syncs in one work ("Pause all" on a batch between the same two accounts): the two that wait do not start under the pause, and all three get there on Resume. */
    @Test
    fun aPausedBatchThatAndroidStoppedGoesOnWhenResumed() {
        waitForCharging()
        val jobs = (1..3).map { i ->
            SyncJob("batch-pause-$i", "Batch paused $i", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", "batch-pause-$i", "Batch paused $i"))
        }
        synchronized(FakeWorld) { jobs.forEach { FakeWorld.playlists.getValue("deezer").add(FakeWorld.FakePlaylist(it.id, it.name, mutableListOf())) } }
        instr.runOnMainSync { store.update { it.copy(jobs = jobs) }; store.flush() }
        val wm = WorkManager.getInstance(app)
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
            .setInputData(workDataOf(SyncWorker.KEY_JOB to "batch-long-pause", SyncWorker.KEY_JOBS to jobs.map { it.id }.toTypedArray(), SyncWorker.KEY_SCHEDULED to true))
            .build()
        fun state() = wm.getWorkInfoById(work.id).get()?.state
        val hold = CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            wm.enqueue(work)
            waitFor("the first reading its source", 60_000) { FakeWorld.heldReads.get() >= 1 }
            val first = SyncState.running.value.keys.single()
            SyncState.pauseAll()
            FakeWorld.hold = null
            hold.complete(Unit)
            waitFor("paused for real", 20_000) { SyncState.run(first) == SyncState.Run.PAUSED }
            waitForCharging()
            shell("dumpsys battery unplug"); shell("dumpsys battery set status 3")
            waitFor("its work stopped by Android", 60_000) { state() == WorkInfo.State.ENQUEUED }
            shell("dumpsys battery reset")
            waitFor("started again, the next one waits under the pause too", 180_000) {
                SyncState.running.value.size == 2 && SyncState.running.value.keys.all { SyncState.run(it) == SyncState.Run.PAUSED }
            }
            assertTrue("nothing written under the pause", jobs.all { FakeWorld.playlist("deezer", it.name)!!.tracks.isEmpty() })
            SyncState.resumeAll()
            waitFor("all three at their end", 90_000) { SyncState.running.value.isEmpty() && jobs.all { j -> store.data.reports.any { it.jobId == j.id && it.ok && !it.partial } } }
            jobs.forEach { assertEquals(it.name, 6, FakeWorld.playlist("deezer", it.name)!!.tracks.size) }
        } finally {
            shell("dumpsys battery reset")
            hold.complete(Unit)
            FakeWorld.hold = null
            wm.cancelWorkById(work.id)
            SyncState.stopAll()
            runCatching { waitFor("syncs finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }
}
