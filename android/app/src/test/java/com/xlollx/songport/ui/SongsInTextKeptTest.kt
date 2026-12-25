package com.xlollx.songport.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which shared texts open "Songs from a text", and which keep the way they always had. */
class SongsInTextKeptTest {
    private fun takes(text: String, playlist: Boolean = false) = SongsInTextKept.takes(text, playlist)

    @Test fun whatWentElsewhereStillDoes() {
        assertFalse("a plain list is a File playlist at once", takes("Tolvane - Meridda\nKettler - Snowline"))
        assertFalse("titles alone too", takes("Meridda\nSnowline"))
        assertFalse("one song's link opens its sheet", takes("Listen to Meridda by Tolvane\nhttps://open.spotify.com/track/InventedSongNumber0001"))
        assertFalse("a playlist's link is a new sync", takes("Mine: Tolvane - Meridda and more https://open.spotify.com/playlist/InventedPlaylistNr0001", playlist = true))
        assertFalse(takes("Tolvane at the Millhouse\nhttps://www.setlist.fm/setlist/tolvane/2023/millhouse-london-england-1234abcd.html"))
        assertFalse(takes("Night Drive\nhttps://soundcloud.com/someone/sets/night-drive"))
        assertFalse(takes("just some words, no link"))
        assertFalse("another site's address alone is refused as before", takes("https://example.org/some/page"))
    }

    @Test fun aDiscussionOpensThePage() {
        assertTrue(takes("https://www.reddit.com/r/Music/comments/abc/songs/"))
        assertTrue(takes("What is your song?\nhttps://www.reddit.com/r/Music/s/abc"))
        assertTrue(takes("What do you play on a long drive?\nTolvane - Meridda, every time\nno idea\nsomething slow I guess"))
        assertTrue(takes("https://youtu.be/invented_01 and https://open.spotify.com/track/InventedSongNumber0001"))
    }

    /** One link with a title is asked to the web plugins first: "Artist - Title" may be the name of a playlist there. */
    @Test fun aPluginsPlaylistIsAskedForBeforeItsNameIsReadAsASong() {
        val shared = "Tolvane - Marsh Lights, the mix\nhttps://music.example.org/playlist/12"
        assertTrue(SongsInTextKept.oneLink(shared))
        assertFalse("a plugin opened it", takes(shared, playlist = true))
        assertFalse(SongsInTextKept.oneLink("one\ntwo\nthree https://music.example.org/playlist/12"))
        assertFalse(SongsInTextKept.oneLink("https://a.example.org/1 https://a.example.org/2"))
        assertFalse(SongsInTextKept.oneLink("no link"))
        assertFalse(SongsInTextKept.oneLink("x".repeat(100_000) + " https://a.example.org/1"))
    }

    /** Any app can share a text: none may keep the phone busy. */
    @Test fun aHostileTextIsAnsweredSoon() {
        for (text in listOf(" ".repeat(400_000) + "x", "Aa - B" + " ".repeat(100_000) + "b", "\u201cAa\u201d by " + "Bb ".repeat(100_000), "a-".repeat(200_000), "\n \n".repeat(100_000))) {
            val from = System.nanoTime(); takes(text); SongsInTextKept.oneLink(text)
            val ms = (System.nanoTime() - from) / 1_000_000
            assertTrue("${text.take(12)}: $ms ms", ms < 3_000)
        }
    }

    @Test fun aSecondShareWaitsWhileAListIsGoneThrough() = SongsInTextKept.run {
        clear(); open("What do you play?\nTolvane - Meridda"); askAi = true
        assertTrue(text.contains("Meridda")); assertNull(waiting)
        found = com.xlollx.songport.sync.SongsInText.Outcome(com.xlollx.songport.sync.SongsInText.read(text), 0)
        open("Another\nKettler - Snowline")
        assertTrue("the list stays", text.contains("Meridda") && found != null && waiting!!.text.contains("Snowline"))
        begin(waiting!!)
        assertTrue(text.contains("Snowline") && found == null && waiting == null)
        assertFalse("the yes to the AI was for the first text", askAi)
        open("Aa - Bb\n" + "word ".repeat(40_000))
        assertTrue(shortened!! <= com.xlollx.songport.sync.SongsInText.MAX_SHARED && shortened == text.length)
        clear(); assertNull(shortened)
    }
}
