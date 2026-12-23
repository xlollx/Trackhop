package com.xlollx.songport.providers

import org.junit.Assert.assertTrue
import org.junit.Test

/** The GitHub and F-Droid build (this test's flavour) carries the connectors inside: Amazon's saved albums and followed artists with them. */
class AmazonLibraryFullTest {
    @Test fun theGitHubBuildOffersSavedAlbumsAndFollowedArtists() {
        assertTrue(BridgePlugin.builtIn)
        val amazon = AmazonBridgeProvider()
        assertTrue(amazon.supportsAlbums)
        assertTrue(amazon.supportsArtists)
        for (id in listOf(MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID)) {
            assertTrue(amazon.supportsLibrary(id, asTarget = true))
            assertTrue(amazon.supportsLibrary(id, asTarget = false))
        }
    }
}
