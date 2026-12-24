package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.DailyResume
import com.xlollx.songport.sync.QuotaMeter
import com.xlollx.songport.sync.ScheduleOffer
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.SyncWorker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The card of a sync that YouTube's limit of the day stopped before the end of a long playlist. */
@RunWith(AndroidJUnit4::class)
class DailyResumeFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "youtube")

    private val road = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("youtube", "PLroad", "Road Trip"))

    private fun report() = SyncReport(
        id = "r-road", jobId = "road", jobName = "Road Trip", startedEpoch = System.currentTimeMillis() - 60_000, durationMs = 1000,
        sourceCount = 250, targetCount = 0, added = 100, searchInterrupted = true,
    )

    private fun seed(r: SyncReport) {
        store.update { d: StoreData -> d.copy(jobs = listOf(road), reports = emptyList(), dailyResume = emptyMap(), scheduleOffer = null, scheduleOffered = emptySet()) }
        store.addReport(r)
    }

    @After fun nothingWaits() { WorkManager.getInstance(app).cancelAllWorkByTag(Scheduler.resumeTag("road")).result.get() }

    /** The continuations of the sync that WorkManager holds. */
    private fun waiting() = WorkManager.getInstance(app).getWorkInfosByTag(Scheduler.resumeTag("road")).get()
        .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.BLOCKED }

    /** Its card says that it goes on by itself, WorkManager has one run for it, and the person can say no and yes again. */
    @Test
    fun itGoesOnByItselfAndCanBeToldNotTo() {
        seed(report().copy(dailyStop = DailyStop("youtube", QuotaMeter.renewal())))
        Scheduler.applyAll(app)
        Scheduler.applyResumes(app)
        waitFor("one continuation, asked twice") { waiting().size == 1 }
        launchAsInTheApp(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.resume_pill))
        click(s(R.string.resume_stop))
        waitText(s(R.string.resume_off_line))
        waitText(s(R.string.pill_incomplete))
        assertTrue(store.data.dailyResume.getValue("road").off)
        waitFor("no continuation") { waiting().isEmpty() }
        click(s(R.string.resume_on))
        waitText(s(R.string.resume_pill))
        waitFor("the continuation again") { waiting().size == 1 }
        assertFalse(store.data.dailyResume.getValue("road").off)
    }

    /** The card alone, and with the offer to keep the playlist up to date above it. */
    @Test
    fun theCardInTwoLanguages() {
        for (lang in listOf("en", "it")) {
            setLocale(lang)
            seed(report().copy(dailyStop = DailyStop("youtube", QuotaMeter.renewal())))
            launchAsInTheApp(tabIntent(MainActivity.TAB_SYNCS))
            waitText(s(R.string.resume_stop))
            snapshot("resume-card-$lang")
            store.update { ScheduleOffer.after(it, it.reports.first(), byHand = true) }
            assertEquals("the offer is made: ${store.data.scheduleOffered}, ${store.data.reports.map { it.id }}", "road", ScheduleOffer.open(store.data)?.id)
            waitText(s(R.string.schedule_offer_body_resume, "Road Trip"))
            snapshot("resume-offer-$lang")
        }
    }

    /** The list stays open while the sync runs for real: the offer comes when the run ends, and follows the next one. */
    @Test
    fun theOfferComesWhileTheListIsOpen() {
        for (lang in listOf("en", "it")) {
            setLocale(lang)
            // A playlist of its own for each language: a song the last run added to this one, and gone from it since, is
            // taken as there and not shown, so it is not added again. Which song gets the last search changes.
            val list = "PLroad-$lang"
            FakeWorld.playlists["youtube"] = mutableListOf(FakeWorld.FakePlaylist(list, "Road Trip", mutableListOf()))
            store.update { d: StoreData -> d.copy(jobs = listOf(road.copy(target = road.target.copy(playlistId = list))), reports = emptyList(), dailyResume = emptyMap(), matchCache = emptyMap(), scheduleOffer = null, scheduleOffered = emptySet()) }
            FakeWorld.youtubeSearches = 5
            launchAsInTheApp(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Road Trip")
            clickDesc(s(R.string.run_now))
            waitText(s(R.string.schedule_offer_body_resume, "Road Trip"), 30_000)
            waitText(s(R.string.resume_pill))
            assertEquals(5, FakeWorld.playlist("youtube", "Road Trip")!!.tracks.size)
            snapshot("resume-live-$lang")
            // The rest, by hand: the copy is done, and the offer says so.
            FakeWorld.youtubeSearches = 100
            clickDesc(s(R.string.run_now))
            waitText(s(R.string.schedule_offer_body, "Road Trip"), 30_000)
            waitGone(s(R.string.resume_stop))
            assertEquals(8, FakeWorld.playlist("youtube", "Road Trip")!!.tracks.size)
        }
    }

    /** As 2.4.5 and 2.4.6 leave it: nothing starts by itself, the card offers it. */
    @Test
    fun aSyncStoppedBeforeThisVersion() {
        for (lang in listOf("en", "it")) {
            setLocale(lang)
            // The note 2.4.6 wrote when it was the limit of the day.
            seed(report().copy(notes = listOf("100 of 250 tracks searched, then YouTube's daily limit was used up (set by Google, not by Trackhop).")))
            Scheduler.applyAll(app)
            launchAsInTheApp(tabIntent(MainActivity.TAB_SYNCS))
            waitText(s(R.string.resume_on))
            assertEquals(emptyList<WorkInfo>(), waiting())
            snapshot("resume-old-report-$lang")
        }
        click(s(R.string.resume_on))
        waitText(s(R.string.resume_pill))
        assertTrue(DailyResume.active(store.data, "road") != null)
    }

    /** The sync is edited while it goes on after the limit: that run comes to its end. It was cancelled there, half done and without a word. */
    @Test
    fun anEditWhileItGoesOnDoesNotCutItOff() {
        FakeWorld.playlists["youtube"] = mutableListOf(FakeWorld.FakePlaylist("PLroad", "Road Trip", mutableListOf()))
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        FakeWorld.hold = hold
        try {
            // Renewed two hours ago: it goes on now.
            seed(report().copy(dailyStop = DailyStop("youtube", System.currentTimeMillis() - 2 * 3_600_000L)))
            // The continuation as Scheduler.applyResume asks for it, but for the network: this emulator has none.
            WorkManager.getInstance(app).enqueue(
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setInputData(workDataOf(SyncWorker.KEY_JOB to "road", SyncWorker.KEY_SCHEDULED to true, SyncWorker.KEY_RESUME to true))
                    .addTag(Scheduler.resumeTag("road")).build(),
            )
            waitFor("it goes on, reading its source", 30_000) { "road" in SyncState.running.value && FakeWorld.heldReads.get() >= 1 }
            store.update { d -> d.copy(jobs = d.jobs.map { it.copy(name = "Road Trip, edited") }) }
            Scheduler.apply(app, store.job("road")!!)
            Scheduler.setResume(app, listOf("road"), false)
            val end = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < end) {
                assertTrue("still at work: ${waiting().map { it.state }}", waiting().any { it.state == WorkInfo.State.RUNNING } && "road" in SyncState.running.value)
                Thread.sleep(200)
            }
            hold.complete(Unit)
            waitFor("its report", 60_000) { "road" !in SyncState.running.value && store.data.reports.any { it.id != "r-road" && it.jobId == "road" } }
            val r = store.data.reports.first { it.id != "r-road" }
            assertTrue("${r.error}", r.ok)
            assertEquals(8, FakeWorld.playlist("youtube", "Road Trip")!!.tracks.size)
        } finally {
            hold.complete(Unit)
            FakeWorld.hold = null
            runCatching { waitFor("sync finished", 60_000) { SyncState.running.value.isEmpty() } }
        }
    }
}
