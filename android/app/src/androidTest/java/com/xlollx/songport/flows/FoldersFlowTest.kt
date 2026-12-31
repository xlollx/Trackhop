package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.FolderPlacing
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.PlaylistNotices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The folders playlists are in: Tools \u203a Transfer playlists shows them, one tick for all that is inside, the copies in folders
 * of the same names; the folder kept in sync, and what comes to it later, on the page of the playlists' news.
 * Pictures of each screen (ui-out/failures/preview-folders-*.png).
 */
@RunWith(AndroidJUnit4::class)
class FoldersFlowTest : FlowTest() {
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val driving = PlaylistFolder("f1", "Driving")
    private val quiet = PlaylistFolder("f2", "Quiet")

    @Before @After fun nothingKept() {
        FolderSyncs.list(env).forEach { FolderSyncs.stop(env, it.id) }
        PlaylistNotices.entries(env).forEach { PlaylistNotices.remove(env, it.id) }
    }

    private fun folders() {
        FakeWorld.folders[FakeWorld.SPOTIFY_ROAD] = listOf(driving)
        FakeWorld.folders[FakeWorld.SPOTIFY_CHILL] = listOf(driving, quiet)
    }

    private fun transfer(theme: String) {
        folders()
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.tools_transfer_title))
        waitText("Driving / Quiet", ms = 30_000)
    }

    private fun ticked(theme: String) {
        transfer(theme)
        tap(compose.onNodeWithTag("folder_f1"), "the folder")
        waitText(app.resources.getQuantityString(R.plurals.transfer_run, 2, 2))
        compose.waitForIdle()
        snapshot("folders-1-transfer-${theme.lowercase()}")
        click(app.resources.getQuantityString(R.plurals.transfer_run, 2, 2))
        waitText(s(R.string.transfer_folder_put))
        waitText(s(R.string.transfer_folder_keep))
        // Off until it is ticked.
        compose.onNodeWithTag("folder_keep").assertIsOff()
        compose.waitForIdle()
        snapshot("folders-2-confirm-${theme.lowercase()}")
        tap(compose.onNodeWithTag("folder_keep"), "keep it in sync")
        // Kept is every day, where Manual was chosen above.
        waitText(s(R.string.editor_schedule) + ": " + s(R.string.schedule_daily), substring = true)
    }

    @Test fun aFolderIsCopiedWithItsFoldersAndKeptInSync() {
        ticked("LIGHT")
        clickInDialog(s(R.string.transfer_confirm_create_start))
        waitFor("both copied, each in its folder", 60_000) { FakeWorld.madeIn.toMap() == mapOf("Road Trip" to listOf("Driving"), "Chill Evening" to listOf("Driving", "Quiet")) }
        val k = FolderSyncs.list(env).single()
        assertEquals(Triple("f1", FolderPlacing.FOLDER, Schedule.DAILY), Triple(k.folderId, k.placing, k.schedule))

        // One more comes to it: the look by hand gives it its sync, and says so.
        FakeWorld.folders[FakeWorld.SPOTIFY_DEAD] = listOf(driving)
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.folder_kept_title), ms = 30_000)
        tap(compose.onNodeWithTag("folder_look"), "look now")
        waitFor("its sync", 30_000) { store.data.syncs.any { it.source.playlistId == FakeWorld.SPOTIFY_DEAD && it.target.folders == listOf("Driving") } }
        waitText(s(R.string.folder_kind_new), ms = 30_000)
        compose.waitForIdle()
        snapshot("folders-3-news-light")
        tap(compose.onAllNodes(hasClickAction() and hasContentDescription(s(R.string.folder_stop) + ": Driving"))[0], "stop")
        waitFor("no longer kept") { FolderSyncs.list(env).isEmpty() }
        assertEquals("its syncs stay", 3, store.data.syncs.size)
    }

    @Test fun theSameInTheDark() = ticked("DARK")

    /** Eleven at once wait: nothing starts before the yes, and no leaves them alone. */
    @Test fun manyAtOnceAskFirst() {
        folders()
        FolderSyncs.keep(env, "spotify", listOf(driving), "deezer", Schedule.DAILY, FolderPlacing.FOLDER, listOf(FakeWorld.SPOTIFY_ROAD, FakeWorld.SPOTIFY_CHILL))
        (1..11).forEach { n ->
            FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist("many$n", "Mix number $n", FakeWorld.songs("spotify", 0 until 1))
            FakeWorld.folders["many$n"] = listOf(driving)
        }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.folder_kept_title), ms = 30_000)
        tap(compose.onNodeWithTag("folder_look"), "look now")
        waitText(s(R.string.folder_wait_yes), ms = 30_000)
        assertTrue("nothing started", store.data.syncs.isEmpty())
        // The bar at the bottom says the same as the card, never "nothing has changed"; the answers are under it.
        val wait = app.resources.getQuantityString(R.plurals.folder_wait, 11, 11)
        waitText(wait, substring = true)
        assertTrue(compose.onAllNodes(hasText(s(R.string.watch_nothing))).fetchSemanticsNodes().isEmpty())
        waitFor("the bar has gone", 30_000) { compose.onAllNodes(hasText(wait, substring = true)).fetchSemanticsNodes().size <= 1 }
        compose.waitForIdle()
        snapshot("folders-4-ask-light")
        // Five names, then the rest when asked for.
        assertTrue(compose.onAllNodes(hasText("Mix number 5")).fetchSemanticsNodes().size == 1 && compose.onAllNodes(hasText("Mix number 6")).fetchSemanticsNodes().isEmpty())
        click(s(R.string.notices_more, 6))
        waitText("Mix number 11")
        click(s(R.string.folder_wait_no))
        waitGone(s(R.string.folder_wait_yes), ms = 30_000)
        assertTrue(store.data.syncs.isEmpty() && FolderSyncs.list(env).single().known.size == 13)
    }

    /** Where one playlist is chosen: a folder at a time. */
    @Test fun aPickerShowsOneFolder() {
        folders()
        store.update { it.copy(jobs = listOf(SyncJob("job-1", "Road Trip", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout")))) }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText("Road Trip")
        clickDesc(s(R.string.more_actions))
        click(s(R.string.edit))
        waitText(s(R.string.editor_title_edit))
        openSourcePicker()
        waitText("Driving / Quiet", ms = 30_000)
        click("Driving / Quiet")
        waitGone("Old Favourites")
        waitText("Chill Evening")
        compose.waitForIdle()
        snapshot("folders-5-picker-light")
    }
}
