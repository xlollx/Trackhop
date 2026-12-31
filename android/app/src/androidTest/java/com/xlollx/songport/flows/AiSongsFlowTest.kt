package com.xlollx.songport.flows

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.AiArtists
import com.xlollx.songport.ui.AI_SONGS_ROW_TAG
import com.xlollx.songport.ui.AI_SONGS_SHARE_TAG
import com.xlollx.songport.ui.AiSongsWork
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Tools > AI-made songs: how many of the songs are by artists on the community's list, which, and what is done to the ticked
 * ones. The list and its artists are invented; the service names them by id, as Spotify does.
 */
@RunWith(AndroidJUnit4::class)
class AiSongsFlowTest : FlowTest() {
    override val connectedAtStart = listOf("spotify", "ytm")
    override val drawnAsInTheApp = true

    private val own = AiArtists.current
    private fun t(id: String, title: String, vararg artists: Pair<String, String>) =
        Track(id = "4uLU6hMCjMI75Mfound$id", title = title, artists = artists.map { it.first }, durationMs = 200_000, artistIds = artists.map { it.second })

    @Before fun aListOfOurOwn() {
        AiArtists.use(AiArtists.parse("""{"updated":"2026-12-28","artists":[{"spotify":"ai1","name":"Velvet Echoes","src":["cennoxx"]},{"spotify":"ai2","name":"Neon Harbour Choir","src":["cennoxx"]}]}""")!!)
        store.updateSettings { it.copy(aiListAt = System.currentTimeMillis()) }
        File(store.dir, "ai-songs").deleteRecursively()
        FakeWorld.playlists.getValue("spotify") += FakeWorld.FakePlaylist(
            "5FoundOnlineFakeList005", "Found Online",
            mutableListOf(
                t("1", "Glass River", "Velvet Echoes" to "ai1"), t("2", "Paper Boats", "The Tall Grass" to "p1"),
                t("3", "Midnight Orchard", "Neon Harbour Choir" to "ai2"), t("4", "Old Ferry", "Mira Holt" to "p2", "Velvet Echoes" to "ai1"),
                // The service does not say who the artist is.
                Track(id = "4uLU6hMCjMI75Mfound5", title = "Harbour Lights", artists = listOf("Velvet Echoes"), durationMs = 200_000),
            ),
        )
    }

    @After fun listBack() {
        AiArtists.use(own)
        shell("settings put system font_scale 1.0")
        // One left at work by a test that failed is not the next one's.
        AiSongsWork.running.value = emptyMap(); AiSongsWork.said.value = emptyList()
        File(store.dir, "ai-songs").deleteRecursively()
    }

    private val found get() = FakeWorld.playlist("spotify", "Found Online")!!.tracks.map { it.title }

    private fun open() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.ai_songs_title))
        click(s(R.string.ai_songs_title))
        waitText(s(R.string.ai_songs_note))
        waitText(s(R.string.ai_songs_all))
    }

    private fun look() {
        open()
        click(s(R.string.unplayable_scan))
        // 8 + 5 + 5 songs of the other playlists and these five: 2 of 23.
        waitText(s(R.string.ai_songs_share, "8.6%"), ms = 20_000)
    }

    private fun tick(title: String) = tap(compose.onAllNodes(isToggleable() and hasText(title, substring = true)).onFirst(), title)

    @Test
    fun theShareTheSongsAndWhy() {
        look()
        waitNode("the share, read as one", hasTestTag(AI_SONGS_SHARE_TAG) or hasText(plural(R.plurals.ai_songs_of, 23, 2, 23)))
        waitListed("Glass River"); waitListed("Midnight Orchard")
        waitListed(s(R.string.ai_songs_why_id))
        // A guest's song is apart and says whose guest it is; a song by somebody else is not there.
        waitListed(s(R.string.ai_songs_guest_title)); waitListed(s(R.string.ai_songs_why_guest, "Velvet Echoes"))
        // One known by the name only is to check, never sure.
        waitListed(s(R.string.ai_songs_figures, 2, 1)); waitListed("Harbour Lights"); waitListed(s(R.string.ai_songs_why_same))
        assertFalse(exists("Paper Boats"))
        assertEquals("only read", 5, found.size)
        // Every ⋮ says which song it is of.
        val named = hasContentDescription(s(R.string.more_actions) + ", Glass River")
        waitNode("the menu of the song", named)
    }

    @Test
    fun removedAfterAQuestionAndPutBack() {
        look()
        tick("Glass River")
        click(s(R.string.ai_review_remove))
        waitText(plural(R.plurals.ai_songs_remove_title, 1, 1))
        assertEquals("nothing yet", 5, found.size)
        clickInDialog(s(R.string.ai_songs_block_too))
        clickInDialog(s(R.string.ai_review_remove))
        waitFor("the song out of its playlist") { found == listOf("Paper Boats", "Midnight Orchard", "Old Ferry", "Harbour Lights") }
        waitFor("its artist blocked in syncs") { store.data.settings.blocklist.map { it.artist } == listOf("Velvet Echoes") }
        val undo = plural(R.plurals.ai_songs_undo, 1, 1)
        waitText(undo, ms = 20_000)
        click(undo)
        waitFor("the song back") { "Glass River" in found }
    }

    @Test
    fun movedToANewPlaylist() {
        look()
        tick("Glass River"); tick("Midnight Orchard")
        waitText(s(R.string.ai_songs_move))
        click(s(R.string.ai_songs_move))
        waitText(plural(R.plurals.ai_songs_move_title, 2, 2))
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("To hear again")
        clickInDialog(s(R.string.ai_songs_move))
        waitFor("both in the new one", 20_000) { FakeWorld.playlist("spotify", "To hear again")?.tracks?.map { it.title } == listOf("Glass River", "Midnight Orchard") }
        waitFor("and out of the old one") { found == listOf("Paper Boats", "Old Ferry", "Harbour Lights") }
    }

    /** A mirror of the playlist to another service, and a sync that fills it. */
    private fun syncs() {
        val here = PlaylistRef("spotify", "5FoundOnlineFakeList005")
        fun job(id: String, from: PlaylistRef, to: PlaylistRef, mirror: Boolean) = SyncJob(id = id, name = id, source = from, target = to, mirrorRemovals = mirror)
        store.update { it.copy(jobs = listOf(job("Found to YouTube", here, PlaylistRef("ytm", "elsewhere1"), true), job("Finds of the week", PlaylistRef("ytm", "elsewhere2"), here, false))) }
    }

    @Test
    fun selectAllTicksOnlyWhatIsSure() {
        look()
        tick("Harbour Lights")
        waitText(s(R.string.ai_review_remove))
        tap(compose.onAllNodes(hasContentDescription(s(R.string.review_select_all))).onFirst(), "select all")
        click(s(R.string.ai_review_remove))
        // The one ticked by hand and the two that are sure; never the guest's.
        waitText(plural(R.plurals.ai_songs_remove_title, 3, 3))
    }

    @Test
    fun whatTheSyncsWouldDoIsSaidBefore() {
        syncs()
        look()
        tick("Glass River")
        click(s(R.string.ai_review_remove))
        waitText(s(R.string.ai_songs_sync_removes, "YouTube Music", "Found to YouTube"), substring = true)
        waitText(s(R.string.ai_songs_sync_back, "Finds of the week"), substring = true)
        assertEquals("nothing yet", 5, found.size)
    }

    @Test
    fun notAiIsForGood() {
        look()
        tick("Glass River")
        click(s(R.string.ai_songs_not_ai))
        waitText(s(R.string.ai_songs_share, "4.3%"))
        assertEquals(1, store.data.settings.aiNotAi.size)
        waitFor("gone from the page, as an artist, by name and as a guest") { !exists("Glass River") && !exists("Old Ferry") && !exists("Harbour Lights") }
        assertEquals("nothing done to the playlist", 5, found.size)
    }

    @Test
    fun stoppedAndGoneOnWith() {
        open()
        FakeWorld.hold = CompletableDeferred()
        click(s(R.string.unplayable_scan))
        waitText(s(R.string.ai_songs_reading, "Road Trip", 0, 4))
        click(s(R.string.sync_stop))
        FakeWorld.hold?.complete(Unit); FakeWorld.hold = null
        waitText(s(R.string.connect_continue), ms = 20_000)
        waitText(s(R.string.ai_songs_start_again))
        click(s(R.string.connect_continue))
        waitText(s(R.string.ai_songs_share, "8.6%"), ms = 20_000)
    }

    @Test
    fun aMissingArtistIsWrittenBeforeTheFormOpens() {
        open()
        click(s(R.string.ai_songs_report))
        waitText(s(R.string.ai_songs_report_note))
        assertTrue(compose.onAllNodes(hasClickAction() and hasText(s(R.string.ai_report_open)) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().single().config.contains(SemanticsProperties.Disabled))
    }

    /** The pictures for people to look at: light, dark and with the largest text. */
    @Test
    fun pictures() {
        syncs()
        for (look in listOf("light", "dark", "large")) {
            File(store.dir, "ai-songs").deleteRecursively()
            if (look == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (look == "dark") "DARK" else "LIGHT") }
            open()
            picture("ai-songs-$look-1-start")
            click(s(R.string.unplayable_scan))
            waitText(s(R.string.ai_songs_share, "8.6%"), ms = 20_000)
            picture("ai-songs-$look-2-share")
            scrollTo(compose.onAllNodes(hasTestTag(AI_SONGS_ROW_TAG)).onFirst())
            tick("Glass River")
            picture("ai-songs-$look-3-ticked")
            scrollTo(compose.onAllNodes(hasText(s(R.string.ai_songs_why_guest, "Velvet Echoes"), substring = true)).onFirst())
            picture("ai-songs-$look-4-guest")
            click(s(R.string.ai_songs_move))
            waitText(plural(R.plurals.ai_songs_move_title, 1, 1))
            picture("ai-songs-$look-5-move")
            clickInDialog(s(R.string.cancel))
            scrollTo(compose.onAllNodes(hasText(s(R.string.ai_songs_why_same), substring = true)).onFirst())
            picture("ai-songs-$look-6-to-check")
        }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
