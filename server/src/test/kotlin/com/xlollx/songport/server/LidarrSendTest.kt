package com.xlollx.songport.server

import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI

/** Lidarr sends: only the wanted albums, existing artists untouched, and no secrets in diagnostics. */
class LidarrSendTest {
    @get:Rule val tmp = TemporaryFolder()

    private val artistMbid = "artist-mbid"
    private val key = "very-secret-key"

    private data class Call(val method: String, val url: String, val headers: Map<String, String>, val body: String?) {
        val path: String get() = URI(url).path
    }

    private class FakeHttp(private val answer: (Call) -> LidarrHttpResponse) : LidarrHttp {
        val calls = ArrayList<Call>()
        override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): LidarrHttpResponse {
            val call = Call(method, url, headers, body)
            calls += call
            return answer(call)
        }
    }

    private fun ok(body: String = "{}") = LidarrHttpResponse(200, body)
    private fun env() = ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://localhost")

    private fun want(id: String = "w1", title: String = "Song", album: String = "Album") = Wanted.Want(
        id = id, title = title, artists = listOf("Artist"), album = album, durationMs = 180_000,
        isrc = null, recordingMbid = null, artistMbids = listOf(artistMbid), syncs = emptyList(), firstSeen = 1, got = false,
    )

    private fun group(id: String, type: String, title: String = id, date: String = "2020-01-01", artistMbid: String = this.artistMbid) =
        LidarrSend.ReleaseGroup(id, title, type, date, artistMbid)

    private fun recording(want: Wanted.Want, groups: List<LidarrSend.ReleaseGroup>) = LidarrSend.Recording(
        "recording-mbid", want.title, listOf(artistMbid), listOf("Artist"), want.durationMs, groups,
    )

    private fun artist(id: Int, mbid: String = artistMbid) = buildJsonObject {
        put("id", id)
        put("foreignArtistId", mbid)
    }

    private fun album(id: Int, mbid: String, monitored: Boolean = false, title: String = mbid) = buildJsonObject {
        put("id", id)
        put("foreignAlbumId", mbid)
        put("title", title)
        put("monitored", monitored)
    }

    private fun array(vararg values: JsonObject) = JsonArray(values.toList()).toString()
    private fun ids(call: Call) = parseJson(call.body!!)["albumIds"].arr.map { it.long!!.toInt() }

    private fun client(http: FakeHttp, sleeps: MutableList<Long> = ArrayList(), waitMs: Long = 0, pollMs: Long = 5_000) =
        LidarrClient("http://lidarr/", key, http, sleep = { sleeps += it }, albumWaitMs = waitMs, albumPollMs = pollMs)

    @Test fun singleIsPreferredAndTheNamedAlbumIsKeptForFallback() {
        val w = want(album = "Album (Deluxe Edition)")
        val album = group("album", "Album", "Album", "2020-01-01")
        val single = group("single", "Single", "Song", "2021-01-01")
        val plan = LidarrSend.chooseRelease(w, listOf(recording(w, listOf(album, single))))!!
        assertEquals("single", plan.releaseGroup.id)
        assertEquals("album", plan.namedAlbum?.id)
    }

    @Test fun withoutASingleTheNamedAlbumWinsOtherwiseTheEarliestAlbumWins() {
        val w = want(album = "Rumours (Expanded Edition)")
        val early = group("early", "Album", "Other", "1975-01-01")
        val named = group("named", "Album", "Rumours", "1977-01-01")
        assertEquals("named", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(named, early))))!!.releaseGroup.id)
        assertEquals("early", LidarrSend.chooseRelease(w.copy(album = "Unknown"), listOf(recording(w, listOf(named, early))))!!.releaseGroup.id)
        val ep = group("ep", "EP", "Song EP", "2024-01-01")
        assertEquals("ep", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(named, ep))))!!.releaseGroup.id)
    }

    @Test fun existingArtistOnlyTargetAlbumIsMonitoredAndASecondRunDoesNothing() = runBlocking {
        val e = env()
        val w = want()
        val groups = listOf(group("single", "Single", "Song"))
        var lookups = 0
        val logs = ArrayList<String>()
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok(array(artist(7)))
                call.method == "GET" && call.path == "/api/v1/album" -> ok(array(album(11, "single"), album(12, "other")))
                call.method == "PUT" && call.path == "/api/v1/album/monitor" -> ok()
                call.method == "POST" && call.path == "/api/v1/command" -> ok()
                else -> error("Unexpected call: $call")
            }
        }
        val result = LidarrSend.send(e, listOf(w), client(http), log = logs::add, lookup = { lookups++; listOf(recording(w, groups)) })
        assertEquals(emptyList<String>(), result.addedArtists)
        assertEquals(listOf(11), result.albumsMonitored)
        assertEquals(listOf(11), result.albumsSearched)
        assertEquals(4, http.calls.size)
        assertEquals(listOf(11), ids(http.calls.single { it.method == "PUT" }))
        assertEquals(listOf(11), ids(http.calls.single { it.method == "POST" }))
        assertTrue(http.calls.none { it.method == "POST" && it.path == "/api/v1/artist" })
        assertTrue(http.calls.all { it.headers["X-Api-Key"] == key && it.headers["Accept"] == "application/json" })

        val second = LidarrSend.send(e, listOf(w), client(http), log = logs::add, lookup = { lookups++; listOf(recording(w, groups)) })
        assertEquals(1, lookups)
        assertEquals(4, http.calls.size)
        assertTrue(second.plan.songs.isEmpty())
        assertTrue(second.errors.isEmpty())
        assertTrue(logs.joinToString("\n").contains("monitored 1 albums"))
    }

    @Test fun newArtistUsesLookupObjectFirstDefaultsAndPollsForAlbums() = runBlocking {
        val e = env()
        val w = want()
        val sleeps = ArrayList<Long>()
        var albumCalls = 0
        var posted: JsonObject? = null
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok("[]")
                call.method == "GET" && call.path == "/api/v1/artist/lookup" -> {
                    assertTrue(call.url, call.url.contains("lidarr%3Aartist-mbid"))
                    ok("""[{"artistName":"Artist","foreignArtistId":"artist-mbid","images":[{"coverType":"Poster"}],"addOptions":{"other":true}}]""")
                }
                call.method == "GET" && call.path == "/api/v1/qualityprofile" -> ok("""[{"id":4},{"id":9}]""")
                call.method == "GET" && call.path == "/api/v1/metadataprofile" -> ok("""[{"id":5},{"id":8}]""")
                call.method == "GET" && call.path == "/api/v1/rootfolder" -> ok("""[{"path":"/music"},{"path":"/other"}]""")
                call.method == "POST" && call.path == "/api/v1/artist" -> {
                    posted = parseJson(call.body!!) as JsonObject
                    ok("""{"id":7,"foreignArtistId":"artist-mbid"}""")
                }
                call.method == "GET" && call.path == "/api/v1/album" -> {
                    assertTrue(call.url.endsWith("artistId=7"))
                    albumCalls++
                    ok(if (albumCalls == 1) "[]" else array(album(21, "single")))
                }
                call.method == "PUT" && call.path == "/api/v1/album/monitor" -> ok()
                call.method == "POST" && call.path == "/api/v1/command" -> ok()
                else -> error("Unexpected call: $call")
            }
        }
        val result = LidarrSend.send(e, listOf(w), client(http, sleeps, waitMs = 5_000), log = {}, lookup = {
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        })
        assertEquals(listOf(artistMbid), result.addedArtists)
        assertEquals(listOf(5_000L), sleeps)
        assertEquals(2, albumCalls)
        assertEquals(listOf(21), result.albumsMonitored)
        assertEquals(4, posted!!["qualityProfileId"].int)
        assertEquals(5, posted!!["metadataProfileId"].int)
        assertEquals("/music", posted!!["rootFolderPath"].str)
        assertEquals(true, posted!!["monitored"].bool)
        assertEquals("none", posted!!["monitorNewItems"].str)
        assertEquals("none", posted!!["addOptions"]["monitor"].str)
        assertEquals(false, posted!!["addOptions"]["searchForMissingAlbums"].bool)
        assertEquals(true, posted!!["addOptions"]["other"].bool)
        assertEquals(1, posted!!["images"].arr.size)
    }

    @Test fun namedAlbumIsUsedWhenLidarrDoesNotHaveTheSingle() = runBlocking {
        val w = want()
        val groups = listOf(group("single", "Single", "Song"), group("album", "Album", "Album"))
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok(array(artist(7)))
                call.method == "GET" && call.path == "/api/v1/album" -> ok(array(album(31, "album"), album(32, "other")))
                call.method == "PUT" || call.method == "POST" -> ok()
                else -> error("Unexpected call: $call")
            }
        }
        val result = LidarrSend.send(env(), listOf(w), client(http), log = {}, lookup = { listOf(recording(w, groups)) })
        assertEquals(listOf(31), result.albumsMonitored)
        assertEquals(listOf(31), result.albumsSearched)
        assertTrue(result.unmatched.isEmpty())
    }

    @Test fun aReleaseLidarrDoesNotHaveIsUnmatchedAndNothingChanges() = runBlocking {
        val w = want()
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok(array(artist(7)))
                call.method == "GET" && call.path == "/api/v1/album" -> ok(array(album(44, "other")))
                else -> error("Unexpected mutation or call: $call")
            }
        }
        val result = LidarrSend.send(env(), listOf(w), client(http), log = {}, lookup = {
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        })
        assertEquals(listOf("w1"), result.unmatched.map { it.id })
        assertTrue(result.errors.any { it.message.contains("not available in Lidarr (metadata profile)") })
        assertEquals(2, http.calls.size)
    }

    @Test fun dryRunReturnsThePlanWithoutLidarrCallsOrSentMemory() = runBlocking {
        val e = env()
        val w = want()
        val http = FakeHttp { error("Dry run called Lidarr: $it") }
        var lookups = 0
        val result = LidarrSend.send(e, listOf(w), client(http), dryRun = true, log = {}, lookup = {
            lookups++
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        })
        assertTrue(result.dryRun)
        assertEquals("single", result.plan.songs.single().releaseGroup.id)
        assertEquals(0, http.calls.size)
        assertNull(e.keyValues("lidarr_sent_albums")[w.id])
        LidarrSend.send(e, listOf(w), client(http), dryRun = true, log = {}, lookup = { lookups++; emptyList() })
        assertEquals("the release plan is cached too", 1, lookups)
    }

    @Test fun alreadyMonitoredAlbumsAreOnlySearchedAgainForResearch() = runBlocking {
        val e = env()
        val w = want()
        var lookups = 0
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok(array(artist(7)))
                call.method == "GET" && call.path == "/api/v1/album" -> ok(array(album(11, "single", monitored = true)))
                call.method == "POST" && call.path == "/api/v1/command" -> ok()
                else -> error("Unexpected call: $call")
            }
        }
        val find: suspend (Wanted.Want) -> List<LidarrSend.Recording> = {
            lookups++
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        }
        val first = LidarrSend.send(e, listOf(w), client(http), log = {}, lookup = find)
        assertEquals(listOf(11), first.albumsAlreadyMonitored)
        assertTrue(first.albumsSearched.isEmpty())
        assertEquals(2, http.calls.size)

        val second = LidarrSend.send(e, listOf(w), client(http), research = true, log = {}, lookup = find)
        assertEquals(listOf(11), second.albumsSearched)
        assertEquals(1, http.calls.count { it.method == "POST" && it.path == "/api/v1/command" })
        assertTrue(http.calls.none { it.method == "PUT" })
        assertEquals("the cached MusicBrainz plan is reused", 1, lookups)
    }

    @Test fun positiveAndNegativePlansAreCachedAndTheBudgetStopsNewLookups() = runBlocking {
        val e = env()
        val good = want("good")
        val bad = want("bad", title = "Unknown")
        var lookups = 0
        val find: suspend (Wanted.Want) -> List<LidarrSend.Recording> = { w ->
            lookups++
            if (w.id == "bad") emptyList() else listOf(recording(w, listOf(group("single", "Single", "Song"))))
        }
        repeat(2) { assertEquals(1, LidarrSend.plan(e, listOf(good), lookup = find).songs.size) }
        repeat(2) { assertEquals(listOf("bad"), LidarrSend.plan(e, listOf(bad), lookup = find).unmatched.map { it.id }) }
        assertEquals(2, lookups)
        val outOfTime = LidarrSend.plan(e, listOf(want("later", title = "Later")), budgetMs = 0, lookup = find)
        assertEquals(2, lookups)
        assertTrue(outOfTime.errors.single().message.contains("time budget"))
    }

    @Test fun wrongKeysAndConnectionFailuresAreClearAndNeverLeakTheKey() = runBlocking {
        suspend fun runWith(http: FakeHttp): Pair<LidarrSend.Result, List<String>> {
            val logs = ArrayList<String>()
            val w = want()
            val result = LidarrSend.send(env(), listOf(w), client(http), log = logs::add, lookup = {
                listOf(recording(w, listOf(group("single", "Single", "Song"))))
            })
            return result to logs
        }
        val (wrong, wrongLogs) = runWith(FakeHttp { LidarrHttpResponse(401, key) })
        assertTrue(wrong.errors.any { "wrong API key" in it.message })
        assertFalse(wrongLogs.joinToString("\n").contains(key))

        val (refused, refusedLogs) = runWith(FakeHttp { throw ConnectException("connection refused using $key") })
        assertTrue(refused.errors.any { "connection refused" in it.message })
        assertFalse(refused.errors.joinToString("\n").contains(key))
        assertFalse(refusedLogs.joinToString("\n").contains(key))

        val (timeout, timeoutLogs) = runWith(FakeHttp { throw SocketTimeoutException("timed out using $key") })
        assertTrue(timeout.errors.any { "timed out" in it.message })
        assertFalse(timeoutLogs.joinToString("\n").contains(key))
    }

    @Test fun pollingTimeoutSaysTryAgainLaterWithoutMonitoringAnything() = runBlocking {
        val e = env()
        val w = want()
        val sleeps = ArrayList<Long>()
        var albumCalls = 0
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok("[]")
                call.method == "GET" && call.path == "/api/v1/artist/lookup" -> ok("""[{"foreignArtistId":"artist-mbid"}]""")
                call.method == "GET" && call.path == "/api/v1/qualityprofile" -> ok("""[{"id":1}]""")
                call.method == "GET" && call.path == "/api/v1/metadataprofile" -> ok("""[{"id":2}]""")
                call.method == "GET" && call.path == "/api/v1/rootfolder" -> ok("""[{"path":"/music"}]""")
                call.method == "POST" && call.path == "/api/v1/artist" -> ok("""{"id":7,"foreignArtistId":"artist-mbid"}""")
                call.method == "GET" && call.path == "/api/v1/album" -> { albumCalls++; ok("[]") }
                else -> error("Unexpected call: $call")
            }
        }
        val result = LidarrSend.send(e, listOf(w), client(http, sleeps, waitMs = 10_000, pollMs = 4_000), log = {}, lookup = {
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        })
        assertEquals(listOf(4_000L, 4_000L, 2_000L), sleeps)
        assertEquals(4, albumCalls)
        assertTrue(result.errors.any { "try again later" in it.message })
        assertEquals(listOf("w1"), result.unmatched.map { it.id })
    }

    @Test fun allArtistsShareOneMonitorRequestAndOneAlbumSearch() = runBlocking {
        val w1 = want("w1", title = "One")
        val w2 = want("w2", title = "Two").copy(artistMbids = listOf("artist-2"))
        val http = FakeHttp { call ->
            when {
                call.method == "GET" && call.path == "/api/v1/artist" -> ok(array(artist(1), artist(2, "artist-2")))
                call.method == "GET" && call.path == "/api/v1/album" && call.url.endsWith("artistId=1") -> ok(array(album(11, "single-1")))
                call.method == "GET" && call.path == "/api/v1/album" && call.url.endsWith("artistId=2") -> ok(array(album(21, "single-2")))
                call.method == "PUT" || call.method == "POST" -> ok()
                else -> error("Unexpected call: $call")
            }
        }
        val result = LidarrSend.send(env(), listOf(w1, w2), client(http), log = {}, lookup = { w ->
            val suffix = if (w.id == "w1") "1" else "2"
            val artist = if (w.id == "w1") artistMbid else "artist-2"
            listOf(LidarrSend.Recording("r-$suffix", w.title, listOf(artist), listOf("Artist"), w.durationMs,
                listOf(group("single-$suffix", "Single", w.title, artistMbid = artist))))
        })
        assertEquals(listOf(11, 21), result.albumsMonitored)
        assertEquals(1, http.calls.count { it.method == "PUT" })
        assertEquals(1, http.calls.count { it.method == "POST" })
        assertEquals(listOf(11, 21), ids(http.calls.single { it.method == "PUT" }))
        assertEquals(listOf(11, 21), ids(http.calls.single { it.method == "POST" }))
    }

    @Test fun testConnectionReturnsTheVersionWithTheApiHeader() = runBlocking {
        val http = FakeHttp { call ->
            assertEquals("GET", call.method)
            assertEquals("/api/v1/system/status", call.path)
            assertEquals(key, call.headers["X-Api-Key"])
            ok("""{"version":"1.2.3"}""")
        }
        assertEquals("1.2.3", client(http).testConnection())
    }
}
