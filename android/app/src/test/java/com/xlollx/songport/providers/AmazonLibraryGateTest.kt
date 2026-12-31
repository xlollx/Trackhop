package com.xlollx.songport.providers

import com.xlollx.songport.BuildConfig
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Saved albums and followed artists on Amazon Music (11/2026): listed and changed through the Bridge
 * from its 1.11.0 (versionCode 58), or built in. An album row is searched among albums only on its
 * way to the saved albums, an artist among artists only on its way to the followed artists: synced
 * into an Amazon playlist, which takes songs only, they are searched as songs.
 */
class AmazonLibraryGateTest {
    private val album = Track(id = "", title = "Lo-files", artists = listOf("Bring Me The Horizon"), kind = Track.KIND_ALBUM)
    private val artist = Track(id = "", title = "Bring Me The Horizon", kind = Track.KIND_ARTIST)
    private val song = Track(id = "", title = "Lo Files", artists = listOf("Dream Events"))

    @Test fun savedAlbumsAndFollowedArtistsFromBridge58OrBuiltIn() {
        assertEquals(58, BridgePlugin.AMAZON_LIBRARY_VERSION)
        assertEquals(BridgePlugin.SITES_VERSION, BridgePlugin.AMAZON_LIBRARY_VERSION)
        // Trackhop Bridge 1.10.3 (57), the hotfix, and before: `__albums__` would be read as a playlist id.
        assertFalse(AmazonBridgeProvider.libraryKinds(builtIn = false, version = 57))
        assertFalse(AmazonBridgeProvider.libraryKinds(builtIn = false, version = 0))
        assertTrue(AmazonBridgeProvider.libraryKinds(builtIn = false, version = 58))
        assertTrue(AmazonBridgeProvider.libraryKinds(builtIn = false, version = 60))
        assertTrue(AmazonBridgeProvider.libraryKinds(builtIn = true, version = 0))
    }

    @Test fun theGitHubBuildOffersSavedAlbumsAndFollowedArtists() {
        // The GitHub and F-Droid builds ("full", "fdroid") carry the connectors inside: offered with no Bridge at
        // all. The store builds ("play", "appgallery") carry none, so only a Bridge from 58 offers them; none is
        // installed where unit tests run.
        assertEquals(!BuildConfig.STORE_BUILD, BridgePlugin.builtIn)
        val offered = !BuildConfig.STORE_BUILD || BridgePlugin.reportedVersion >= BridgePlugin.AMAZON_LIBRARY_VERSION
        val amazon = AmazonBridgeProvider()
        assertEquals(offered, amazon.supportsAlbums)
        assertEquals(offered, amazon.supportsArtists)
        for (id in listOf(MusicProvider.ALBUMS_ID, MusicProvider.ARTISTS_ID)) {
            assertEquals(offered, amazon.supportsLibrary(id, asTarget = true))
            assertEquals(offered, amazon.supportsLibrary(id, asTarget = false))
        }
    }

    @Test fun albumsAndArtistsAreSearchedAsSuchOnlyOnTheirWayToTheirLibrary() {
        assertEquals(Track.KIND_ALBUM, AmazonAccountProvider.searchedKind(album, library = true, targetId = MusicProvider.ALBUMS_ID))
        assertEquals(Track.KIND_ARTIST, AmazonAccountProvider.searchedKind(artist, library = true, targetId = MusicProvider.ARTISTS_ID))
        // Into a playlist (or one still to be made): songs, as a playlist takes no album or artist ids.
        assertNull(AmazonAccountProvider.searchedKind(album, library = true, targetId = "PL1"))
        assertNull(AmazonAccountProvider.searchedKind(album, library = true, targetId = null))
        assertNull(AmazonAccountProvider.searchedKind(artist, library = true, targetId = "PL1"))
        // Nor into the other library.
        assertNull(AmazonAccountProvider.searchedKind(album, library = true, targetId = MusicProvider.ARTISTS_ID))
        assertNull(AmazonAccountProvider.searchedKind(artist, library = true, targetId = MusicProvider.ALBUMS_ID))
        // A Bridge without them: songs everywhere.
        assertNull(AmazonAccountProvider.searchedKind(album, library = false, targetId = MusicProvider.ALBUMS_ID))
        assertNull(AmazonAccountProvider.searchedKind(artist, library = false, targetId = MusicProvider.ARTISTS_ID))
        assertNull(AmazonAccountProvider.searchedKind(song, library = true, targetId = MusicProvider.ALBUMS_ID))
    }
}
