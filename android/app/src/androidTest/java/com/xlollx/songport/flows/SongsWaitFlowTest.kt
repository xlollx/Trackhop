package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.Providers
import org.junit.Test
import org.junit.runner.RunWith

/** A target that listed fewer songs than it holds: the card says how many wait, and a tap leads to the reason. */
@RunWith(AndroidJUnit4::class)
class SongsWaitFlowTest : FlowTest() {
    @Test
    fun theCardSaysHowManyWaitAndTheLogWhy() {
        val now = System.currentTimeMillis()
        val why = s(R.string.note_adds_wait_listing, 50, Providers.byId("deezer")!!.displayName, 150, 200)
        store.upsertJob(SyncJob("waits", "Road trip", PlaylistRef("spotify", "sp-road", "Road trip"), PlaylistRef("deezer", "dz-road", "Road trip"), createdEpoch = now, lastRunEpoch = now, lastReportId = "waits-r"))
        store.update { it.copy(reports = it.reports + SyncReport("waits-r", "waits", "Road trip", now, 4_000, sourceCount = 200, targetCount = 150, targetId = "dz-road", addsWaiting = 50, notes = listOf(why))) }
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        val pill = s(R.string.adds_waiting, 50)
        waitText(pill)
        snapshot("songs-wait-card")
        click(pill)
        waitText(why)
        snapshot("songs-wait-log")
    }
}
