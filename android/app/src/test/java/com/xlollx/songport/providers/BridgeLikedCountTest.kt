package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Liked songs' count the connectors give with the first page of their listing (`likedTotal`,
 * `likedSkipped`), as Spotify (web), Deezer (web), Anghami and SoundCloud hand it to the engine: a
 * listing short of the total is one the engine removes nothing on.
 */
class BridgeLikedCountTest {
    @Test fun theSkippedEntriesAreLikedAllTheSame() {
        val c = BridgePlugin.likedCount(3, """[{"id":"9","title":"","artists":[],"album":""}]""")
        assertEquals(3, c.total)
        assertEquals(listOf("9"), c.skipped.map { it.id })
        assertTrue("two listed and one that could not be read make the three", c.whole(2))
    }

    @Test fun aListingUnderTheTotalIsShort() {
        val c = BridgePlugin.likedCount(250, null)
        assertTrue(c.skipped.isEmpty())
        assertFalse(c.whole(200))
        assertTrue(c.whole(250))
    }

    @Test fun theOwnFilesComeAsSongsToLookFor() {
        val f = BridgePlugin.ownFiles("""[{"uri":"spotify:local:Me:Demos:My+demo:180","before":4},{"uri":"spotify:track:x","title":"no"}]""").single()
        assertEquals(4, f.before)
        assertEquals("My demo", f.track.title)
        assertEquals("Me", f.track.artistLine)
        assertTrue("a Bridge from before says nothing of them", BridgePlugin.ownFiles(null).isEmpty())
    }
}
