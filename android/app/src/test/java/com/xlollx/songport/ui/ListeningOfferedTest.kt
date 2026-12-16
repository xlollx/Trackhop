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

    /**
     * Every connected service makes its own Hopback: the listening sources first, then the library of
     * every other music service. TIDAL's activity only where the connectors are built in: elsewhere
     * (Google Play, AppGallery) TIDAL is a library chip like KKBOX.
     */
    @Test fun eachServiceIsAChoiceListeningFirstThenLibrary() {
        val tidal = TidalProvider(); val lastFm = LastFmProvider(); val kkbox = com.xlollx.songport.providers.KkboxProvider()
        val connected = listOf(tidal, lastFm, kkbox)
        val services = listOf(tidal, kkbox)
        val full = hopbackChoices(connected, services, builtIn = true, full = true)
        assertEquals(listOf(Listening.Source.LASTFM, Listening.Source.TIDAL), full.listening.map { it.first })
        assertEquals(listOf(kkbox.id), full.libraries.map { it.id })
        val store = hopbackChoices(connected, services, builtIn = false, full = false)
        assertEquals(listOf(Listening.Source.LASTFM), store.listening.map { it.first })
        assertEquals(listOf(tidal.id, kkbox.id), store.libraries.map { it.id })
        // No service twice: one with a listening source offered is not a library chip too.
        assertTrue(full.libraries.none { l -> full.listening.any { it.second.serviceId == l.serviceId } })
    }

    /** Hopback offers Spotify again: one Spotify, the official sign-in standing for both when both are connected. */
    @Test fun hopbackOffersSpotify() {
        val p = LastFmProvider()
        val all = listOf(Listening.Source.LASTFM to p, Listening.Source.SPOTIFY to p, Listening.Source.SPOTIFY_WEB to p, Listening.Source.DEEZER to p)
        assertEquals(listOf(Listening.Source.LASTFM, Listening.Source.SPOTIFY, Listening.Source.DEEZER), wrappedChoices(all).map { it.first })
        assertEquals(listOf(Listening.Source.SPOTIFY_WEB), wrappedChoices(listOf(Listening.Source.SPOTIFY_WEB to p)).map { it.first })
    }
}
