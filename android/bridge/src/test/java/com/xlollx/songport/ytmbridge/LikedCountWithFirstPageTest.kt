package com.xlollx.songport.ytmbridge

import android.app.Application
import android.os.Bundle
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The liked songs as the service counts them travel with the first page of their listing
 * (`likedTotal`, `likedSkipped`), so that Trackhop removes nothing in a two-way pair on a listing
 * short of the count. In keys of their own: `total` stays the entries listed, and a page served
 * later carries neither. Against a local mock server; the answers are made up in the shape the
 * clients read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class LikedCountWithFirstPageTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application

    @Before fun setUp() {
        BridgeMock.start()
        app = RuntimeEnvironment.getApplication()
        BridgeCore.forgetCached("spotify", "")
        BridgeCore.forgetCached("anghami", ""); AnghamiWebClient.forgetSongs()
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }
        BridgeMock.stop()
        BridgeCore.forgetCached("spotify", "")
        BridgeCore.forgetCached("anghami", ""); AnghamiWebClient.forgetSongs()
    }

    private fun page(method: String, id: String, offset: Int = 0): Bundle = BridgeCore.call(app, method, id, Bundle().apply { putInt("offset", offset) })

    @Test fun spotifysLikedSongsComeWithItsCountAndTheEntriesNotRead() {
        val hash = { op: String -> op.hashCode().toUInt().toString(16).padStart(8, '0').repeat(8) }
        fun like(i: Int, named: Boolean = true) = """{"addedAt":{"isoString":"2024-01-01T00:00:00Z"},"track":{"_uri":"spotify:track:t$i","data":{"__typename":"Track",
            ${if (named) "\"name\":\"Song $i\"," else ""}"duration":{"totalMilliseconds":200000},"artists":{"items":[{"profile":{"name":"Artist"}}]}}}}"""
        val file = """{"track":{"_uri":"spotify:local:Me:Demos:Mine:90","data":{"__typename":"LocalTrack","name":"Mine"}}}"""
        val all = listOf(file) + (0 until BridgeCore.PAGE + 1).map { like(it) } + like(9000, named = false)
        BridgeMock.fixed = { r ->
            val host = r.getHeader(BridgeMock.ORIGINAL_HOST)
            val body = if (r.method == "POST" && host?.contains("api-partner") == true) parseJson(r.body.clone().readUtf8()) else null
            when {
                host == "open.spotify.com" -> MockResponse().setBody("""<html><script id="session" data-testid="session" type="application/json">
                    {"accessToken":"BQ-web-token","accessTokenExpirationTimestampMs":${System.currentTimeMillis() + 3_600_000},"isAnonymous":false,"clientId":"d8a5ed958d274c2e8ee717e6a4b0971d"}</script>
                    <script>var v="1.2.75.312.g5c3ea2d9";</script></html>""")
                host == "raw.githubusercontent.com" -> MockResponse().setBody("""{"operations":{"fetchLibraryTracks":{"hash":"${hash("fetchLibraryTracks")}"}}}""")
                host == "www.spotify.com" -> MockResponse().setBody("""{"profile":{"username":"spuser","name":"Me"}}""")
                host == "clienttoken.spotify.com" -> MockResponse().setBody("""{"response_type":"RESPONSE_GRANTED_TOKEN_RESPONSE","granted_token":{"token":"CT-granted","expires_after_seconds":1209600,"refresh_after_seconds":1209600}}""")
                body["operationName"].str == "fetchLibraryTracks" -> {
                    val offset = body["variables"]["offset"].long!!.toInt()
                    MockResponse().setBody("""{"data":{"me":{"library":{"tracks":{"totalCount":${all.size},"items":[${all.drop(offset).take(100).joinToString(",")}]}}}}}""")
                }
                else -> null
            }
        }
        SpotifyBridge.session.clear(app)
        SpotifyBridge.session.save(app, "sp_dc=dc-cookie; sp_t=device-1; sp_key=k", "spuser")
        SpotifyWebClient(app).rememberClientToken("CT-1", System.currentTimeMillis() + 86_400_000)

        val first = page("spotify.tracks", "__liked__")
        assertEquals(BridgeCore.PAGE + 3, first.getInt("likedTotal"))
        // The user's own files among them: a skipped entry as ever, and by its address beside the songs.
        assertEquals(listOf("spotify:local:Me:Demos:Mine:90"), parseJson(first.getString("ownFiles")!!).arr.map { it["uri"].str })
        assertEquals(listOf("90", "t9000"), parseJson(first.getString("likedSkipped")!!).arr.map { it["id"].str })
        // "total" stays what a Trackhop from before reads it as: the entries listed.
        assertEquals(BridgeCore.PAGE + 1, first.getInt("total"))
        val second = page("spotify.tracks", "__liked__", first.getInt("next"))
        assertFalse(second.containsKey("likedTotal") || second.containsKey("likedSkipped") || second.containsKey("ownFiles"))
    }

    private fun size(b: android.os.Bundle): Int = android.os.Parcel.obtain().run { try { writeBundle(b); dataSize() } finally { recycle() } }

    /** Thousands of the user's own files in one answer would pass what Android carries between two apps (1 MB): they come in pages too. */
    @Test fun thousandsOfOwnFilesComeInPages() {
        val tracks = (0 until 5).map { TrackDto(id = "t$it", title = "Song $it") }
        val files = (0 until 3000).map { OwnFileDto("spotify:local:Some+Band+%28live%29:A+long+album+name:A+song+of+mine+number+$it:240", "A song of mine number $it", listOf("Some Band (live)"), "A long album name", 240_000, 1_700_000_000_000, 5) }
        // As they were: all in the first answer.
        assertTrue(size(android.os.Bundle().apply { putString("ownFiles", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(OwnFileDto.serializer()), files)) }) > 1024 * 1024)
        val got = ArrayList<String>(); var offset: Int? = 0; var pages = 0; var songs = 0
        while (offset != null) {
            val b = BridgeCore.pageOf(tracks, files, offset)
            assertTrue("page $pages: ${size(b)}", size(b) < 500_000)
            b.getString("ownFiles")?.let { j -> got += parseJson(j).arr.map { it["uri"].str!! } }
            songs += parseJson(b.getString("json")!!).arr.size
            offset = if (b.containsKey("next")) b.getInt("next") else null
            assertTrue(++pages < 100)
        }
        assertEquals(files.map { it.uri }, got)
        assertEquals(5, songs)
    }

    @Test fun anghamisLikedSongsComeWithItsCount() {
        val sid = "i7:" + "abcdefgh" + ":" + "Q".repeat(126)
        org.junit.Assert.assertNull(AnghamiBridge.keep(app, sid, "6efce375-48b6-412e-b449-6cdd93178190"))
        BridgeMock.answer("""{"status":"ok","sections":[{"type":"playlist","data":[{"id":26,"name":"${'$'}1234567890LIKED#","count":3,"public":"1"}]}]}""")
        BridgeMock.answer("""{"status":"ok","PlaylistCount":"3","songorder":"2,1","sections":[{"type":"song","data":[
            {"id":"1","title":"One","artist":"A"},{"id":"2","title":"Two","artist":"B"}]}]}""")
        BridgeMock.answer("""{"status":"ok","sections":[{"type":"song","data":[]}]}""")
        val first = page("anghami.tracks", "__liked__")
        assertEquals(3, first.getInt("likedTotal"))
        assertEquals(2, first.getInt("total"))
        assertFalse(first.containsKey("likedSkipped"))
        // A playlist's own listing carries no such count: Trackhop has the playlists' own.
        BridgeMock.answer("""{"status":"ok","PlaylistCount":"1","songorder":"1","sections":[{"type":"song","data":[{"id":"1","title":"One","artist":"A"}]}]}""")
        assertFalse(page("anghami.tracks", "298799901").containsKey("likedTotal"))
    }
}
