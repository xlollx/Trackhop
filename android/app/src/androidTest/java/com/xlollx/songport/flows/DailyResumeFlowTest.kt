package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import org.junit.Test
import org.junit.runner.RunWith

/** The card of a sync that YouTube's limit of the day stopped before the end of a long playlist. */
@RunWith(AndroidJUnit4::class)
class DailyResumeFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "youtube")

    private val road = SyncJob("road", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("youtube", "PLroad", "Road Trip"), lastReportId = "r-road")

    private fun stopped() = SyncReport(
        id = "r-road", jobId = "road", jobName = "Road Trip", startedEpoch = System.currentTimeMillis() - 60_000, durationMs = 1000,
        sourceCount = 250, targetCount = 100, added = 100, searchInterrupted = true,
    )

    /** As 2.4.5 and 2.4.6 leave it: the pill says the run is incomplete, and nothing goes on by itself. */
    @Test
    fun aSyncStoppedBeforeThisVersion() {
        for (lang in listOf("en", "it")) {
            setLocale(lang)
            store.update { d: StoreData -> d.copy(jobs = listOf(road), reports = listOf(stopped())) }
            launch(tabIntent(MainActivity.TAB_SYNCS))
            waitText("Road Trip", substring = true)
            snapshot("resume-old-report-$lang")
        }
    }
}
