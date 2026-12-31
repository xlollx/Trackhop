package com.xlollx.songport.flows

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.providers.Playing
import com.xlollx.songport.ui.PLAYING_SONG_TAG
import com.xlollx.songport.widget.AddPlayingTile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tools > Add the song that is playing, from its tile and from the list: what the accounts say, and into a playlist. */
@RunWith(AndroidJUnit4::class)
class PlayingFlowTest : FlowTest() {
    override val connectedAtStart = listOf("jellyfin", "spotify")
    override val drawnAsInTheApp = true

    @Before fun noTile() = AddPlayingTile.added(app, false)
    @After fun cleanUp() { shell("settings put system font_scale 1.0"); AddPlayingTile.added(app, false) }

    private val song get() = FakeWorld.song("jellyfin", 15)
    private fun plays() { FakeWorld.playing = listOf(Playing(song)) }
    /** What the tile sends. */
    private fun byTile() = launch(mainIntent().setAction(MainActivity.ACTION_ADD_PLAYING))
    private fun waitSong(says: String) = waitNode("the song", hasText(says, substring = true))

    @Test
    fun fromTheTileIntoAPlaylist() {
        plays()
        byTile()
        waitSong(s(R.string.play_now, "Jellyfin")); waitText(song.title)
        val before = FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size
        click(s(R.string.share_sheet_add))
        waitText(s(R.string.share_sheet_title))
        pickInSheet("Spotify")
        waitText(s(R.string.share_sheet_best, "Spotify"), ms = 30_000)
        tap(compose.onAllNodes(hasText(s(R.string.share_sheet_add))).let { it[it.fetchSemanticsNodes().size - 1] }, "Add in the sheet")
        waitText("Road Trip"); click("Road Trip")
        waitFor("the song in the playlist", 20_000) { FakeWorld.playlist("spotify", "Road Trip")!!.tracks.size == before + 1 }
        assertEquals(FakeWorld.trackId("spotify", 15), FakeWorld.playlist("spotify", "Road Trip")!!.tracks.last().id)
    }

    /** Tapped with Trackhop already open on Tools: the page opens each time, with what plays then. */
    @Test
    fun theTileASecondTime() {
        byTile(); waitText(s(R.string.play_none))
        clickDesc(s(R.string.nav_back)); waitText(s(R.string.play_title))
        plays(); byTile()
        waitSong(s(R.string.play_now, "Jellyfin"))
    }

    private fun pickInSheet(name: String) = runCatching { clickTile(name) }.getOrElse { click(name) }

    @Test
    fun withNothingPlayingTheLastOneIsSaidToBeThat() {
        FakeWorld.recent = listOf(FakeWorld.song("spotify", 16).copy(addedAt = System.currentTimeMillis() - 600_000))
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.play_title)); click(s(R.string.play_title))
        waitSong(s(R.string.play_last, "Spotify")); waitText(FakeWorld.song("spotify", 16).title)
        // A song starts: looked at again, it is the one shown.
        plays()
        click(s(R.string.play_again))
        waitSong(s(R.string.play_now, "Jellyfin")); waitText(song.title)
    }

    @Test
    fun nothingAndNobodyToAsk() {
        byTile()
        waitText(s(R.string.play_none))
        assertFalse(compose.onAllNodes(hasTestTag(PLAYING_SONG_TAG)).fetchSemanticsNodes().isNotEmpty())
        FakeWorld.connected -= "jellyfin"
        com.xlollx.songport.ui.Connections.invalidate("jellyfin")
        click(s(R.string.play_again))
        waitText(s(R.string.play_no_account)); waitText(s(R.string.tools_go_accounts))
    }

    /** The pictures for people to look at: light, dark and with the largest text. */
    @Test
    fun pictures() {
        for (how in listOf("light", "dark", "large")) {
            if (how == "large") shell("settings put system font_scale 2.0")
            store.updateSettings { it.copy(themeMode = if (how == "dark") "DARK" else "LIGHT") }
            FakeWorld.playing = emptyList(); FakeWorld.recent = null
            byTile(); waitText(s(R.string.play_none))
            picture("playing-$how-1-none")
            plays(); click(s(R.string.play_again)); waitSong(s(R.string.play_now, "Jellyfin"))
            picture("playing-$how-2-now")
            click(s(R.string.share_sheet_add)); waitText(s(R.string.share_sheet_title))
            waitText(s(R.string.share_sheet_exact, "Jellyfin"), ms = 30_000)
            picture("playing-$how-3-add")
            back()
        }
    }

    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); snapshot(name) }
}
