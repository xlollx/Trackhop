package com.xlollx.songport.flows

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Missing on my server › Also save to a folder: what was chosen (the formats, one file per sync) stays
 * when Android makes the activity anew, and a folder the app can no longer reach is said on the form.
 */
@RunWith(AndroidJUnit4::class)
class WantedFolderFlowTest : FlowTest() {
    override val connectedAtStart: List<String> = listOf("spotify", "deezer", "jellyfin")

    @Before fun aSyncToMyServerAndAFolderChosen() {
        val job = SyncJob("j", "To Jelly", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("jellyfin", "t", "Road Trip"), lastReportId = "r")
        val missing = listOf(Track("m1", "Hey Jude", listOf("The Beatles")))
        store.update { d ->
            d.copy(
                jobs = listOf(job),
                reports = listOf(SyncReport(id = "r", jobId = "j", jobName = "To Jelly", startedEpoch = 1, durationMs = 1, sourceCount = 5, unmatched = missing.map { it.toString() }, unmatchedTracks = missing)),
                // A folder the app holds no permission for: the form says so, nothing is written, the sync is not touched.
                settings = d.settings.copy(wantedFolder = "content://com.android.externalstorage.documents/tree/primary%3AMusic%2FLists", wantedFolderFormats = "csv"),
            )
        }
    }

    @Test
    fun theChosenFormatsAndTheLostFolderNoticeStayWhenTheActivityIsMadeAnew() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click("Jellyfin", substring = true)
        click(s(R.string.tools_wanted_title))
        waitText(s(R.string.wanted_folder_title))
        waitText(s(R.string.wanted_folder_lost))
        click("JSON")
        waitFor("JSON saved in the settings") { store.data.settings.wantedFolderFormats.split(',').toSet() == setOf("csv", "json") }
        remade()
        waitText(s(R.string.wanted_folder_title))
        waitText(s(R.string.wanted_folder_lost))
        assertEquals(setOf("csv", "json"), store.data.settings.wantedFolderFormats.split(',').toSet())
    }
}
