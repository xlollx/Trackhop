package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.Demo
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.SongFinder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tools › Where is this song?: the playlists read once, a song found in two services' lists, added where it is
 * missing, taken out after the question, and all of it kept when Android makes the activity anew. Each
 * screen is kept as a picture, light and dark (ui-out/failures/preview-*.png).
 */
@RunWith(AndroidJUnit4::class)
class SongFinderFlowTest : FlowTest() {
    /** Read and changed off the main thread: under the Compose rule's own clock a change can be missed. */
    override val drawnAsInTheApp = true
    private val env get() = AndroidEnv.of(app)
    private val song = Demo.SONGS[0]
    private val road2 = "777000777"

    @Before @After fun nothingRead() { SongFinder.clear(env); PlaylistHistory.clear(env) }

    private fun inDialog(text: String) = compose.onAllNodes(hasClickAction() and hasText(text) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()

    /** Deezer has a Road Trip too, without the first song; a sync writes the Spotify one. */
    private fun world(theme: String) {
        FakeWorld.playlists.getValue("deezer") += FakeWorld.FakePlaylist(road2, "Road Trip", FakeWorld.songs("deezer", 1 until 5))
        store.update { it.copy(settings = it.settings.copy(themeMode = theme), jobs = listOf(SyncJob("j", "Workout to Road Trip", PlaylistRef("deezer", FakeWorld.DEEZER_WORKOUT, "Workout"), PlaylistRef("spotify", FakeWorld.SPOTIFY_ROAD, "Road Trip")))) }
    }

    private fun found(theme: String) {
        world(theme)
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.finder_label))
        click(s(R.string.finder_label))
        waitText(s(R.string.finder_empty))
        snapshot("finder-1-empty-${theme.lowercase()}")
        tap(compose.onNodeWithTag("finder_reread"), "read the playlists")
        waitFor("five playlists read", 60_000) { SongFinder.lists(env).size == 5 }
        waitText(plural(R.plurals.finder_read_done, 5, 5), ms = 30_000, substring = true)
        compose.onNodeWithTag("finder_query").performTextReplacement(song.title)
        compose.onNodeWithTag("finder_query").performImeAction()
        waitText(s(R.string.finder_missing), ms = 30_000)
        waitText(plural(R.plurals.finder_in, 5, 1, 5), substring = true)
        waitGone(plural(R.plurals.finder_read_done, 5, 5), substring = true)
        compose.waitForIdle()
        snapshot("finder-2-answer-${theme.lowercase()}")
    }

    @Test
    fun aSongIsFoundAddedAndTakenOut() {
        found("LIGHT")
        remade()
        waitText(s(R.string.finder_missing), ms = 30_000)
        click(s(R.string.watch_add_song))
        waitFor("the question about adding", 30_000) { inDialog(s(R.string.watch_add_song)) }
        snapshot("finder-3-add-light")
        // The question is still there on the new activity, and nothing was added.
        remade()
        waitFor("the question again", 30_000) { inDialog(s(R.string.watch_add_song)) }
        assertEquals(4, FakeWorld.playlist("deezer", "Road Trip")!!.tracks.size)
        clickInDialog(s(R.string.watch_add_song))
        waitFor("the song on Deezer's Road Trip", 30_000) { FakeWorld.playlist("deezer", "Road Trip")!!.tracks.any { it.title == song.title } }
        waitText(plural(R.plurals.finder_in, 5, 2, 5), ms = 30_000, substring = true)
        waitGone(s(R.string.finder_missing))

        // Out of Spotify's, where a sync writes: said in the question.
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.remove)))[1], "remove from Spotify's")
        waitFor("the question about removing", 30_000) { inDialog(s(R.string.remove)) }
        waitText(s(R.string.finder_put_back, "Workout to Road Trip"))
        snapshot("finder-4-remove-light")
        clickInDialog(s(R.string.remove))
        waitFor("the song gone from Spotify's Road Trip", 30_000) { FakeWorld.playlist("spotify", "Road Trip")!!.tracks.none { it.title == song.title } }
        assertEquals("that one only", 7, FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size)
        waitText(s(R.string.finder_missing), ms = 30_000)
    }

    @Test fun theAnswerInTheDark() = found("DARK")

    /** Gone meanwhile: said, and nothing is changed. */
    @Test
    fun aSongNoLongerThereIsNotAskedAbout() {
        found("LIGHT")
        FakeWorld.playlist("spotify", "Road Trip")!!.tracks.removeAt(0)
        click(s(R.string.remove))
        waitText(s(R.string.finder_not_there, "Road Trip"), ms = 30_000)
        assertFalse(inDialog(s(R.string.remove)))
        clickInDialog(s(R.string.ok))
        assertEquals(7, FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size)
    }

    /** Shared from another app: the sheet says in how many playlists it is, a tap in which. */
    @Test
    fun aSharedSongIsLookedForAtOnce() {
        world("LIGHT")
        com.xlollx.songport.providers.Providers.byId("spotify")!!.let { p -> SongFinder.note(env, p.id, FakeWorld.SPOTIFY_ROAD, "Road Trip", FakeWorld.songs("spotify", 0 until 8), own = true) }
        launch(shareIntent("https://open.spotify.com/track/${FakeWorld.trackId("spotify", 0)}?si=q"))
        waitText(s(R.string.finder_share), ms = 30_000)
        waitText(plural(R.plurals.finder_in, 1, 1, 1), ms = 30_000)
        snapshot("finder-5-shared-light")
        click(s(R.string.finder_share))
        waitText(s(R.string.finder_another), ms = 30_000)
        waitText("Road Trip")
        assertTrue(exists(song.title))
    }
}
