package com.xlollx.songport.flows

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first sync: "New sync" with nothing connected shows the services to connect instead of an
 * empty editor; once one is signed in, it offers the first sync with that service as the source.
 */
@RunWith(AndroidJUnit4::class)
class FirstSyncFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    override val connectedAtStart = emptyList<String>()

    private fun tileSelected(label: String) =
        compose.onAllNodes(hasClickAction() and hasText(label))[0].assertIsSelected()

    @Test
    fun newSyncWithNothingConnectedLeadsToConnectingThenToTheFirstSync() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        waitText(s(R.string.empty_syncs_title))
        newSync()
        // The sheet, not the editor.
        waitText(s(R.string.first_sync_title))
        assertTrue(exists(s(R.string.first_sync_body)))
        assertFalse(exists(s(R.string.editor_source)))
        assertFalse("personal servers are not among the first services", exists("Jellyfin"))

        // Spotify: the same connector and sign-in as Accounts → add.
        click("Spotify")
        waitText(s(R.string.connect_title, "Spotify"))
        click(s(R.string.connect_continue_browser))
        waitFor("Spotify signed in") { "spotify" in FakeWorld.connected }
        assertEquals(listOf("spotify"), store.data.settings.connectors)

        // Then the offer of a first sync, which opens the editor on Spotify.
        waitText(s(R.string.first_sync_ready_title))
        click(s(R.string.first_sync_create))
        waitText(s(R.string.editor_title_new))
        waitText(s(R.string.editor_source))
        openSourcePicker()
        tileSelected("Spotify")
        // One service only: the hint, and a file on the phone as the target.
        waitText(s(R.string.editor_one_service_hint))
        waitText(LocalFilesProvider.label(app))
        click(s(R.string.editor_playlist))
        click("Road Trip")
        click(s(R.string.save))
        waitText(s(R.string.preview_target_new), ms = 30_000)
        val job = store.data.jobs.single()
        assertEquals("spotify", job.source.provider)
        assertEquals(LocalFilesProvider.id, job.target.provider)
    }

    @Test
    fun seeAllServicesGoesToAccounts() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.first_sync_title))
        click(s(R.string.first_sync_see_all))
        waitChooser()
    }
}

/**
 * The editor's page and pickers, shared by the tests that connect a service from inside the editor: it goes to Accounts
 * and, once the service is signed in, is back as it was left.
 */
abstract class EditorConnectFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    /** A field of the editor that names [label] and shows [value] (the Source and Target fields: "Playlist" and what they hold). */
    protected fun fieldShows(label: String, value: String) =
        compose.onAllNodes(hasText(label) and hasText(value)).fetchSemanticsNodes().isNotEmpty()

    /** The editor's Name field, typed in. */
    protected fun typeName(text: String) {
        val field = compose.onAllNodes(hasSetTextAction() and hasText(s(R.string.editor_name))).onFirst()
        field.performScrollTo()
        field.performTextInput(text)
        waitText(text)
    }

    /** The hint or the card of the editor: "Connect a service", to Accounts with the service grid open. */
    protected fun connectFromThePage() {
        click(s(R.string.empty_syncs_cta_accounts))
        waitChooser()
    }

    /** From the service grid: Deezer, a first account of it (no name asked), signed in by the fakes at once. */
    protected fun connectDeezerFromTheGrid() {
        pickService(s(R.string.services_group_streaming), "Deezer")
        waitText(s(R.string.connect_title, "Deezer"))
        click(s(R.string.connect_continue_browser))
        waitFor("Deezer signed in") { "deezer" in FakeWorld.connected }
    }
}

/** With one service signed in, "New sync" opens the editor, which offers a file as the target. */
@RunWith(AndroidJUnit4::class)
class OneServiceFlowTest : EditorConnectFlowTest() {
    override val connectedAtStart = listOf("spotify")

    @Test
    fun filesAreOfferedAsTheTargetAndASecondServiceIsSuggested() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        assertFalse("no sheet with a service connected", exists(s(R.string.first_sync_title)))
        waitText(s(R.string.editor_one_service_hint))
        // Target: Spotify and File, File chosen (the other side of the only service).
        val file = LocalFilesProvider.label(app)
        waitText(file)
        // The target's field (the second) names File; in its picker's sheet, File is the mark selected.
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.editor_playlist))).onLast(), "the target's field")
        waitFor("File selected among the targets") {
            compose.onAllNodes(hasClickAction() and hasText(file) and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        // The sheet closed (it covers the page), the hint's button goes to Accounts, with the service grid open.
        Espresso.pressBack()
        waitFor("the target picker closed") { compose.onAllNodesWithText(s(R.string.editor_target)).fetchSemanticsNodes().size < 2 }
        connectFromThePage()
    }

    @Test
    fun aSecondServiceConnectedFromTheHintBringsTheEditorBackAsItWasWithTheServiceAsTarget() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        waitText(s(R.string.editor_one_service_hint))
        // What the user did before going to connect a service: a playlist as the source, a name of their own.
        openSourcePicker()
        click("Road Trip")
        waitFor("the source chosen") { fieldShows(s(R.string.editor_playlist), "Road Trip") }
        typeName("Summer drive")

        connectFromThePage()
        connectDeezerFromTheGrid()

        // The editor is there again, by itself: nothing re-entered, Deezer where the file was, the hint gone.
        waitText(s(R.string.editor_title_new))
        waitText("Summer drive")
        waitGone(s(R.string.editor_one_service_hint))
        waitFor("Deezer is the target") { fieldShows(s(R.string.editor_playlist), "Deezer") }
        click(s(R.string.save))
        waitText(s(R.string.preview_add, 6), ms = 30_000) // 8 songs, 2 not on Deezer
        val job = store.data.jobs.single()
        assertEquals("Summer drive", job.name)
        assertEquals("spotify", job.source.provider)
        assertEquals(FakeWorld.SPOTIFY_ROAD, job.source.playlistId)
        assertEquals("deezer", job.target.provider)
    }

    @Test
    fun backFromAccountsIsBackToTheEditorAsLeftEvenAfterTheActivityWasRemade() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        waitText(s(R.string.editor_one_service_hint))
        typeName("Evening mix")
        connectFromThePage()

        // The service grid closes with Back; the phone may take the app away meanwhile and make it anew.
        Espresso.pressBack()
        waitGone(s(R.string.connector_pick_title))
        remade()
        waitText(s(R.string.connected_as, "alex"))

        // Back again: the editor, with what was typed and nothing connected.
        Espresso.pressBack()
        waitText(s(R.string.editor_title_new))
        waitText("Evening mix")
        waitText(s(R.string.editor_one_service_hint))
        assertEquals(listOf("spotify"), store.data.settings.connectors)
    }

    @Test
    fun anotherTabLetsTheWayBackGo() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        waitText(s(R.string.editor_title_new))
        typeName("Not kept")
        connectFromThePage()
        Espresso.pressBack()
        waitGone(s(R.string.connector_pick_title))
        // The user went to another tab: the sync they had open is let go, as it always was.
        click(s(R.string.tab_syncs))
        waitText(s(R.string.empty_syncs_title))
        // (Not by its title: the list's own button says "New sync" too.)
        assertFalse("the editor is gone", exists(s(R.string.editor_one_service_hint)))
        // And the next new sync starts clean.
        newSync()
        waitText(s(R.string.editor_title_new))
        assertFalse("nothing left of the earlier editor", exists("Not kept"))
    }
}

/** A playlist link shared into the app with no service signed in: the editor asks for one, and is back with it as the target. */
@RunWith(AndroidJUnit4::class)
class FirstServiceFromTheEditorFlowTest : EditorConnectFlowTest() {
    override val connectedAtStart = emptyList<String>()

    @Test
    fun theFirstServiceConnectedFromTheEditorBringsTheSharedPlaylistBackWithItAsTheTarget() {
        launch(shareIntent("https://open.spotify.com/playlist/${FakeWorld.PUBLIC_SPOTIFY}"))
        waitText(s(R.string.editor_title_new), ms = 20_000)
        waitText(s(R.string.no_connected_providers))
        waitFor("the shared playlist as the source", 20_000) { fieldShows(s(R.string.editor_playlist), "Friday Night Rock") }

        connectFromThePage()
        connectDeezerFromTheGrid()

        // The same editor, the shared playlist still its source, the new service its target.
        waitText(s(R.string.editor_title_new))
        waitGone(s(R.string.no_connected_providers))
        waitFor("the shared playlist is still the source") { fieldShows(s(R.string.editor_playlist), "Friday Night Rock") }
        waitFor("Deezer is the target") { fieldShows(s(R.string.editor_playlist), "Deezer") }
        click(s(R.string.save))
        waitText(s(R.string.preview_add, 8), ms = 30_000) // 10 songs, 2 not on Deezer
        val job = store.data.jobs.single()
        assertEquals("spotify", job.source.provider)
        assertEquals(FakeWorld.PUBLIC_SPOTIFY, job.source.playlistId)
        assertEquals("deezer", job.target.provider)
    }
}
