package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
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
        val odd = ArrayList<String>()
        for (round in 1..80) {
            val lang = if (round % 2 == 1) "en" else "it"
            setLocale(lang)
            android.util.Log.i("PROBE", "round $round")
            FakeWorld.playlists["youtube"] = mutableListOf(FakeWorld.FakePlaylist("PLroad-$round", "Road Trip", mutableListOf()))
            store.update { d: StoreData -> d.copy(jobs = listOf(road.copy(target = road.target.copy(playlistId = "PLroad-$round"))), reports = emptyList(), dailyResume = emptyMap(), matchCache = emptyMap(), scheduleOffer = null, scheduleOffered = emptySet()) }
            FakeWorld.youtubeSearches = 5
            launchAsInTheApp(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Road Trip")
            clickDesc(s(R.string.run_now))
            waitText(s(R.string.schedule_offer_body_resume, "Road Trip"), 30_000)
            waitText(s(R.string.resume_pill))
            FakeWorld.playlist("youtube", "Road Trip")!!.tracks.size.let { n -> if (n != 5) { odd += "round $round: $n"; android.util.Log.i("PROBE", "ODD round $round: $n; ${store.data.reports.lastOrNull()}") } }
            snapshot("resume-live-$lang")
            // The rest, by hand: the copy is done, and the offer says so.
            FakeWorld.youtubeSearches = 100
            clickDesc(s(R.string.run_now))
            waitText(s(R.string.schedule_offer_body, "Road Trip"), 30_000)
            waitGone(s(R.string.resume_stop))
            assertEquals(8, FakeWorld.playlist("youtube", "Road Trip")!!.tracks.size)
        }
        assertEquals(emptyList<String>(), odd)
    }

    /** As 2.4.5 and 2.4.6 leave it: nothing starts by itself, the card offers it. */
    @Test
    fun aSyncStoppedBeforeThisVersion() {
        for (lang in listOf("en", "it")) {
            setLocale(lang)
            seed(report())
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
}
