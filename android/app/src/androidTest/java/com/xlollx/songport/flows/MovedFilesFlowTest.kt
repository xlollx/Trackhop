package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.ui.MOVED_ROW_TAG
import com.xlollx.songport.ui.MovedFilesWork
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Tools > a personal server > After tidying your files: the copy before, the songs lost with the files, and the way back. */
@RunWith(AndroidJUnit4::class)
class MovedFilesFlowTest : FlowTest() {
    override val connectedAtStart = listOf("jellyfin", "spotify")
    override val drawnAsInTheApp = true

    private val dirs = listOf("moved-files", "destination-copies", "playlist-history")
    private fun clean() { dirs.forEach { File(store.dir, it).deleteRecursively() } }

    @Before fun aServer() {
        clean()
        val all = FakeWorld.songs("jellyfin", 0 until 8)
        FakeWorld.files = all.toMutableList()
        FakeWorld.playlists["jellyfin"] = mutableListOf(
            FakeWorld.FakePlaylist("5b0EveningFakeList0001", "Evening", all.take(6).toMutableList()),
            FakeWorld.FakePlaylist(MusicProvider.LIKED_ID, "Favourites", all.subList(4, 7).toMutableList()),
        )
    }

    @After fun cleanUp() {
        shell("settings put system font_scale 1.0")
        MovedFilesWork.running.value = null; MovedFilesWork.said.value = emptyList()
        clean()
    }

    private fun ids(name: String) = FakeWorld.playlist("jellyfin", name)!!.tracks.map { it.id }
    private fun id(i: Int) = FakeWorld.trackId("jellyfin", i)
    private fun title(i: Int) = FakeWorld.song("jellyfin", i).title

    private fun open() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.moved_title))
        click(s(R.string.moved_title))
        waitText(s(R.string.moved_look))
    }
    private fun copy() {
        click(s(R.string.moved_copy))
        waitText(s(R.string.moved_copied, 2, 9), ms = 20_000, substring = true)
    }
    private fun moveThree() {
        FakeWorld.moveFile(id(1)); FakeWorld.moveFile(id(5))
        // Another recording by its length and album, and no code that says it is the same: found, not sure.
        FakeWorld.moveFile(id(3)) { it.copy(durationMs = it.durationMs + 25_000, album = "Best of", isrc = null) }
    }
    private fun look() {
        // The copy's message lies over the page's lower part.
        waitGone(s(R.string.moved_copied, 2, 9), substring = true)
        click(s(R.string.moved_look))
        waitText(plural(R.plurals.moved_found, 4, 4), ms = 20_000)
    }

    @Test
    fun theFilesMoveAndTheListsAreAsTheyWere() {
        open()
        assertFalse("only the services with the person's own files; one alone needs no row", exists("Spotify") || exists("Jellyfin"))
        copy(); moveThree(); look()
        assertEquals("only read", 3, ids("Evening").size)
        waitListed(title(3))
        // Another length: shown, and not ticked by itself.
        waitText(s(R.string.moved_put) + " (3)")
        val rows = compose.onAllNodes(isToggleable() and hasText(title(3), substring = true))
        tap(rows.onFirst(), title(3))
        val put = s(R.string.moved_put) + " (4)"
        waitText(put); click(put)
        waitText(s(R.string.moved_put_note))
        assertEquals("nothing before the yes", 3, ids("Evening").size)
        clickInDialog(s(R.string.moved_put))
        waitFor("the playlist whole again", 20_000) { ids("Evening").toSet() == setOf(id(0), "new-" + id(1), id(2), "new-" + id(3), id(4), "new-" + id(5)) }
        waitFor("and the favourites", 20_000) { ids("Favourites").toSet() == setOf(id(4), "new-" + id(5), id(6)) }
        waitText(s(R.string.moved_none), ms = 20_000)
    }

    @Test
    fun whatSomebodyTookOutStaysOut() {
        open(); copy()
        FakeWorld.playlist("jellyfin", "Evening")!!.tracks.removeAt(0)
        FakeWorld.moveFile(id(1))
        click(s(R.string.moved_look))
        waitText(plural(R.plurals.moved_found, 1, 1), ms = 20_000)
        waitListed(title(1))
        assertFalse(exists(title(0)))
    }

    /** Only a server whose songs change with their files has the tool. */
    @Test
    fun notWithoutSuchAServer() {
        FakeWorld.files = null
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.ai_songs_title))
        assertFalse(exists(s(R.string.moved_title)))
    }

    /** The pictures for people to look at: light, dark and with the largest text. */
    @Test
    fun pictures() {
        for (look in listOf("light", "dark", "large")) {
            aServer()
            if (look == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (look == "dark") "DARK" else "LIGHT") }
            open()
            picture("moved-$look-1-start")
            copy(); moveThree(); look()
            FakeWorld.files!!.removeAll { it.id == id(2) }
            picture("moved-$look-2-found")
            scrollTo(compose.onAllNodes(hasTestTag(MOVED_ROW_TAG)).onFirst())
            shell("input swipe 500 1600 500 700 400")
            picture("moved-$look-3-songs")
            click(s(R.string.moved_put), substring = true)
            waitNode("the question", hasText(s(R.string.moved_put_note)) and hasAnyAncestor(isDialog()))
            picture("moved-$look-4-ask")
            clickInDialog(s(R.string.cancel))
            FakeWorld.files = null
        }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
