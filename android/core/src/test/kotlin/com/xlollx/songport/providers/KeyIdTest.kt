package com.xlollx.songport.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is put in the Client ID field: the id is taken out of it, a secret or an address is refused. */
class KeyIdTest {
    private val spotifyId = "0123456789abcdef0123456789ABCDEF"
    private val googleId = "123456789012-a1b2c3d4.apps.googleusercontent.com"

    @Test fun anIdIsTakenAsItIsOrOutOfWhatItWasCopiedWith() {
        for (text in listOf(spotifyId, "  $spotifyId\n", "Client ID: $spotifyId", "client_id=$spotifyId", "https://developer.spotify.com/dashboard/$spotifyId", "https://developer.spotify.com/dashboard/$spotifyId/settings?x=1"))
            assertEquals(text, spotifyId, KeyId.of("spotify", text))
        for (text in listOf(googleId, "$googleId ", "Client ID $googleId", "https://console.cloud.google.com/auth/clients/$googleId?project=mine", """{"client_id":"$googleId", "client_secret":"GOCSPX-abc"}"""))
            assertEquals(text, googleId, KeyId.of("youtube", text))
        assertEquals("another form is Google's to judge", "123-abc.apps.example", KeyId.of("youtube", "123-abc.apps.example"))
        assertEquals("AbC-12_x", KeyId.of("tidal", " AbC-12_x "))
        assertEquals("nothing is known of a TIDAL id's form", "GOCSPX-abc", KeyId.of("tidal", "GOCSPX-abc"))
    }

    @Test fun whatCannotBeAnIdIsRefused() {
        val other = spotifyId.reversed()
        for (text in listOf("", " ", "abc123", spotifyId.dropLast(1), spotifyId + "0", spotifyId.replace('a', 'g'), spotifyId.chunked(16).joinToString(" "),
            "$spotifyId $other", "Client secret: $spotifyId", "https://developer.spotify.com/dashboard", "me@example.com"))
            assertNull(text, KeyId.of("spotify", text))
        for (text in listOf("GOCSPX-abc", " GOCSPX-abc ", "Client secret GOCSPX-abc", "123 456", "https://console.cloud.google.com/auth/clients", "$googleId 9$googleId"))
            assertNull(text, KeyId.of("youtube", text))
        for (text in listOf("ab cd", "ab\u00a0cd", "https://developer.tidal.com/dashboard/abc")) assertNull(text, KeyId.of("tidal", text))
    }

    @Test fun onlyGooglesSecretIsKnownForWhatItIs() {
        assertTrue(KeyId.isSecret("youtube", " GOCSPX-abc"))
        assertFalse(KeyId.isSecret("youtube", googleId))
        assertFalse(KeyId.isSecret("spotify", "GOCSPX-abc"))
        assertFalse(KeyId.isSecret("tidal", "GOCSPX-abc"))
    }

    /** The one check of the key steps, the page with the fields and the server's page. */
    @Test fun aFieldIsReadWithItsReason() {
        fun read(p: MusicProvider, text: String) = KeyId.read(p.serviceId, p.setupGuide, text).let { it.id to it.refusal }
        val none: Pair<String?, String?> = null to null
        assertEquals(spotifyId to null, read(SpotifyProvider(), "https://developer.spotify.com/dashboard/$spotifyId"))
        assertEquals(null to "key_id_wrong", read(SpotifyProvider(), "https://developer.spotify.com/dashboard"))
        assertEquals(null to "key_id_secret", read(YouTubeProvider(), "GOCSPX-abc"))
        assertEquals(none, read(YouTubeProvider(), "  "))
        assertEquals(null to "key_id_wrong", read(JamendoProvider(), "https://devportal.jamendo.com/"))
        assertEquals("client-id-123" to null, read(JamendoProvider(), " client-id-123 "))
        // Apple's token and an API key are not a Client ID: taken as they are.
        assertEquals("a\nb" to null, read(AppleMusicProvider(), " a\nb "))
        assertEquals("any key" to null, read(LastFmProvider(), "any key"))
    }
}
