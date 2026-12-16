package com.xlollx.songport.ui

import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.sync.Listening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which listening sources a build offers: TIDAL's activity (an undocumented route) only where the connectors are built in. */
class ListeningOfferedTest {
    @Test fun tidalOnlyWhereTheConnectorsAreBuiltIn() {
        val tidal = TidalProvider()
        assertTrue(listeningOffered(Listening.Source.TIDAL, tidal, builtIn = true, full = true))
        assertFalse(listeningOffered(Listening.Source.TIDAL, tidal, builtIn = false, full = false))
        // A store build with the Bridge plugin: the plugin is full, but TIDAL's activity would still be asked from the app.
        assertFalse(listeningOffered(Listening.Source.TIDAL, tidal, builtIn = false, full = true))
    }

    @Test fun officialSourcesInEveryBuild() {
        assertTrue(listeningOffered(Listening.Source.LASTFM, LastFmProvider(), builtIn = false, full = false))
        assertFalse(listeningOffered(Listening.Source.TIDAL, LastFmProvider(), builtIn = true, full = true))
    }

    /** This build: the GitHub and F-Droid ones offer TIDAL's activity, the store ones (play, appgallery) do not. */
    @Test fun thisBuild() {
        val store = com.xlollx.songport.BuildConfig.STORE_BUILD
        assertTrue(listeningOffered(Listening.Source.TIDAL, TidalProvider()) != store)
    }

    /** The Wrapped offers no Spotify source (its rules forbid statistics made from its data) and says so when Spotify is connected. */
    @Test fun theWrappedLeavesSpotifyOut() {
        val p = LastFmProvider()
        val all = listOf(Listening.Source.LASTFM to p, Listening.Source.SPOTIFY to p, Listening.Source.SPOTIFY_WEB to p, Listening.Source.DEEZER to p)
        assertEquals(listOf(Listening.Source.LASTFM, Listening.Source.DEEZER), wrappedChoices(all).map { it.first })
        assertTrue(spotifyLeftOut(all))
        assertFalse(spotifyLeftOut(listOf(Listening.Source.LASTFM to p)))
        assertTrue(wrappedChoices(listOf(Listening.Source.SPOTIFY_WEB to p)).isEmpty())
    }
}
