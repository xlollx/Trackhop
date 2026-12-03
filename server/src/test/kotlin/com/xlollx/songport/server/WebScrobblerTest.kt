package com.xlollx.songport.server

import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebScrobblerTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun env() = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
    private fun event(name: String, artist: String = "Band", track: String = "Song") =
        """{"eventName":"$name","time":1,"data":{"song":{"parsed":{"artist":"x","track":"y"},"processed":{"artist":"$artist","track":"$track","album":"LP","duration":200}}}}"""
    private fun titles(env: ServerEnv, name: String) = runBlocking { LocalFilesProvider.tracks(env, name) }.map { it.title }

    @Test fun scrobblesAndLovesGoToTheirPlaylists() {
        val env = env()
        assertEquals("scrobble", WebScrobbler.record(env, event("scrobble")))
        assertEquals("scrobble", WebScrobbler.record(env, event("scrobble")))
        assertEquals("scrobble", WebScrobbler.record(env, event("scrobble", track = "Other")))
        assertEquals("loved", WebScrobbler.record(env, event("loved")))
        assertEquals(listOf("Song", "Other"), titles(env, WebScrobbler.LISTENED))
        assertEquals(listOf("Song"), titles(env, WebScrobbler.LOVED))
        val t = runBlocking { LocalFilesProvider.tracks(env, WebScrobbler.LOVED) }.single()
        assertEquals(listOf("Band"), t.artists); assertEquals("LP", t.album); assertEquals(200_000L, t.durationMs)
    }

    @Test fun nowPlayingAndOddPayloadsAreIgnored() {
        val env = env()
        assertEquals("ignored", WebScrobbler.record(env, event("nowplaying")))
        assertEquals("ignored", WebScrobbler.record(env, """{"eventName":"scrobble","data":{}}"""))
        assertEquals("invalid", WebScrobbler.record(env, "nope"))
        assertTrue(titles(env, WebScrobbler.LISTENED).isEmpty())
    }

    @Test fun theSecretIsCheckedAndRegenerated() {
        val env = env()
        val old = WebScrobbler.secret(env)
        assertTrue(WebScrobbler.matches(env, old)); assertFalse(WebScrobbler.matches(env, "x"))
        val new = WebScrobbler.rotate(env)
        assertFalse(WebScrobbler.matches(env, old)); assertTrue(WebScrobbler.matches(env, new))
    }
}
