package com.xlollx.songport.providers

import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amazon's own playlist of liked songs is told from the user's others by its id, never by its name. */
class AmazonLikesTest {
    @Test fun theLikesPlaylistIsToldByItsId() {
        val amazon = AmazonBridgeProvider()
        assertTrue(amazon.isLikes("0a1b2c3d4e5f60718293a4b5c6d7e8f9"))
        assertTrue(amazon.isLikes("amzn1likes0000000000000000000abc"))
        // A playlist of the user's own, one of the catalogue, the purchased music, none.
        assertFalse(amazon.isLikes("0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9"))
        assertFalse(amazon.isLikes("B0ASIN0001"))
        assertFalse(amazon.isLikes(AmazonAccountProvider.PURCHASED_ID))
        assertFalse(amazon.isLikes(null))
    }

    private val myLikes = "0a1b2c3d4e5f60718293a4b5c6d7e8f9"
    private val amazon = AmazonBridgeProvider()
    private val songs = (1..60).map { Track("B0ASIN%04d".format(it), "Song $it", listOf("Band")) }

    @Test fun whatAmazonRefusedOrLimitedIsNotCountedAsLiked() {
        // All liked, some there already.
        assertEquals(setOf("B0ASIN0002"), amazon.inBlocks(songs) { AmazonAccountProvider.Added(present = listOf("B0ASIN0002")) })
        // One refused: every block is still asked, and only that song is reported, with its reason.
        var blocks = 0
        val refused = assertThrows(TracksRefused::class.java) {
            amazon.inBlocks(songs) { b -> blocks++; AmazonAccountProvider.Added(refused = b.filter { it.id == "B0ASIN0003" }.associate { it.id to "why" }) }
        }
        assertEquals(mapOf("B0ASIN0003" to "why"), refused.refused)
        assertEquals(3, blocks)
        // A limit in the second block: the third is not asked, and what was liked before it is kept.
        blocks = 0
        val limited = assertThrows(AddsLimited::class.java) {
            amazon.inBlocks(songs) { b -> if (++blocks == 1) AmazonAccountProvider.Added() else AmazonAccountProvider.Added(left = b.drop(5).map { it.id }, why = "too many") }
        }
        assertEquals(2, blocks)
        assertEquals(songs.drop(30).map { it.id }.toSet(), limited.notAdded)
    }

    @Test fun anErrorNamesTheServiceOnce() {
        assertEquals("Amazon Music did not like \"Black Magic\" (NOT_FOUND)", amazon.named("Amazon Music did not like \"Black Magic\" (NOT_FOUND)"))
        assertEquals("Amazon Music: no answer", amazon.named("no answer"))
    }
}
