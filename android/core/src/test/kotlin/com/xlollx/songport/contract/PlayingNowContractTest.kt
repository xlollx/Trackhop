package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.EmbyProvider
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.ListenBrainzProvider
import com.xlollx.songport.providers.PlexProvider
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The song playing now, as each service's documentation says it is told; the songs and people are invented. */
class PlayingNowContractTest : ContractTest() {
    private fun connect(id: String, user: String = "me", userId: String = "0a1b2c3d4e5f60718293a4b5c6d7e8f9") =
        env.tokens.set(id, Tokens(accessToken = "server-token", userId = userId, userName = user, extra = mapOf("url" to "https://music.example")))

    @Test fun lastFmsKindMarksTheEntryThatPlays() = runBlocking {
        connect("librefm")
        json("""{"recenttracks":{"track":[
            {"artist":{"#text":"Paper Owls"},"name":"Amber Song","album":{"#text":"First"},"mbid":"","url":"u1","@attr":{"nowplaying":"true"}},
            {"artist":{"#text":"Paper Owls"},"name":"Bridge Song","album":{"#text":"First"},"mbid":"","url":"u2","date":{"uts":"1700000000"}}]}}""")
        assertEquals(listOf("Amber Song"), LibreFmProvider().nowPlaying(env).map { it.track.title })
        val r = next()
        assertEquals("user.getrecenttracks", r.query("method")); assertEquals("1", r.query("limit"))
        json("""{"recenttracks":{"track":{"artist":{"#text":"Paper Owls"},"name":"Bridge Song","url":"u2","date":{"uts":"1700000000"}}}}""")
        assertTrue(LibreFmProvider().nowPlaying(env).isEmpty())
    }

    @Test fun listenBrainzHasItsOwnCall() = runBlocking {
        connect("listenbrainz")
        json("""{"payload":{"count":1,"playing_now":true,"listens":[{"playing_now":true,"track_metadata":{"artist_name":"Paper Owls","track_name":"Amber Song","release_name":"First","additional_info":{"duration_ms":201000}}}]}}""")
        val t = ListenBrainzProvider().nowPlaying(env).single().track
        assertEquals("Amber Song", t.title); assertEquals(201_000L, t.durationMs)
        assertCall(next(), "GET", "api.listenbrainz.org", "/1/user/me/playing-now")
        json("""{"payload":{"count":0,"playing_now":true,"listens":[]}}""")
        assertTrue(ListenBrainzProvider().nowPlaying(env).isEmpty())
    }

    private fun entry(id: String, user: String, ago: Int = 0, more: String = "") =
        """{"id":"$id","title":"Song $id","artist":"Paper Owls","album":"First","duration":200,"username":"$user","minutesAgo":$ago,"playerId":1$more}"""

    @Test fun aSubsonicServerNamesEverybodyAndOnlyTheUsersOwnIsTaken() = runBlocking {
        connect("subsonic")
        json("""{"subsonic-response":{"status":"ok","version":"1.16.1","nowPlaying":{"entry":[${entry("1", "sister")},${entry("2", "Me")},${entry("3", "me", ago = 40)},${entry("4", "me", more = ",\"state\":\"stopped\"")}]}}}""")
        val p = SubsonicProvider().nowPlaying(env)
        assertEquals(listOf("2"), p.map { it.track.id }); assertEquals("", p[0].who)
        assertEquals("/rest/getNowPlaying", next().pathOnly())
        // A key whose account the server did not name: whose song it is, is said.
        connect("subsonic", user = "")
        json("""{"subsonic-response":{"status":"ok","version":"1.16.1","nowPlaying":{"entry":[${entry("1", "sister")}]}}}""")
        assertEquals("sister", SubsonicProvider().nowPlaying(env).single().who)
        json("""{"subsonic-response":{"status":"ok","version":"1.16.1","nowPlaying":{}}}""")
        assertTrue(SubsonicProvider().nowPlaying(env).isEmpty())
    }

    @Test fun jellyfinAndEmbyTakeTheSessionsOfTheUserThatPlayASong() = runBlocking {
        val sessions = """[{"UserId":"0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9","NowPlayingItem":{"Id":"s1","Name":"Amber Song","Type":"Audio","Artists":["Paper Owls"],"RunTimeTicks":2000000000}},
            {"UserId":"0a1b2c3d4e5f60718293a4b5c6d7e8f9","NowPlayingItem":{"Id":"m1","Name":"A film","Type":"Movie"}},
            {"UserId":"0a1b2c3d4e5f60718293a4b5c6d7e8f9"},
            {"UserId":"ffffffffffffffffffffffffffffffff","NowPlayingItem":{"Id":"s2","Name":"Somebody else's","Type":"Audio"}}]"""
        for ((id, p) in listOf("jellyfin" to JellyfinProvider(), "emby" to EmbyProvider())) {
            connect(id)
            json(sessions)
            assertEquals(listOf("s1"), p.nowPlaying(env).map { it.track.id })
            assertTrue(next().pathOnly().endsWith("/Sessions"))
        }
    }

    @Test fun plexTellsItsOwnerWithTheListenersNames() = runBlocking {
        env.tokens.set("plex", Tokens("OWNER", userName = "plex.lan:32400", extra = mapOf("url" to "https://plex.lan:32400", "machine" to "MACH")))
        json("""{"MediaContainer":{"size":2,"Metadata":[{"type":"track","ratingKey":"9","title":"Amber Song","grandparentTitle":"Paper Owls","User":{"id":"1","title":"owner"}},{"type":"movie","ratingKey":"10","title":"A film","User":{"id":"1","title":"owner"}}]}}""")
        val p = PlexProvider().nowPlaying(env).single()
        assertEquals("9", p.track.id); assertEquals("owner", p.who)
        assertCall(next(), "GET", "plex.lan", "/status/sessions")
        json("""{"MediaContainer":{"size":0}}""")
        assertTrue(PlexProvider().nowPlaying(env).isEmpty())
        text("", 403)
        try { PlexProvider().nowPlaying(env); fail() } catch (e: ProviderException) { assertEquals("play_plex_owner", e.message) }
    }
}
