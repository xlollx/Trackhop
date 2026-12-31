package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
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
import com.xlollx.songport.sync.KeptKind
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

    /** The link of a public profile, given where a playlist's is: its playlists all ticked, and those made later copied too. */
    private fun profile(theme: String) {
        listOf("r1" to "Rainy Days", "r2" to "Sunday Morning", "r3" to "Long Drive").forEachIndexed { n, (id, name) ->
            FakeWorld.public.getValue("deezer")[id] = FakeWorld.FakePlaylist(id, name, FakeWorld.songs("deezer", n until n + 2), owned = false)
        }
        FakeWorld.profile += listOf("r1", "r2")
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.watch_desc), ms = 30_000)
        tap(compose.onNodeWithTag("watch_add"), "add one")
        waitText(s(R.string.watch_link))
        compose.onNodeWithTag("watch_link").performTextReplacement("https://www.deezer.com/en/profile/123456")
        remade()
        clickInDialog(s(R.string.watch_title))
        waitText(s(R.string.profile_title), ms = 30_000)
        waitText("Sunday Morning", ms = 30_000)
        val run = app.resources.getQuantityString(R.plurals.transfer_run, 2, 2)
        waitText(run)
        compose.waitForIdle()
        snapshot("profile-1-choose-${theme.lowercase()}")
        click(run)
        waitText(s(R.string.profile_keep))
        compose.onNodeWithTag("folder_keep").assertIsOn()
        compose.waitForIdle()
        snapshot("profile-2-confirm-${theme.lowercase()}")
    }

    @Test fun aPublicProfileIsFollowedFromItsLink() {
        profile("LIGHT")
        clickInDialog(s(R.string.transfer_confirm_create_start))
        waitFor("both copied", 60_000) { store.data.syncs.map { it.source.playlistId }.toSet() == setOf("r1", "r2") }
        val k = FolderSyncs.list(env).single()
        assertEquals(listOf(KeptKind.PROFILE, "Some One", "deezer", Schedule.DAILY), listOf(k.kind, k.name, k.provider, k.schedule))
        FakeWorld.profile += "r3"
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.folder_kept_title), ms = 30_000)
        tap(compose.onNodeWithTag("folder_look"), "look now")
        waitFor("its sync", 30_000) { store.data.syncs.any { it.source.playlistId == "r3" && it.target.provider == k.target } }
        waitText(s(R.string.folder_kind_new), ms = 30_000)
        waitText("Long Drive", ms = 30_000)
        compose.waitForIdle()
        snapshot("profile-3-news-light")
    }

    @Test fun aProfileInTheDark() = profile("DARK")

    /** Everything of one service: said in full before it starts, stopped or taken back where the folders are. */
    private fun wholeAccount(theme: String) {
        FakeWorld.likes = true; FakeWorld.likesAt = setOf("spotify", "deezer")
        store.update { it.copy(settings = it.settings.copy(themeMode = theme)) }
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_transfer_title))
        click(s(R.string.tools_transfer_title))
        waitText("Chill Evening", ms = 30_000)
        waitText(s(R.string.whole_title))
        compose.waitForIdle()
        snapshot("account-1-transfer-${theme.lowercase()}")
        tap(compose.onNodeWithTag("whole_account"), "the whole account")
        waitText(app.resources.getQuantityString(R.plurals.collection_playlists_n, 3, 3), substring = true, ms = 30_000)
        waitText(s(R.string.whole_also, s(R.string.liked_songs)))
        compose.onNodeWithTag("whole_removals").assertIsOff()
        compose.waitForIdle()
        snapshot("account-2-before-${theme.lowercase()}")
        assertTrue("nothing yet", store.data.syncs.isEmpty() && FolderSyncs.list(env).isEmpty())
    }

    @Test fun theWholeAccountIsCopiedAndTakenBack() {
        wholeAccount("LIGHT")
        tap(compose.onNodeWithTag("whole_start"), "copy it all")
        waitFor("a sync each", 30_000) { store.data.syncs.size == 4 && FolderSyncs.list(env).singleOrNull()?.kind == KeptKind.ACCOUNT }
        assertTrue(store.data.syncs.all { it.schedule == Schedule.DAILY && !it.mirrorRemovals })
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.notices_title))
        click(s(R.string.notices_title))
        waitText(s(R.string.folder_kept_title), ms = 30_000)
        waitText(s(R.string.whole_title))
        compose.waitForIdle()
        snapshot("account-3-kept-light")
        tap(compose.onNodeWithTag("folder_stop_" + FolderSyncs.list(env).single().id), "stop")
        waitText(s(R.string.whole_stop_desc))
        compose.waitForIdle()
        snapshot("account-4-stop-light")
        tap(compose.onNodeWithTag("whole_back"), "take it back")
        waitFor("its syncs gone", 30_000) { store.data.syncs.isEmpty() && FolderSyncs.list(env).isEmpty() }
        assertTrue("the user's own stay", FakeWorld.playlists.getValue("spotify").size == 3 && FakeWorld.playlists.getValue("deezer").any { it.id == FakeWorld.DEEZER_WORKOUT })
    }

    @Test fun theWholeAccountInTheDark() = wholeAccount("DARK")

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
