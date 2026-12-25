package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.ui.ALEXA_CREATE_TAG
import com.xlollx.songport.ui.ALEXA_NAME_TAG
import com.xlollx.songport.ui.ALEXA_NEXT_TAG
import com.xlollx.songport.ui.ALEXA_PHRASE_TAG
import com.xlollx.songport.ui.NEW_SYNC_ALEXA_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * New sync › Listen on Alexa (2.3): a YouTube Music playlist goes to Spotify, the only connected
 * service Alexa plays, under a name that is easy to say; a preview first, then the phrase to say.
 * The dialog keeps what was chosen when the activity is made anew.
 */
@RunWith(AndroidJUnit4::class)
class AlexaShortcutFlowTest : FlowTest() {
    override val connectedAtStart = listOf("ytm", "spotify")

    @Before fun aMetalMixWithAnEmoji() {
        FakeWorld.playlists.getValue("ytm").first().name = "🎸 Metal Mix"
        // A sync already there: "New sync" asks which kind, Alexa among them, from the second one on.
        val had = SyncJob("had", "Already here", PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip"), PlaylistRef("ytm", null, "Road Trip"))
        instr.runOnMainSync { store.update { it.copy(jobs = listOf(had)) }; store.flush() }
    }

    private fun field(label: String) = hasClickAction() and hasText(label)
    private fun tagged(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    private fun openDialog() {
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.new_sync))
        waitFor("the Listen on Alexa row") { tagged(NEW_SYNC_ALEXA_TAG) }
        tap(compose.onAllNodes(hasTestTag(NEW_SYNC_ALEXA_TAG)).onFirst(), "Listen on Alexa")
        waitText(s(R.string.alexa_intro))
    }

    private fun pickYtmPlaylist() {
        tap(compose.onAllNodes(field(s(R.string.alexa_from))).onFirst(), "From")
        tap(compose.onAllNodes(hasText("YouTube Music") and hasClickAction() and hasAnyAncestor(isPopup())).onFirst(), "YouTube Music")
        waitFor("the playlists loaded") { exists(s(R.string.alexa_playlist)) }
        tap(compose.onAllNodes(field(s(R.string.alexa_playlist))).onFirst(), "Playlist")
        tap(compose.onAllNodes(hasText("🎸 Metal Mix") and hasClickAction() and hasAnyAncestor(isPopup())).onFirst(), "Metal Mix")
    }

    @Test
    fun aPlaylistGoesToSpotifyUnderAnEasyName() {
        openDialog()
        pickYtmPlaylist()
        // The proposal has no emoji; the only destination is the one connected service Alexa plays.
        waitNode("the proposed name", hasTestTag(ALEXA_NAME_TAG) and hasText("Metal Mix"))
        waitNode("Spotify as the destination", hasText("Spotify") and hasClickAction())
        snapshot("alexa-shortcut-form")
        tap(compose.onAllNodes(hasTestTag(ALEXA_NEXT_TAG)).onFirst(), "Preview")
        waitNode("the phrase", hasTestTag(ALEXA_PHRASE_TAG) and hasText(s(R.string.alexa_phrase, "Metal Mix", "Spotify"), substring = true))
        // Nothing made yet.
        assertEquals(listOf("had"), store.data.jobs.map { it.id })
        snapshot("alexa-shortcut")
        tap(compose.onAllNodes(hasTestTag(ALEXA_CREATE_TAG)).onFirst(), "Create")
        waitText(s(R.string.alexa_done_started, "Metal Mix"))
        val job = store.data.jobs.single { it.id != "had" }
        assertEquals("Metal Mix", job.name)
        assertEquals("ytm", job.source.provider)
        assertEquals("spotify", job.target.provider)
        // The first run made the playlist (a new one, not an existing one).
        assertEquals("Metal Mix", job.target.playlistName)
    }

    @Test
    fun theChoiceSurvivesTheActivityBeingMadeAnew() {
        openDialog()
        pickYtmPlaylist()
        waitNode("the proposed name", hasTestTag(ALEXA_NAME_TAG) and hasText("Metal Mix"))
        compose.onNode(hasTestTag(ALEXA_NAME_TAG)).performTextReplacement("Metal for the car")
        waitNode("the typed name", hasTestTag(ALEXA_NAME_TAG) and hasText("Metal for the car"))
        compose.waitForIdle()
        remade()
        waitText(s(R.string.alexa_intro), ms = 30_000)
        waitNode("the name kept", hasTestTag(ALEXA_NAME_TAG) and hasText("Metal for the car"))
        tap(compose.onAllNodes(hasTestTag(ALEXA_NEXT_TAG)).onFirst(), "Preview")
        waitNode("the phrase", hasTestTag(ALEXA_PHRASE_TAG) and hasText(s(R.string.alexa_phrase, "Metal for the car", "Spotify"), substring = true))
        // Back on the preview page after another recreation.
        remade()
        waitNode("the phrase kept", hasTestTag(ALEXA_PHRASE_TAG) and hasText(s(R.string.alexa_phrase, "Metal for the car", "Spotify"), substring = true), ms = 30_000)
    }

    @Test
    fun noRowWithoutAServiceAlexaPlays() {
        FakeWorld.connected -= "spotify"
        // App state is written from the main thread.
        instr.runOnMainSync { store.update { d -> d.copy(settings = d.settings.copy(connectors = listOf("ytm"))) } }
        store.flush()
        launch(tabIntent(MainActivity.TAB_SYNCS))
        click(s(R.string.new_sync))
        // The editor opens at once: no sheet, no Listen on Alexa.
        waitText(s(R.string.editor_title_new))
        assertFalse(tagged(NEW_SYNC_ALEXA_TAG))
    }
}
