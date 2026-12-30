package com.xlollx.songport.flows

import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A service that lists the same playlist twice (a list read in pages, changed between one page and the next): two rows
 * with one key close the app as soon as both are on screen, every time the page is opened. It shows once.
 */
@RunWith(AndroidJUnit4::class)
class TwiceListedFlowTest : FlowTest() {
    @Before
    fun listedTwice() {
        val lists = FakeWorld.playlists.getValue("spotify")
        lists += lists.first { it.id == FakeWorld.SPOTIFY_ROAD }
        val deezer = FakeWorld.playlists.getValue("deezer")
        deezer += deezer.first()
    }

    private fun once(name: String) = assertEquals("rows of $name", 1, compose.onAllNodesWithText(name).fetchSemanticsNodes().size)

    @Test
    fun thePickerOfANewSync() {
        store.update {
            it.copy(jobs = listOf(SyncJob("job-1", "Trip copy", PlaylistRef("spotify", null, ""), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"))))
        }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Trip copy")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        openSourcePicker()
        waitText("Road Trip")
        compose.waitForIdle()
        once("Road Trip")
    }

    @Test
    fun theManagedPlaylists() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        compose.waitForIdle()
        once("Road Trip")
    }

    @Test
    fun theTransfer() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.tools_transfer_title))
        waitText("Road Trip", ms = 30_000)
        compose.waitForIdle()
        once("Road Trip")
    }
}
