package com.xlollx.songport.providers

import org.junit.Assert.assertFalse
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
        assertFalse(amazon.isLikes(AmazonBridgeProvider.PURCHASED_ID))
        assertFalse(amazon.isLikes(null))
    }
}
