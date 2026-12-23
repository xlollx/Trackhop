package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkManager
import com.xlollx.songport.MainActivity
import com.xlollx.songport.NotificationAsk
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * Notifications are asked for after a run that went well, with a line that says why, not at "Sync now", and never
 * together with "Keep it up to date on its own?"; turning a schedule on asks at once. The phone here says that they are off: the real permission cannot be taken back
 * without Android ending the test, so Android's own question is counted, not shown.
 */
@RunWith(AndroidJUnit4::class)
class NotificationAskFlowTest : FlowTest() {
    /** How many times Android's question was asked for. */
    private val asked = AtomicInteger()

    @Before
    fun notificationsOffAndNeverAskedFor() {
        NotificationAsk.forget(app)
        NotificationAsk.allowed = { false }
        NotificationAsk.refused = { false }
        val job = SyncJob("job-1", "Road trip sync", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(job)) }; store.flush() }
    }

    @After
    fun asOnThePhone() {
        NotificationAsk.allowed = { Notifications.canPost(it) }
        NotificationAsk.refused = { false }
        NotificationAsk.forget(app)
    }

    private fun open() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        NotificationAsk.request = { asked.incrementAndGet() }
        waitText("Road trip sync")
    }

    private fun run(good: Boolean = true) {
        val before = store.data.reports.count { !it.partial }
        instr.runOnMainSync { Scheduler.runNow(app, "job-1") }
        waitFor("the run's report", 60_000) { store.data.reports.count { !it.partial } > before && SyncState.running.value.isEmpty() }
        // Its work over too: one asked for while it closes is taken for the same run, and starts nothing.
        waitFor("the run's work over") { WorkManager.getInstance(app).getWorkInfosForUniqueWork("run-job-1").get().all { it.state.isFinished } }
        assertEquals(store.data.reports.first().error, good, store.data.reports.first().ok)
    }

    private fun waitQuestion() = waitText(s(R.string.notif_ask_why))

    private fun waitCard() = waitText(s(R.string.schedule_offer_title))

    /** The first good run brings "Keep it up to date on its own?" alone; No thanks there, and the question comes with the next one. */
    private fun runPastTheCard() {
        run()
        waitCard()
        noQuestion("one question at a time: the card first")
        click(s(R.string.schedule_offer_no))
        waitGone(s(R.string.schedule_offer_title))
        noQuestion("not right after a No")
        run()
    }

    /** Long enough for the question to have come, were it due. */
    private fun noQuestion(why: String) {
        Thread.sleep(4_000)
        compose.waitForIdle()
        assertFalse(why, exists(s(R.string.notif_ask_why)))
    }

    @Test
    fun aGoodRunAsksWithTheReasonAndOnlyOnce() {
        open()
        noQuestion("nothing has run")
        runPastTheCard()
        assertEquals("Sync now itself asks nothing", 0, asked.get())
        waitQuestion()
        clickInDialog(s(R.string.bell_turn_on))
        waitFor("Android's question") { asked.get() == 1 }
        waitGone(s(R.string.notif_ask_why))
        run()
        noQuestion("asked once")
        assertEquals(1, asked.get())
    }

    @Test
    fun aScheduleTurnedOnFromTheCardAsksAndroidAndOursNeverShows() {
        open()
        run()
        waitCard()
        noQuestion("the card first")
        click(s(R.string.alerts_daily))
        waitFor("Android's question, directly") { asked.get() == 1 }
        waitFor("the schedule set") { com.xlollx.songport.sync.Timing.scheduled(store.job("job-1")!!) }
        waitGone(s(R.string.schedule_offer_title))
        noQuestion("Android's own was enough")
        run()
        noQuestion("nor after the next run")
        assertEquals(1, asked.get())
    }

    @Test
    fun theCardLeftUnansweredGivesWayAtTheNextRun() {
        open()
        run()
        waitCard()
        noQuestion("the card first")
        run()
        waitQuestion()
        assertFalse("never both", exists(s(R.string.schedule_offer_title)))
        assertEquals(0, asked.get())
    }

    @Test
    fun aRunThatFailedDoesNotAskTheNextGoodOneDoes() {
        FakeWorld.connected -= "deezer"
        open()
        run(good = false)
        noQuestion("a failure is not the moment")
        FakeWorld.connected += "deezer"
        runPastTheCard()
        waitQuestion()
        assertEquals(0, asked.get())
    }

    @Test
    fun notNowIsKeptAndAScheduleStillAsks() {
        open()
        runPastTheCard()
        waitQuestion()
        clickInDialog(s(R.string.support_prompt_later))
        waitGone(s(R.string.notif_ask_why))
        assertEquals("Not now asks nothing of Android", 0, asked.get())
        open()
        run()
        noQuestion("put off: not asked again after a run")
        // Kept up to date on its own: something will run with the app closed.
        instr.runOnMainSync {
            store.update { d -> d.copy(jobs = d.jobs.map { it.copy(schedule = com.xlollx.songport.model.Schedule.DAILY) }) }
            Scheduler.apply(app, store.job("job-1")!!)
        }
        waitFor("Android's question") { asked.get() == 1 }
    }

    @Test
    fun whoRanSyncsBeforeTheUpdateOrAnsweredNoIsNotAsked() {
        // Runs on record and nothing kept about the question: the version before asked at the first of them.
        open()
        runPastTheCard()
        waitQuestion()
        NotificationAsk.forget(app)
        open()
        noQuestion("asked by the version before")
        // Android's question answered with a No.
        instr.runOnMainSync { store.update { it.copy(reports = emptyList()) } }
        NotificationAsk.forget(app)
        NotificationAsk.refused = { true }
        open()
        run()
        run()
        noQuestion("answered No")
        assertEquals(0, asked.get())
    }

    /** The question in English and Italian (ui-out/failures/preview-notifications-*). */
    @Test
    fun picturesOfTheQuestion() {
        for (lang in listOf("en", "it")) {
            instr.runOnMainSync { store.update { it.copy(reports = emptyList(), scheduleOffer = null, scheduleOffered = emptySet()) } }
            NotificationAsk.forget(app)
            setLocale(lang)
            open()
            runPastTheCard()
            waitQuestion()
            Thread.sleep(1_000)
            snapshot("notifications-$lang")
        }
    }
}
