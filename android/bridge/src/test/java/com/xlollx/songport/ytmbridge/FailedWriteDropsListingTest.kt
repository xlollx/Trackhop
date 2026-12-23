package com.xlollx.songport.ytmbridge

import android.app.Application
import android.os.Bundle
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A write that fails may have been taken by the service before its error (a 5xx after the add):
 * the listing kept for the playlist goes with it all the same, so that the read Trackhop makes next
 * ("add only what is missing") is the playlist as it is now, not the one from before the write.
 * Against a local mock server; the answers are made up in the shape the clients read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class FailedWriteDropsListingTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val realPage = QobuzRenewal.hiddenPage

    @Before fun setUp() {
        BridgeMock.start()
        app = RuntimeEnvironment.getApplication()
        BridgeCore.forgetCached("spotify", "")
        BridgeCore.forgetCached("qobuz", "")
    }

    @After fun tearDown() {
        BridgeMock.fixed = { null }
        BridgeMock.stop()
        BridgeCore.forgetCached("spotify", "")
        BridgeCore.forgetCached("qobuz", "")
        QobuzRenewal.hiddenPage = realPage
        QobuzRenewal.forget()
        QobuzWebClient.gapMs = 400
    }

    private fun page(method: String, id: String): Bundle = BridgeCore.call(app, method, id, Bundle().apply { putInt("offset", 0) })
    private fun ids(b: Bundle): List<String?> = parseJson(b.getString("json")!!).arr.map { it["id"].str }

    @Test fun spotifyAddAnsweredWithA502IsFollowedByARealRead() {
        val hash = { op: String -> op.hashCode().toUInt().toString(16).padStart(8, '0').repeat(8) }
        // The playlist as Spotify holds it: the add below goes through, then its answer is a 502.
        val held = ArrayList(listOf("t1", "t2"))
        var reads = 0
        BridgeMock.fixed = { r ->
            val host = r.getHeader(BridgeMock.ORIGINAL_HOST)
            val op = if (r.method == "POST" && host?.contains("api-partner") == true) parseJson(r.body.clone().readUtf8())["operationName"].str else null
            when {
                host == "open.spotify.com" -> MockResponse().setBody("""<html><script id="session" data-testid="session" type="application/json">
                    {"accessToken":"BQ-web-token","accessTokenExpirationTimestampMs":${System.currentTimeMillis() + 3_600_000},"isAnonymous":false,"clientId":"d8a5ed958d274c2e8ee717e6a4b0971d"}</script>
                    <script>var v="1.2.75.312.g5c3ea2d9";</script></html>""")
                host == "raw.githubusercontent.com" -> MockResponse().setBody("""{"operations":{${
                    listOf("addToPlaylist", "fetchPlaylist").joinToString(",") { "\"$it\":{\"hash\":\"${hash(it)}\"}" }}}}""")
                host == "www.spotify.com" -> MockResponse().setBody("""{"profile":{"username":"spuser","name":"Me"}}""")
                host == "clienttoken.spotify.com" -> MockResponse().setBody("""{"response_type":"RESPONSE_GRANTED_TOKEN_RESPONSE","granted_token":{"token":"CT-granted","expires_after_seconds":1209600,"refresh_after_seconds":1209600}}""")
                op == "fetchPlaylist" -> {
                    reads++
                    MockResponse().setBody("""{"data":{"playlistV2":{"__typename":"Playlist","content":{"totalCount":${held.size},"items":[${held.joinToString(",") {
                        """{"uid":"u$it","itemV2":{"_uri":"spotify:track:$it","data":{"__typename":"Track","uri":"spotify:track:$it","name":"Song $it","trackDuration":{"totalMilliseconds":200000},"artists":{"items":[{"profile":{"name":"Artist"}}]}}}}"""
                    }}]}}}}""")
                }
                op == "addToPlaylist" -> { held += "t3"; MockResponse().setResponseCode(502).setBody("bad gateway") }
                else -> null
            }
        }
        SpotifyBridge.session.clear(app)
        SpotifyBridge.session.save(app, "sp_dc=dc-cookie; sp_t=device-1; sp_key=k", "spuser")
        SpotifyWebClient(app).rememberClientToken("CT-1", System.currentTimeMillis() + 86_400_000)

        assertEquals(listOf("t1", "t2"), ids(page("spotify.tracks", "A")))
        val add = BridgeCore.call(app, "spotify.add", "A", Bundle().apply { putStringArray("uris", arrayOf("spotify:track:t3")) })
        assertTrue(add.getString("error"), add.getString("error")!!.contains("outcome unknown"))
        // Trackhop's read after the failed block: the playlist with the track Spotify took.
        assertEquals(listOf("t1", "t2", "t3"), ids(page("spotify.tracks", "A")))
        assertEquals(2, reads)
    }

    @Test fun qobuzAddThatFailsIsFollowedByARealRead() {
        QobuzRenewal.forget()
        QobuzRenewal.hiddenPage = { _, _, _ -> HiddenSessionPage.Result(null, "no page in tests") }
        QobuzWebClient.gapMs = 0
        assertNull(QobuzBridge.keep(app, "Ab3_" + "q".repeat(80) + "-Z", "798273057"))
        val held = ArrayList(listOf(1))
        var reads = 0
        BridgeMock.fixed = { r ->
            val path = r.requestUrl!!.encodedPath
            when {
                path.endsWith("/playlist/get") -> {
                    reads++
                    MockResponse().setBody("""{"id":7001,"tracks":{"offset":0,"limit":500,"total":${held.size},"items":[${held.joinToString(",") {
                        """{"id":${100 + it},"title":"Song $it","performer":{"id":9,"name":"Band"},"album":{"title":"Album","artist":{"name":"Band"}},"duration":200,"streamable":true}"""
                    }}]}}""")
                }
                path.endsWith("/playlist/addTracks") -> { held += 2; MockResponse().setResponseCode(502).setBody("bad gateway") }
                else -> null
            }
        }
        assertEquals(listOf("101"), ids(page("qobuz.tracks", "7001")))
        val add = BridgeCore.call(app, "qobuz.add", "7001", Bundle().apply { putStringArray("ids", arrayOf("102")) })
        assertTrue(add.containsKey("error"))
        assertEquals(listOf("101", "102"), ids(page("qobuz.tracks", "7001")))
        assertEquals(2, reads)
    }
}
