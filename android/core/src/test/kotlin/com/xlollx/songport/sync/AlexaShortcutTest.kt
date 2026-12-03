package com.xlollx.songport.sync

import com.xlollx.songport.providers.AppleMusicProvider
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.SpotifyProvider
import com.xlollx.songport.providers.TidalProvider
import com.xlollx.songport.providers.YouTubeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlexaShortcutTest {
    @Test fun onlyServicesAlexaPlay() {
        listOf("spotify", "spotify_bridge", "apple", "deezer", "deezer_bridge", "amazon").forEach { assertTrue(it, AlexaShortcut.supportedByAlexa(it)) }
        listOf("ytm", "youtube", "tidal", "jellyfin", "plex", "soundcloud", "csv", "lastfm").forEach { assertFalse(it, AlexaShortcut.supportedByAlexa(it)) }
    }

    @Test fun destinationsAreConnectedSupportedAndNotTheSource() {
        val spotify = SpotifyProvider(); val deezer = DeezerProvider(); val apple = AppleMusicProvider()
        val connected = listOf(spotify, YouTubeProvider(), TidalProvider(), JellyfinProvider(), deezer, apple)
        assertEquals(listOf("spotify", "deezer", "apple"), AlexaShortcut.destinations(connected).map { it.id })
        // From Spotify: not onto Spotify itself.
        assertEquals(listOf("deezer", "apple"), AlexaShortcut.destinations(connected, sourceId = "spotify").map { it.id })
        // Nothing Alexa plays is connected: no destination (the shortcut is then not offered).
        assertTrue(AlexaShortcut.destinations(listOf(YouTubeProvider(), TidalProvider())).isEmpty())
    }

    @Test fun nameLosesEmojiAndSymbols() {
        assertEquals("Road Trip", AlexaShortcut.voiceName("🚗 Road Trip ✨"))
        assertEquals("Chill vibes 2024", AlexaShortcut.voiceName("  Chill *** vibes / 2024!! "))
        assertEquals("Rock and Roll", AlexaShortcut.voiceName("Rock & Roll"))
        assertEquals("Rock y Roll", AlexaShortcut.voiceName("Rock & Roll", and = "y"))
        assertEquals("Don't stop", AlexaShortcut.voiceName("Don’t stop"))
    }

    @Test fun dottedInitialsAreJoined() {
        assertEquals("REM favourites", AlexaShortcut.voiceName("R.E.M. favourites"))
        assertEquals("Best of USA", AlexaShortcut.voiceName("Best of U.S.A."))
    }

    @Test fun longNamesAreCutAtAWord() {
        val n = AlexaShortcut.voiceName("Songs for a very long drive across the whole country in summer")
        assertTrue(n, n.length <= 40)
        assertEquals("Songs for a very long drive across the", n)
    }

    @Test fun neverTheSameAsAPlaylistAlreadyThere() {
        assertEquals("Road Trip 2", AlexaShortcut.voiceName("Road Trip", listOf("road trip", "Other")))
        assertEquals("Road Trip 3", AlexaShortcut.voiceName("Road Trip", listOf("Road Trip", "Road-Trip 2")))
        assertEquals("Café 2", AlexaShortcut.voiceName("Café", listOf("Cafe")))
    }

    @Test fun takenIgnoresCaseAccentsAndPunctuation() {
        assertTrue(AlexaShortcut.taken("Road trip", listOf("ROAD-TRIP!")))
        assertFalse(AlexaShortcut.taken("Road trip 2", listOf("Road trip")))
    }

    @Test fun nothingSayableFallsBack() {
        assertEquals("My music", AlexaShortcut.voiceName("🎵🎶"))
        assertEquals("Mi musica", AlexaShortcut.voiceName("", fallback = "Mi musica"))
    }
}
