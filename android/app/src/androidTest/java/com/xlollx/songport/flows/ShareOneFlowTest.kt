package com.xlollx.songport.flows

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.Demo
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.UniversalLink
import org.junit.Test
import org.junit.runner.RunWith

/** An album or an artist as a universal link: offered beside its song, and looked up on a service by whoever is sent it. Pictures: ui-out/failures/preview-one-*.png. */
@RunWith(AndroidJUnit4::class)
class ShareOneFlowTest : FlowTest() {
    override val drawnAsInTheApp = true

    @Test
    fun aSongsMenuSharesItItsAlbumAndItsArtist() {
        launch(tabIntent(MainActivity.TAB_TOOLS))
        waitText(s(R.string.tools_manage_title))
        click(s(R.string.tools_manage_title))
        waitText("Road Trip", ms = 30_000)
        click("Road Trip")
        val song = FakeWorld.songs("spotify", 0 until 1).first()
        waitText(song.title)
        clickDesc(s(R.string.more_actions))
        waitText(s(R.string.discover_link_share_song, song.title))
        waitText(s(R.string.link_share_album, song.album))
        waitText(s(R.string.link_share_artist, song.artists.first()))
        snapshot("one-1-menu-light")
    }

    private fun got(t: Track, name: String) {
        launch(shareIntent("Listen: ${UniversalLink.buildTrack(t).url}"))
        waitText(s(if (t.kind == Track.KIND_ALBUM) R.string.link_got_album else R.string.link_got_artist), substring = true)
        waitText(t.title)
        compose.onNodeWithTag("got_one").assertExists()
        compose.onAllNodes(hasClickAction() and hasText("Spotify"))[0].assertExists()
        snapshot(name)
    }

    @Test fun anAlbumThatWasSentIsLookedUp() = got(Track("", "Night Lanterns", listOf("Paper Owls"), kind = Track.KIND_ALBUM), "one-2-album-light")

    @Test
    fun anArtistInTheDark() {
        store.updateSettings { it.copy(themeMode = "DARK") }
        got(Track("", "Paper Owls", listOf("Paper Owls"), kind = Track.KIND_ARTIST), "one-3-artist-dark")
    }

    /** The songs are in the link: a playlist's go to the page that lists them, one goes where a song's own link does. */
    @Test
    fun aPlaylistAndASongThatWereSentAreRead() {
        launch(shareIntent("Mix: " + UniversalLink.build("Mix", FakeWorld.songs("spotify", 0 until 3)).url))
        waitText(Demo.SONGS[2].title, substring = true, ms = 30_000)
        back()
        launch(shareIntent("Song: " + UniversalLink.buildTrack(FakeWorld.songs("spotify", 3 until 4).first()).url))
        waitText(s(R.string.share_sheet_title), ms = 30_000)
        waitText(Demo.SONGS[3].title)
    }

    @Test
    fun aLinkOfALaterVersionSaysToUpdate() {
        // Line "3 A 1 Night Lanterns": a version of the link that does not exist yet (docs/assets/tools/open.fixtures.json).
        launch(shareIntent("Listen: https://trackhop.org/open#M-Z05DTk9MtMzyhR8EnMK0ktyivmQuVyBiQWpBYp-JfnFHMCAA"))
        waitText(s(R.string.follow_newer), ms = 30_000)
    }
}
