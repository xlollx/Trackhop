package com.xlollx.songport.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which shared texts open "Songs from a text", and which keep the way they always had. */
class SongsInTextKeptTest {
    private fun takes(text: String, playlist: Boolean = false) = SongsInTextKept.takes(text, playlist)

    @Test fun whatWentElsewhereStillDoes() {
        assertFalse("a plain list is a File playlist at once", takes("Bonobo - Kerala\nBicep - Glue"))
        assertFalse("titles alone too", takes("Kerala\nGlue"))
        assertFalse("one song's link opens its sheet", takes("Listen to Kerala by Bonobo\nhttps://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"))
        assertFalse("a playlist's link is a new sync", takes("Mine: Bonobo - Kerala and more https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", playlist = true))
        assertFalse(takes("Bonobo at the Roundhouse\nhttps://www.setlist.fm/setlist/bonobo/2023/roundhouse-london-england-1234abcd.html"))
        assertFalse(takes("Night Drive\nhttps://soundcloud.com/someone/sets/night-drive"))
        assertFalse(takes("just some words, no link"))
        assertFalse("another site's address alone is refused as before", takes("https://example.org/some/page"))
    }

    @Test fun aDiscussionOpensThePage() {
        assertTrue(takes("https://www.reddit.com/r/Music/comments/abc/songs/"))
        assertTrue(takes("What is your song?\nhttps://www.reddit.com/r/Music/s/abc"))
        assertTrue(takes("What do you play on a long drive?\nBonobo - Kerala, every time\nno idea\nsomething slow I guess"))
        assertTrue(takes("https://youtu.be/dQw4w9WgXcQ and https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"))
    }
}
