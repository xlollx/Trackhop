package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.ChartsProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.installConnectors
import com.xlollx.songport.providers.label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first sheet ("New sync" with nothing to start from) with the app's real connectors: which
 * services say that they need a key in this build, and where each row leads. Whoever starts from a
 * file or the charts is not asked again as if nothing were there.
 */
@RunWith(AndroidJUnit4::class)
class FirstSheetFlowTest : FlowTest() {
    override val connectedAtStart = emptyList<String>()

    @Before
    fun realConnectors() = installConnectors()

    private fun openSheet() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newSync()
        waitText(s(R.string.first_sync_title))
        waitText(s(R.string.first_group_ready))
    }

    private fun row(title: String, note: String) = compose.onAllNodes(hasClickAction() and hasText(title) and hasText(note)).fetchSemanticsNodes().size

    @Test
    fun theTwoGroupsSayWhatThisBuildNeeds() {
        openSheet()
        val store = BuildConfig.STORE_BUILD
        assertEquals("a key for Spotify", if (store) 1 else 0, row("Spotify", s(R.string.first_note_premium)))
        assertEquals("Spotify at once", if (store) 0 else 1, row("Spotify", s(R.string.first_note_account, "Spotify")))
        assertEquals("a key for YouTube Music", if (store) 1 else 0, row("YouTube Music", s(R.string.first_note_daily, 100)))
        assertEquals("YouTube Music at once", if (store) 0 else 1, row("YouTube Music", s(R.string.first_note_account, "YouTube Music")))
        assertEquals("TIDAL", 1, row("TIDAL", s(R.string.first_note_account, "TIDAL")))
        assertEquals("the server", 1, row(s(R.string.services_group_servers), s(R.string.first_server_note)))
        assertEquals("a file", 1, row(s(R.string.first_file), s(R.string.first_file_note)))
        assertEquals("the charts", 1, row(s(R.string.charts_label), s(R.string.first_charts_note)))
        assertFalse("Apple Music is in \"See all services\"", exists("Apple Music", substring = true))
        // The group with the keys first where Spotify needs one, last where only TIDAL does.
        fun top(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().first().positionInRoot.y
        assertEquals(store, top(s(R.string.first_group_key)) < top(s(R.string.first_group_ready)))
        // The sheet is still there when the activity is made anew.
        remade()
        waitText(s(R.string.first_group_ready))
        snapshot("first-sheet-en")
    }

    @Test
    fun spotifyLeadsToItsKeyOrToItsSignIn() {
        openSheet()
        click("Spotify")
        if (BuildConfig.STORE_BUILD) {
            waitText(s(R.string.key_premium_title))
            assertEquals(listOf(SpotifyProvider.SERVICE), store.data.settings.connectors)
        } else {
            waitFor("Spotify on the web added") { store.data.settings.connectors.singleOrNull() == com.xlollx.songport.providers.SpotifyBridgeProvider.SERVICE }
            assertFalse("no question about Premium", exists(s(R.string.key_premium_title)))
        }
    }

    /** Back goes one screen at a time, then to the sheet the service was picked on; the page closed midway leaves the Syncs tab with "Continue". */
    @Test
    fun backFromTheKeyPageIsTheSheetAgain() {
        openSheet()
        click("TIDAL")
        waitText(s(R.string.key_step_of, 1, 5))
        click(s(R.string.key_next))
        waitText(s(R.string.key_step_of, 2, 5))
        remade()
        waitText(s(R.string.key_step_of, 2, 5))
        androidx.test.espresso.Espresso.pressBack()
        waitText(s(R.string.key_step_of, 1, 5))
        back()
        waitText(s(R.string.first_group_ready))
        assertFalse(exists(s(R.string.key_step_of, 1, 5)))
        click("TIDAL")
        waitText(s(R.string.key_step_of, 1, 5))
        click(s(R.string.key_next))
        waitText(s(R.string.key_step_of, 2, 5))
        clickDesc(s(R.string.ai_done_close))
        waitText(s(R.string.key_left_at, "TIDAL", 2, 5))
        waitText(s(R.string.connect_continue))
        assertFalse("closed, not sent back to choose", exists(s(R.string.first_sync_title)))
    }

    @Test
    fun aServerFromTheSheetIsOfferedItsFirstSync() {
        FakeWorld.install()
        FakeWorld.playlists["jellyfin"] = mutableListOf(FakeWorld.FakePlaylist("jf-road", "Road Trip", FakeWorld.songs("jellyfin", 0 until 8)))
        openSheet()
        click(s(R.string.services_group_servers))
        openServiceRow("Jellyfin")
        waitText(s(R.string.connect_title, "Jellyfin"))
        click(s(R.string.connect_continue_browser))
        waitText(s(R.string.first_sync_ready_title))
        click(s(R.string.first_sync_create))
        waitText(s(R.string.editor_title_new))
        // Its playlists are the ones to choose from.
        openSourcePicker()
        waitText("Road Trip")
    }

    @Test
    fun theServerOpensTheChooserOnTheServers() {
        openSheet()
        click(s(R.string.services_group_servers))
        waitFor("Jellyfin in the servers' list") { compose.onAllNodes(hasClickAction() and hasText("Jellyfin") and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty() }
        // One step back are the kinds, as when it is opened from Accounts.
        androidx.test.espresso.Espresso.pressBack()
        waitChooser()
        waitText(s(R.string.services_group_streaming))
        androidx.test.espresso.Espresso.pressBack()
        waitGone(s(R.string.connector_pick_title))
        // Opened from Accounts afterwards, it begins with the kinds again.
        click(s(R.string.connector_add))
        waitChooser()
        waitText(s(R.string.services_group_streaming))
    }

    @Test
    fun aFileOpensItsPageAndWithAPlaylistNewSyncIsTheEditor() {
        openSheet()
        click(s(R.string.first_file))
        waitText(s(R.string.paste_list))
        assertTrue("importing a file is there too", exists(s(R.string.csv_import)))
        assertFalse("neither is begun by itself", exists(s(R.string.paste_list_name)))
        assertEquals(listOf(LocalFilesProvider.serviceId), store.data.settings.connectors)
        // Nothing imported yet: still nothing to make a sync from.
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.first_sync_title))
        androidx.test.espresso.Espresso.pressBack()
        waitGone(s(R.string.first_sync_title))
        instr.runOnMainSync { LocalFilesProvider.importFile(com.xlollx.songport.platform.AndroidEnv.of(app), "Road trip.csv", "title,artist\nEnter Sandman,Metallica\n") }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        assertFalse("not as if nothing were there", exists(s(R.string.first_sync_title)))
    }

    @Test
    fun aPastedListAloneIsEnoughForTheEditor() {
        instr.runOnMainSync { LocalFilesProvider.importFile(com.xlollx.songport.platform.AndroidEnv.of(app), "Road trip.csv", "title,artist\nEnter Sandman,Metallica\n") }
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        assertFalse(exists(s(R.string.first_sync_title)))
    }

    @Test
    fun theChartsAreTheSourceOfANewSync() {
        openSheet()
        click(s(R.string.charts_label))
        waitText(s(R.string.editor_title_new))
        assertEquals(listOf(ChartsProvider.serviceId), store.data.settings.connectors)
        // The charts are what there is to choose from (the first is read without the network).
        openSourcePicker()
        waitText("Apple Music Top 100", substring = true)
        snapshot("first-sheet-charts-editor")
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        assertFalse("not as if nothing were there", exists(s(R.string.first_sync_title)))
    }
}
