package com.xlollx.songport.server

import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.UnknownHostException
import java.util.Collections

/** Lidarr sends: only the wanted albums, existing artists untouched, and no secrets in diagnostics. */
class LidarrSendTest {
    @get:Rule val tmp = TemporaryFolder()

    private val artistMbid = "artist-mbid"
    private val key = "very-secret-key"

    private data class Call(val method: String, val url: String, val headers: Map<String, String>, val body: String?) {
        val path: String get() = URI(url).path
        val json: JsonObject get() = parseJson(body!!) as JsonObject
    }

    private class FakeHttp(private val answer: (Call) -> LidarrHttpResponse) : LidarrHttp {
        val calls = ArrayList<Call>()
        override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): LidarrHttpResponse {
            val call = Call(method, url, headers, body)
            calls += call
            return answer(call)
        }
    }

    /**
     * A small Lidarr that behaves as the real one does where it matters here: a newly added artist is
     * "set up" in the background (its addOptions stay until then, and its post-add pass runs at the end),
     * `monitor: "none"` unmonitors the artist and, at the end of the set-up, every album, and an older
     * Lidarr that does not know monitorNewItems monitors the albums of a monitored artist.
     */
    private class FakeLidarr(private val key: String) : LidarrHttp {
        class Alb(val id: Int, val mbid: String, var monitored: Boolean = false, val title: String = mbid)
        class Art(val id: Int, val mbid: String, var name: String = "Artist", var monitored: Boolean = true, var setupLeft: Int = 0, var addMonitor: String? = null) {
            val albums = ArrayList<Alb>()
        }

        val artists = ArrayList<Art>()
        val calls = ArrayList<Call>()
        /** The albums (release group ids) a newly added artist gets, by artist id. */
        val catalog = HashMap<String, List<String>>()
        /** Reads of GET /artist/{id} a new artist needs before Lidarr is done with it. */
        var setupPolls = 2
        var oldVersion = false
        var emptyPutAnswer = false
        var qualityProfiles = """[{"id":4,"name":"Any"},{"id":9,"name":"Lossless"}]"""
        var metadataProfiles = """[
            {"id":5,"name":"Standard","primaryAlbumTypes":[{"albumType":{"id":0,"name":"Album"},"allowed":true},{"albumType":{"id":1,"name":"Single"},"allowed":false}]},
            {"id":8,"name":"None","primaryAlbumTypes":[{"albumType":{"id":0,"name":"Album"},"allowed":false},{"albumType":{"id":1,"name":"Single"},"allowed":false}]},
            {"id":7,"name":"Albums and singles","primaryAlbumTypes":[{"albumType":{"id":0,"name":"Album"},"allowed":true},{"albumType":{"id":1,"name":"Single"},"allowed":true}]}]"""
        var rootFolders = """[{"path":"/music","defaultQualityProfileId":0,"defaultMetadataProfileId":0},{"path":"/other"}]"""
        /** Answers a call before the fake does. */
        var intercept: ((Call) -> LidarrHttpResponse?)? = null
        private var nextArtist = 100
        private var nextAlbum = 1000

        fun add(id: Int, mbid: String, monitored: Boolean = true, name: String = "Artist", vararg albums: Alb): Art =
            Art(id, mbid, name, monitored).also { a -> a.albums += albums; artists += a }

        fun album(mbid: String): Alb? = artists.flatMap { it.albums }.firstOrNull { it.mbid == mbid }

        private fun ok(body: String, code: Int = 200) = LidarrHttpResponse(code, body)

        private fun artistJson(a: Art): String = buildJsonObject {
            put("id", a.id); put("foreignArtistId", a.mbid); put("artistName", a.name); put("monitored", a.monitored)
            if (a.setupLeft > 0) put("addOptions", buildJsonObject { put("searchForMissingAlbums", false) })
        }.toString()

        private fun finish(a: Art) {
            when (a.addMonitor) {
                "all" -> a.albums.forEach { it.monitored = true }
                "none" -> a.albums.forEach { it.monitored = false }
            }
        }

        override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): LidarrHttpResponse {
            val call = Call(method, url, headers, body)
            calls += call
            intercept?.invoke(call)?.let { return it }
            if (headers["X-Api-Key"] != key) return LidarrHttpResponse(401, "")
            val path = call.path
            val artistId = Regex("/api/v1/artist/(\\d+)").matchEntire(path)?.groupValues?.get(1)?.toInt()
            return when {
                method == "GET" && path == "/api/v1/system/status" -> ok("""{"version":"2.1.0"}""")
                method == "GET" && path == "/api/v1/qualityprofile" -> ok(qualityProfiles)
                method == "GET" && path == "/api/v1/metadataprofile" -> ok(metadataProfiles)
                method == "GET" && path == "/api/v1/rootfolder" -> ok(rootFolders)
                method == "GET" && path == "/api/v1/artist" -> ok(artists.joinToString(",", "[", "]") { artistJson(it) })
                method == "GET" && artistId != null -> {
                    val a = artists.firstOrNull { it.id == artistId } ?: return LidarrHttpResponse(404, "")
                    if (a.setupLeft > 0 && --a.setupLeft == 0) finish(a)
                    ok(artistJson(a))
                }
                method == "GET" && path == "/api/v1/artist/lookup" -> {
                    val mbid = URLDecoder.decode(URI(url).rawQuery, "UTF-8").substringAfter("term=lidarr:")
                    if (mbid !in catalog) ok("[]")
                    else ok("""[{"id":0,"artistName":"Artist","foreignArtistId":"$mbid","images":[{"coverType":"Poster"}],"addOptions":null}]""")
                }
                method == "POST" && path == "/api/v1/artist" -> {
                    val b = call.json
                    val mbid = b["foreignArtistId"].str!!
                    val addMonitor = b["addOptions"]["monitor"].str
                    val a = Art(nextArtist++, mbid, b["artistName"].str ?: "Artist",
                        monitored = b["monitored"].bool == true && addMonitor != "none", setupLeft = setupPolls, addMonitor = addMonitor)
                    catalog[mbid].orEmpty().forEach { a.albums += Alb(nextAlbum++, it, monitored = if (oldVersion) a.monitored else b["monitorNewItems"].str != "none") }
                    artists += a
                    ok(artistJson(a), 201)
                }
                method == "GET" && path == "/api/v1/album" -> {
                    val id = URI(url).rawQuery.substringAfter("artistId=").toInt()
                    ok(artists.firstOrNull { it.id == id }?.albums.orEmpty().joinToString(",", "[", "]") { al ->
                        buildJsonObject { put("id", al.id); put("foreignAlbumId", al.mbid); put("title", al.title); put("monitored", al.monitored) }.toString()
                    })
                }
                method == "PUT" && path == "/api/v1/album/monitor" -> {
                    val ids = call.json["albumIds"].arr.map { it.int!! }
                    val monitored = call.json["monitored"].bool == true
                    artists.flatMap { it.albums }.filter { it.id in ids }.forEach { it.monitored = monitored }
                    if (emptyPutAnswer) ok("", 202) else ok("[]", 202)
                }
                method == "POST" && path == "/api/v1/command" -> ok("""{"id":1,"name":"AlbumSearch","status":"queued"}""", 201)
                else -> error("Unexpected call: $call")
            }
        }

        fun puts() = calls.filter { it.method == "PUT" }
        fun commands() = calls.filter { it.method == "POST" && it.path == "/api/v1/command" }
        fun posts() = calls.filter { it.method == "POST" && it.path == "/api/v1/artist" }
        fun ids(call: Call) = call.json["albumIds"].arr.map { it.long!!.toInt() }
    }

    private fun ok(body: String = "{}") = LidarrHttpResponse(200, body)
    private fun env() = ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://localhost")

    private fun want(id: String = "w1", title: String = "Song", album: String = "Album", vararg sources: String) = Wanted.Want(
        id = id, title = title, artists = listOf("Artist"), album = album, durationMs = 180_000,
        isrc = null, recordingMbid = null, artistMbids = listOf(artistMbid),
        syncs = sources.mapIndexed { i, s -> Wanted.From("sync$i", "Sync $i", s, "jellyfin") }, firstSeen = 1, got = false,
    )

    private fun group(
        id: String, type: String, title: String = id, date: String = "2020-01-01", artistMbid: String = this.artistMbid,
        vararg secondary: String,
    ) = LidarrSend.ReleaseGroup(id, title, type, date, artistMbid, secondary.toList())

    private fun recording(want: Wanted.Want, groups: List<LidarrSend.ReleaseGroup>) = LidarrSend.Recording(
        "recording-mbid", want.title, listOf(artistMbid), listOf("Artist"), want.durationMs, groups,
    )

    private fun artist(id: Int, mbid: String = artistMbid) = buildJsonObject {
        put("id", id)
        put("foreignArtistId", mbid)
    }

    private fun array(vararg values: JsonObject) = JsonArray(values.toList()).toString()

    private fun client(
        http: LidarrHttp, sleeps: MutableList<Long> = ArrayList(), waitMs: Long = 90_000, pollMs: Long = 5_000, url: String = "http://lidarr/",
        quality: String? = null, metadata: String? = null, root: String? = null,
    ) = LidarrClient(url, key, http, quality, metadata, root, sleep = { sleeps += it }, readyWaitMs = waitMs, readyPollMs = pollMs)

    private fun lidarr() = FakeLidarr(key)

    private fun find(vararg groups: LidarrSend.ReleaseGroup): suspend (Wanted.Want) -> List<LidarrSend.Recording> =
        { w -> listOf(recording(w, groups.toList())) }

    // ------------------------------------------------------------------ the choice of the release

    @Test fun singleIsPreferredAndTheNamedAlbumComesNext() {
        val w = want(album = "Album (Deluxe Edition)")
        val album = group("album", "Album", "Album", "2020-01-01")
        val single = group("single", "Single", "Song", "2021-01-01")
        val plan = LidarrSend.chooseRelease(w, listOf(recording(w, listOf(album, single))))!!
        assertEquals("single", plan.releaseGroup.id)
        assertEquals(listOf("single", "album"), plan.candidates.map { it.id })
    }

    @Test fun withoutASingleTheNamedAlbumWinsOtherwiseTheEarliestStudioAlbumWins() {
        val w = want(album = "Rumours (Expanded Edition)")
        val early = group("early", "Album", "Other", "1975-01-01")
        val named = group("named", "Album", "Rumours", "1977-01-01")
        assertEquals("named", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(named, early))))!!.releaseGroup.id)
        assertEquals("early", LidarrSend.chooseRelease(w.copy(album = "Unknown"), listOf(recording(w, listOf(named, early))))!!.releaseGroup.id)
        val ep = group("ep", "EP", "Song EP", "2024-01-01")
        assertEquals("ep", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(named, ep))))!!.releaseGroup.id)
    }

    @Test fun compilationsLiveAlbumsAndVariousArtistsAreNotTheAlbumOfASong() {
        val w = want(album = "Unknown")
        val hits = group("hits", "Album", "Greatest Hits", "1990-01-01", artistMbid, "Compilation")
        val live = group("live", "Album", "Live", "1991-01-01", artistMbid, "Live")
        val studio = group("studio", "Album", "Studio", "1999-01-01")
        val various = group("various", "Album", "Now 45", "1980-01-01", "89ad4ac3-39f7-470e-963a-56509c546377", "Compilation")
        val plan = LidarrSend.chooseRelease(w, listOf(recording(w, listOf(various, hits, live, studio))))!!
        // The studio album is first although it is the youngest; the others stay as fallbacks; Various Artists never.
        assertEquals(listOf("studio", "hits", "live"), plan.candidates.map { it.id })
        assertNull("only a Various Artists album: no plan, no artist to add", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(various)))))
        // A Single with a secondary type (a live single) is not preferred to a studio album either.
        val liveSingle = group("live-single", "Single", "Song (live)", "1980-01-01", artistMbid, "Live")
        assertEquals("studio", LidarrSend.chooseRelease(w, listOf(recording(w, listOf(liveSingle, studio))))!!.releaseGroup.id)
    }

    @Test fun anAlbumTheSourceNamesBeatsTheStudioAlbumsEvenWhenItIsLive() {
        val w = want(album = "Live at Wembley")
        val live = group("live", "Album", "Live at Wembley", "1992-01-01", artistMbid, "Live")
        val studio = group("studio", "Album", "Studio", "1980-01-01")
        assertEquals(listOf("live", "studio"), LidarrSend.chooseRelease(w, listOf(recording(w, listOf(studio, live))))!!.candidates.map { it.id })
    }

    @Test fun onlyTheReleasesOfOneArtistAreFallbacksOfASong() {
        val w = want()
        val mine = group("mine", "Single", "Song", "2020-01-01")
        val other = group("other", "Album", "Other", "2019-01-01", artistMbid = "someone-else")
        val plan = LidarrSend.chooseRelease(w, listOf(recording(w, listOf(other, mine))))!!
        assertEquals(artistMbid, plan.artistMbid)
        assertEquals(listOf("mine"), plan.candidates.map { it.id })
    }

    // ------------------------------------------------------------------ MusicBrainz

    private val songId = "11111111-1111-1111-1111-111111111111"
    private val artistId = "22222222-2222-2222-2222-222222222222"
    private val various = "89ad4ac3-39f7-470e-963a-56509c546377"
    private val groupA = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
    private val groupB = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
    private val groupC = "cccccccc-cccc-cccc-cccc-cccccccccccc"

    private fun release(id: String, status: String, date: String, group: String, type: String, credit: String, vararg secondary: String) =
        """{"id":"$id","title":"t","status":"$status","date":"$date","artist-credit":[{"name":"x","artist":{"id":"$credit","name":"x"}}],
            "release-group":{"id":"$group","title":"G-$group","primary-type":"$type","secondary-types":[${secondary.joinToString(",") { "\"$it\"" }}]}}"""

    private fun recordingJson(length: Long = 180_000, vararg releases: String) =
        """{"recordings":[{"id":"$songId","title":"Song","length":$length,"artist-credit":[{"name":"Artist","artist":{"id":"$artistId","name":"Artist"}}],"releases":[${releases.joinToString(",")}]}]}"""

    private fun paths(fetch: MutableList<String>, answer: (String) -> String?): suspend (String) -> String? = { path ->
        fetch += URLDecoder.decode(path, "UTF-8")
        answer(path)
    }

    @Test fun aGroupsDateIsTheEarliestOfItsReleasesBootlegsAreIgnoredAndTypesAreRead() = runBlocking {
        val body = recordingJson(180_000,
            release("r1", "Official", "2020-05-01", groupA, "Album", artistId),
            release("r2", "Official", "2019-01-01", groupA, "Album", artistId),
            release("r3", "Bootleg", "2001-01-01", groupB, "Album", artistId, "Live"),
            release("r4", "Official", "2018-03-03", groupC, "Album", various, "Compilation"))
        val asked = ArrayList<String>()
        val found = MusicBrainzReleaseLookup(paths(asked) { body }).lookup(want().copy(recordingMbid = songId))
        val groups = found.single().releaseGroups
        assertEquals(listOf(groupA, groupC), groups.map { it.id })
        assertEquals("2019-01-01", groups.first { it.id == groupA }.firstReleaseDate)
        assertEquals(listOf("Compilation"), groups.first { it.id == groupC }.secondaryTypes)
        assertEquals(various, groups.first { it.id == groupC }.artistMbid)
        assertEquals(artistId, groups.first { it.id == groupA }.artistMbid)
        assertTrue(found.single().exact)
        // The plan built from it never picks Various Artists' compilation.
        val plan = LidarrSend.chooseRelease(want().copy(recordingMbid = songId), found)!!
        assertEquals(listOf(groupA), plan.candidates.map { it.id })
        assertEquals(artistId, plan.artistMbid)
    }

    @Test fun oneSearchGivesTheRecordingAndItsReleasesAndTheIsrcFallsBackToTitleAndArtist() = runBlocking {
        val asked = ArrayList<String>()
        val withGroups = recordingJson(180_000, release("r1", "Official", "2020-05-01", groupA, "Single", artistId))
        val byRid = MusicBrainzReleaseLookup(paths(asked) { withGroups }).lookup(want().copy(recordingMbid = songId))
        assertEquals(1, asked.size)
        assertTrue(asked.single(), asked.single().startsWith("recording?query=rid:$songId&fmt=json"))
        assertEquals(1, byRid.size)

        asked.clear()
        // MusicBrainz knows no recording with that ISRC: the title and the artist are searched, and a live
        // version of another length is not the song.
        val titleSearch = recordingJson(300_000, release("r1", "Official", "2020-05-01", groupA, "Album", artistId))
        val fetch = paths(asked) { path -> if ("isrc" in URLDecoder.decode(path, "UTF-8")) """{"recordings":[]}""" else titleSearch }
        val byIsrc = MusicBrainzReleaseLookup(fetch).lookup(want().copy(isrc = "USRC17607839"))
        assertEquals(2, asked.size)
        assertTrue(asked[0], asked[0].startsWith("recording?query=isrc:USRC17607839&"))
        assertTrue(asked[1], asked[1].startsWith("recording?query=recording:\"Song\" AND artist:\"Artist\"&"))
        assertTrue("another length is another recording", byIsrc.isEmpty())

        val sameLength = recordingJson(181_500, release("r1", "Official", "2020-05-01", groupA, "Album", artistId))
        assertEquals(1, MusicBrainzReleaseLookup(paths(ArrayList()) { sameLength }).lookup(want()).size)
    }

    @Test fun aMusicBrainzThatDoesNotAnswerIsAnErrorNotAnEmptyAnswer() = runBlocking {
        try {
            MusicBrainzReleaseLookup(paths(ArrayList()) { null }).lookup(want())
            fail("no answer must not look like no recording")
        } catch (e: Exception) {
            assertTrue(e.message, "did not answer" in e.message.orEmpty())
        }
        try {
            MusicBrainzReleaseLookup(paths(ArrayList()) { "<html>" }).lookup(want())
            fail("an unreadable answer must not look like no recording")
        } catch (e: Exception) {
            assertTrue(e.message, "unreadable" in e.message.orEmpty())
        }
    }

    // ------------------------------------------------------------------ the plan

    @Test fun positiveAndNegativePlansAreCachedAndTheBudgetDefersNewLookupsWithOneNote() = runBlocking {
        val e = env()
        val good = want("good")
        val bad = want("bad", title = "Unknown")
        var lookups = 0
        val search: suspend (Wanted.Want) -> List<LidarrSend.Recording> = { w ->
            lookups++
            if (w.id == "bad") emptyList() else listOf(recording(w, listOf(group("single", "Single", "Song"))))
        }
        repeat(2) { assertEquals(1, LidarrSend.plan(e, listOf(good), lookup = search).songs.size) }
        repeat(2) { assertEquals(listOf("bad"), LidarrSend.plan(e, listOf(bad), lookup = search).unmatched.map { it.id }) }
        assertEquals(2, lookups)
        val outOfTime = LidarrSend.plan(e, listOf(want("later", title = "Later"), want("later2", title = "Later two")), budgetMs = 0, lookup = search)
        assertEquals(2, lookups)
        assertEquals("not looked up is not unmatched", emptyList<String>(), outOfTime.unmatched.map { it.id })
        assertEquals(listOf("later", "later2"), outOfTime.deferred.map { it.id })
        assertEquals("one note, not one error per song", 1, outOfTime.errors.size)
        assertTrue(outOfTime.errors.single().message.contains("2 songs were not looked up yet"))
    }

    @Test fun threeFailedLookupsInARowLeaveTheRestForALaterRun() = runBlocking {
        var lookups = 0
        val plan = LidarrSend.plan(env(), (1..6).map { want("w$it", title = "Song $it") }, lookup = { lookups++; throw IllegalStateException("MusicBrainz did not answer; try again later.") })
        assertEquals(3, lookups)
        assertEquals(6, plan.deferred.size)
        assertTrue(plan.unmatched.isEmpty())
        assertEquals(1, plan.errors.count { it.subject == "musicbrainz" })
        // Nothing failed was remembered as "no album".
        var again = 0
        val second = LidarrSend.plan(env(), listOf(want("w1")), lookup = { again++; emptyList() })
        assertEquals(1, again)
        assertEquals(1, second.unmatched.size)
    }

    // ------------------------------------------------------------------ Spotify's songs

    @Test fun aSongOnlySpotifyPlaylistsHaveIsOnlyFromSpotify() {
        for (s in listOf("spotify", "spotify_web", "spotify_bridge", "spotify@2", "spotify_web@3", "spotify_bridge@2", "Spotify")) {
            assertTrue(s, LidarrSend.onlyFromSpotify(want("w", "Song", "Album", s)))
        }
        assertTrue(LidarrSend.onlyFromSpotify(want("w", "Song", "Album", "spotify", "spotify_bridge@2")))
        // Another source has it too, or none is known: sent as any other.
        assertFalse(LidarrSend.onlyFromSpotify(want("w", "Song", "Album", "spotify", "deezer")))
        assertFalse(LidarrSend.onlyFromSpotify(want("w", "Song", "Album", "tidal")))
        assertFalse(LidarrSend.onlyFromSpotify(want("w", "Song", "Album", "app")))
        assertFalse(LidarrSend.onlyFromSpotify(want("w", "Song", "Album", "spotifyish")))
        assertFalse(LidarrSend.onlyFromSpotify(want()))
        assertNull(LidarrSend.leftOutLine(0))
        assertEquals("1 song only found in Spotify playlists was left out.", LidarrSend.leftOutLine(1))
        assertEquals("3 songs only found in Spotify playlists were left out.", LidarrSend.leftOutLine(3))
    }

    @Test fun theSongsOnlySpotifyPlaylistsHaveAreNeitherLookedUpNorSent() = runBlocking {
        val spotify = want("s1", "Spotify song", "Album", "spotify")
        val bridge = want("s2", "Bridge song", "Album", "spotify_bridge@2", "spotify_web")
        val both = want("b1", "Song", "Album", "spotify", "deezer")
        val looked = ArrayList<String>()
        val lookup: suspend (Wanted.Want) -> List<LidarrSend.Recording> = { looked += it.id; find(group("single", "Single", "Song"))(it) }
        val logs = ArrayList<String>()

        // Only Spotify's: nothing asked, of MusicBrainz or of Lidarr, and said so.
        val none = lidarr()
        val alone = LidarrSend.send(env(), listOf(spotify, bridge), client(none), log = logs::add, lookup = lookup)
        assertTrue(looked.isEmpty())
        assertTrue(none.calls.isEmpty())
        assertTrue(alone.songs.isEmpty())
        assertEquals(2, alone.leftOut)
        assertEquals("2 songs only found in Spotify playlists were left out.", alone.leftOutLine)
        assertTrue(logs.last(), logs.last().contains("2 only in Spotify playlists, left out"))

        // The preview says the same, and keeps the song another source has too.
        val preview = LidarrSend.send(env(), listOf(spotify, both, bridge), client(lidarr()), dryRun = true, lookup = lookup)
        assertEquals(listOf("b1"), preview.songs.map { it.want.id })
        assertEquals(LidarrSend.Status.PLANNED, preview.songs.single().status)
        assertEquals(2, preview.leftOut)

        // Sent: only that song, its album monitored and searched.
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single")) }
        val result = LidarrSend.send(env(), listOf(spotify, both, bridge), client(lidarr), lookup = lookup)
        assertEquals(listOf("b1"), result.songs.map { it.want.id })
        assertEquals(LidarrSend.Status.MONITORED, result.songs.single().status)
        assertEquals(listOf(11), result.albumsMonitored)
        assertEquals(2, result.leftOut)
        assertEquals(setOf("b1"), looked.toSet())

        // Nothing left out: no line.
        val plain = LidarrSend.send(env(), listOf(want()), client(lidarr()), dryRun = true, lookup = lookup)
        assertEquals(0, plain.leftOut)
        assertNull(plain.leftOutLine)
    }

    // ------------------------------------------------------------------ sending

    @Test fun existingArtistOnlyTargetAlbumIsMonitoredAndASecondRunDoesNothing() = runBlocking {
        val e = env()
        val w = want()
        var lookups = 0
        val logs = ArrayList<String>()
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single"), FakeLidarr.Alb(12, "other")) }
        val result = LidarrSend.send(e, listOf(w), client(lidarr), log = logs::add, lookup = { lookups++; find(group("single", "Single", "Song"))(it) })
        assertEquals(emptyList<LidarrSend.Added>(), result.addedArtists)
        assertEquals(listOf(11), result.albumsMonitored)
        assertEquals(listOf(11), result.albumsSearched)
        assertEquals(LidarrSend.Status.MONITORED, result.songs.single().status)
        assertEquals(listOf(11), lidarr.ids(lidarr.puts().single()))
        assertEquals(listOf(11), lidarr.ids(lidarr.commands().single()))
        // An artist that is there is never written: no POST or PUT on /artist, only the albums.
        assertTrue(lidarr.calls.none { it.path.startsWith("/api/v1/artist") && it.method != "GET" })
        assertTrue(lidarr.calls.all { it.headers["X-Api-Key"] == key && it.headers["Accept"] == "application/json" })
        assertTrue(lidarr.album("single")!!.monitored)
        assertFalse(lidarr.album("other")!!.monitored)
        val calls = lidarr.calls.size

        val second = LidarrSend.send(e, listOf(w), client(lidarr), log = logs::add, lookup = { lookups++; find(group("single", "Single", "Song"))(it) })
        assertEquals(1, lookups)
        assertEquals("a second run asks Lidarr nothing", calls, lidarr.calls.size)
        assertTrue(second.plan.songs.isEmpty())
        assertTrue(second.songs.isEmpty())
        assertTrue(second.errors.isEmpty())
        assertTrue(logs.joinToString("\n").contains("monitored 1 albums"))
        // One entry per song (and the Lidarr it belongs to), not a pending marker beside each.
        assertEquals(2, e.keyValues("lidarr_sent_albums").size)
    }

    @Test fun existingArtistWithOtherMonitoredAlbumsIsNeverTouched() = runBlocking {
        val lidarr = lidarr().apply {
            add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single"), FakeLidarr.Alb(12, "mine", monitored = true), FakeLidarr.Alb(13, "also-mine", monitored = true))
        }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(listOf(11), result.albumsMonitored)
        assertTrue("nothing is unmonitored on an artist that was there", lidarr.puts().none { it.json["monitored"].bool == false })
        assertTrue(lidarr.album("mine")!!.monitored && lidarr.album("also-mine")!!.monitored)
    }

    @Test fun aNewArtistIsAddedWithNoAlbumAndOnlyTheTargetIsMonitoredOnceLidarrIsDone() = runBlocking {
        val e = env()
        val sleeps = ArrayList<Long>()
        val lidarr = lidarr().apply { catalog[artistMbid] = listOf("single", "other-1", "other-2") }
        val result = LidarrSend.send(e, listOf(want()), client(lidarr, sleeps), log = {}, lookup = find(group("single", "Single", "Song")))

        val posted = lidarr.posts().single().json
        assertEquals(4, posted["qualityProfileId"].int)
        assertEquals("the built-in empty profile \"None\" is never the default", 5, posted["metadataProfileId"].int)
        assertEquals("/music", posted["rootFolderPath"].str)
        assertEquals(true, posted["monitored"].bool)
        assertEquals("none", posted["monitorNewItems"].str)
        assertEquals(false, posted["addOptions"]["searchForMissingAlbums"].bool)
        // monitor "none" would make Lidarr unmonitor the artist and, when its set-up ends, every album.
        assertNull(posted["addOptions"]["monitor"])
        assertNull(posted["addOptions"]["albumsToMonitor"])
        assertEquals(1, posted["images"].arr.size)

        assertEquals(listOf(LidarrSend.Added(artistMbid, "Artist")), result.addedArtists)
        assertEquals(listOf(5_000L), sleeps)
        val artist = lidarr.artists.single()
        assertTrue("the artist stays monitored, or Lidarr would never look for the album again", artist.monitored)
        assertEquals(listOf("single"), artist.albums.filter { it.monitored }.map { it.mbid })
        assertEquals(listOf(artist.albums.first { it.mbid == "single" }.id), result.albumsMonitored)
        assertEquals(result.albumsMonitored, lidarr.ids(lidarr.commands().single()))
        // Only after Lidarr was done with the artist: the last poll came before the first change.
        val lastPoll = lidarr.calls.indexOfLast { it.method == "GET" && Regex("/api/v1/artist/\\d+").matches(it.path) }
        assertTrue(lidarr.calls.indexOf(lidarr.puts().single()) > lastPoll)
        assertTrue(lidarr.calls.indexOf(lidarr.commands().single()) > lastPoll)
    }

    @Test fun anArtistThatIsNotSetUpInTimeIsLeftForALaterRunAndNothingIsMonitored() = runBlocking {
        val e = env()
        val lidarr = lidarr().apply { catalog[artistMbid] = listOf("single"); setupPolls = 1000 }
        val sleeps = ArrayList<Long>()
        val first = LidarrSend.send(e, listOf(want()), client(lidarr, sleeps, waitMs = 10_000, pollMs = 4_000), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(listOf(4_000L, 4_000L, 2_000L), sleeps)
        assertEquals(LidarrSend.Status.DEFERRED, first.songs.single().status)
        assertTrue(first.songs.single().message!!.contains("run it again"))
        assertTrue(lidarr.puts().isEmpty() && lidarr.commands().isEmpty())
        assertEquals("not remembered as sent", 1, e.keyValues("lidarr_sent_albums").size)

        // Later Lidarr is done: the artist is there, and this run only reads and monitors.
        lidarr.artists.single().setupLeft = 0
        val second = LidarrSend.send(e, listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(emptyList<LidarrSend.Added>(), second.addedArtists)
        assertEquals(LidarrSend.Status.MONITORED, second.songs.single().status)
        assertEquals(1, lidarr.posts().size)
        assertTrue(lidarr.album("single")!!.monitored)
    }

    @Test fun severalNewArtistsShareOneWaitNotOneEach() = runBlocking {
        val lidarr = lidarr().apply { catalog["a-1"] = listOf("s-1"); catalog["a-2"] = listOf("s-2"); catalog["a-3"] = listOf("s-3"); setupPolls = 1000 }
        val sleeps = ArrayList<Long>()
        val wants = listOf("a-1", "a-2", "a-3").mapIndexed { i, a -> want("w$i", title = "Song $i").copy(artistMbids = listOf(a)) }
        val result = LidarrSend.send(env(), wants, client(lidarr, sleeps, waitMs = 10_000, pollMs = 4_000), log = {}, lookup = { w ->
            val n = w.artistMbids.single().removePrefix("a-")
            listOf(LidarrSend.Recording("r$n", w.title, w.artistMbids, listOf("Artist"), 0, listOf(group("s-$n", "Single", artistMbid = w.artistMbids.single()))))
        })
        assertEquals("one deadline for all three", listOf(4_000L, 4_000L, 2_000L), sleeps)
        assertEquals(3, result.songs.count { it.status == LidarrSend.Status.DEFERRED })
        assertEquals(3, lidarr.posts().size)
    }

    @Test fun anOlderLidarrThatMonitorsEverythingGetsItsOtherAlbumsUnmonitoredOnlyForNewArtists() = runBlocking {
        val lidarr = lidarr().apply { catalog[artistMbid] = listOf("single", "other-1", "other-2"); oldVersion = true }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        val artist = lidarr.artists.single()
        assertEquals(listOf("single"), artist.albums.filter { it.monitored }.map { it.mbid })
        val off = lidarr.puts().single { it.json["monitored"].bool == false }
        assertEquals(artist.albums.filter { it.mbid != "single" }.map { it.id }, lidarr.ids(off))
        assertEquals(LidarrSend.Status.MONITORED, result.songs.single().status)
        // The album was monitored by the old Lidarr already: it is searched, and no extra PUT is needed for it.
        assertEquals(listOf(artist.albums.first { it.mbid == "single" }.id), lidarr.ids(lidarr.commands().single()))
    }

    @Test fun namedAlbumIsUsedWhenLidarrDoesNotHaveTheSingle() = runBlocking {
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(31, "album"), FakeLidarr.Alb(32, "other")) }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song"), group("album", "Album", "Album")))
        assertEquals(listOf(31), result.albumsMonitored)
        assertEquals(listOf(31), result.albumsSearched)
        assertEquals("album", result.songs.single().release!!.id)
        assertTrue(result.unmatched.isEmpty() && result.unavailable.isEmpty())
    }

    @Test fun theFallbackWalksTheWholeListOfCandidates() = runBlocking {
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(41, "studio")) }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(
            group("single", "Single", "Song"), group("named", "Album", "Album"), group("studio", "Album", "Elsewhere", "2018-01-01"),
        ))
        assertEquals(listOf(41), result.albumsMonitored)
        assertEquals("studio", result.songs.single().release!!.id)
    }

    @Test fun aReleaseLidarrDoesNotHaveIsUnavailableAndNothingChanges() = runBlocking {
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(44, "other")) }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(listOf("w1"), result.unavailable.map { it.id })
        val song = result.songs.single()
        assertEquals(LidarrSend.Status.UNAVAILABLE, song.status)
        assertTrue(song.message!!.contains("metadata profile"))
        assertEquals(2, lidarr.calls.size)
        assertTrue(lidarr.puts().isEmpty() && lidarr.commands().isEmpty())
    }

    @Test fun anExistingArtistWithoutAlbumsIsTryAgainLaterNotAMetadataProfileProblem() = runBlocking {
        val lidarr = lidarr().apply { add(7, artistMbid) }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        val song = result.songs.single()
        assertEquals(LidarrSend.Status.DEFERRED, song.status)
        assertTrue(song.message!!, "no albums" in song.message!! && "metadata profile" !in song.message!!)
    }

    @Test fun anExistingArtistThatIsNotMonitoredIsLeftThatWayAndSaidSo() = runBlocking {
        val lidarr = lidarr().apply { add(7, artistMbid, monitored = false, name = "Quiet Artist", FakeLidarr.Alb(11, "single")) }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(listOf(11), result.albumsMonitored)
        assertTrue(lidarr.calls.none { it.path.startsWith("/api/v1/artist") && it.method != "GET" })
        assertFalse(lidarr.artists.single().monitored)
        assertTrue(result.notes.single(), "Quiet Artist is not monitored" in result.notes.single())
    }

    @Test fun anArtistLidarrFindsUnderAMergedIdIsTheOneItAlreadyHas() = runBlocking {
        val lidarr = lidarr().apply {
            add(7, "new-id", true, "Artist", FakeLidarr.Alb(11, "single"))
            catalog["old-id"] = emptyList()
            intercept = { call ->
                if (call.path == "/api/v1/artist/lookup") ok("""[{"artistName":"Artist","foreignArtistId":"new-id"}]""") else null
            }
        }
        val w = want().copy(artistMbids = listOf("old-id"))
        val result = LidarrSend.send(env(), listOf(w), client(lidarr), log = {}, lookup = { listOf(LidarrSend.Recording("r", w.title, listOf("old-id"), listOf("Artist"), 0, listOf(group("single", "Single", artistMbid = "old-id")))) })
        assertTrue("no second copy of the artist", lidarr.posts().isEmpty())
        assertEquals(listOf(11), result.albumsMonitored)
    }

    @Test fun anArtistThatCannotBeAddedFailsItsSongsAndTheOthersGoOn() = runBlocking {
        val lidarr = lidarr().apply { add(2, "artist-2", true, "Two", FakeLidarr.Alb(21, "single-2")) }
        val w1 = want("w1", title = "One")
        val w2 = want("w2", title = "Two").copy(artistMbids = listOf("artist-2"))
        val result = LidarrSend.send(env(), listOf(w1, w2), client(lidarr), log = {}, lookup = { w ->
            val n = if (w.id == "w1") "1" else "2"
            val artist = if (w.id == "w1") artistMbid else "artist-2"
            listOf(LidarrSend.Recording("r$n", w.title, listOf(artist), listOf("Artist"), 0, listOf(group("single-$n", "Single", artistMbid = artist))))
        })
        assertEquals(LidarrSend.Status.FAILED, result.songs.first { it.want.id == "w1" }.status)
        assertEquals(LidarrSend.Status.MONITORED, result.songs.first { it.want.id == "w2" }.status)
        assertTrue(result.errors.any { "could not find MusicBrainz artist" in it.message })
        assertEquals(listOf(21), result.albumsMonitored)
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
        assertEquals(LidarrSend.Status.PLANNED, result.songs.single().status)
        assertEquals(0, http.calls.size)
        assertEquals("nothing is written to the memory of what was sent", 0, e.keyValues("lidarr_sent_albums").size)
        LidarrSend.send(e, listOf(w), client(http), dryRun = true, log = {}, lookup = { lookups++; emptyList() })
        assertEquals("the release plan is cached too", 1, lookups)
    }

    /** The memory of MusicBrainz's answers is one file written whole: not at every song looked up, and all of it when a send is stopped. */
    @Test fun theAnswersAreWrittenInGroups() = runBlocking {
        val dir = tmp.newFolder()
        val e = ServerEnv(dir, Strings(emptyMap()), "http://localhost")
        val file = java.io.File(dir, "kv/lidarr_musicbrainz_release_plans.json")
        val sizes = LinkedHashSet<Long>()
        val find: suspend (Wanted.Want) -> List<LidarrSend.Recording> = { sizes += file.length(); emptyList() }
        LidarrSend.plan(e, List(100) { want("w$it", title = "Song $it") }, lookup = find)
        assertTrue("written ${sizes.size - 1} times for 100 songs", sizes.size - 1 in 1..10)
        assertEquals(100, ServerEnv(dir, Strings(emptyMap()), "").keyValues("lidarr_musicbrainz_release_plans").size)
        // Stopped at the 8th song: the seven answers before it stay.
        runCatching { LidarrSend.plan(e, List(20) { want("s$it", title = "Other $it") }, lookup = { if (it.id == "s7") throw kotlinx.coroutines.CancellationException("stop") else emptyList() }) }
        assertEquals(107, ServerEnv(dir, Strings(emptyMap()), "").keyValues("lidarr_musicbrainz_release_plans").size)
        // The same song twice in a list is looked up once.
        var n = 0
        LidarrSend.plan(e, listOf(want("a", title = "Twice"), want("b", title = "Twice")), lookup = { n++; emptyList() })
        assertEquals(1, n)
    }

    /** A full memory lets the oldest answers go, never all of them. */
    @Test fun aFullMemoryKeepsTheNewestAnswers() = runBlocking {
        val dir = tmp.newFolder()
        java.io.File(dir, "kv").mkdirs()
        // The newest first, so that their place in the file says nothing.
        java.io.File(dir, "kv/lidarr_musicbrainz_release_plans.json").writeText((19_999 downTo 0).joinToString(",", "{", "}") { "\"k$it\":\"{\\\"at\\\":${1_000 + it}}\"" })
        val e = ServerEnv(dir, Strings(emptyMap()), "http://localhost")
        val kv = e.keyValues("lidarr_musicbrainz_release_plans")
        assertEquals(20_000, kv.size)
        LidarrSend.plan(e, List(2) { want("w$it", title = "Song $it") }, lookup = { emptyList() })
        assertTrue("${kv.size} left", kv.size in 10_000..20_000)
        assertTrue(kv["k19999"] != null && kv["k12000"] != null)
        assertEquals(null, kv["k0"])
        var n = 0
        LidarrSend.plan(e, List(2) { want("w$it", title = "Song $it") }, lookup = { n++; emptyList() })
        assertEquals("the new answers are kept", 0, n)
    }

    @Test fun alreadyMonitoredAlbumsAreOnlySearchedAgainForResearch() = runBlocking {
        val e = env()
        val w = want()
        var lookups = 0
        val lidarr = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single", monitored = true)) }
        val search: suspend (Wanted.Want) -> List<LidarrSend.Recording> = {
            lookups++
            listOf(recording(w, listOf(group("single", "Single", "Song"))))
        }
        val first = LidarrSend.send(e, listOf(w), client(lidarr), log = {}, lookup = search)
        assertEquals(listOf(11), first.albumsAlreadyMonitored)
        assertTrue(first.albumsSearched.isEmpty())
        assertEquals(LidarrSend.Status.ALREADY, first.songs.single().status)
        assertEquals(2, lidarr.calls.size)

        val second = LidarrSend.send(e, listOf(w), client(lidarr), research = true, log = {}, lookup = search)
        assertEquals(listOf(11), second.albumsSearched)
        assertEquals(1, lidarr.commands().size)
        assertTrue(lidarr.puts().isEmpty())
        assertEquals("the cached MusicBrainz plan is reused", 1, lookups)
    }

    @Test fun aSearchThatDidNotStartIsRetriedWithoutMonitoringAgain() = runBlocking {
        val e = env()
        val lidarr = lidarr().apply {
            add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single"))
            intercept = { call -> if (call.path == "/api/v1/command") LidarrHttpResponse(500, "") else null }
        }
        val search = find(group("single", "Single", "Song"))
        val first = LidarrSend.send(e, listOf(want()), client(lidarr), log = {}, lookup = search)
        assertEquals(LidarrSend.Status.MONITORED, first.songs.single().status)
        assertTrue(first.songs.single().message!!.contains("next run"))
        assertTrue(first.errors.any { "HTTP 500" in it.message })
        assertEquals("11:search", e.keyValues("lidarr_sent_albums")["w1"])

        lidarr.intercept = null
        val second = LidarrSend.send(e, listOf(want()), client(lidarr), log = {}, lookup = search)
        assertEquals(1, lidarr.puts().size)
        assertEquals(listOf(11), second.albumsSearched)
        assertEquals("11", e.keyValues("lidarr_sent_albums")["w1"])
        val third = LidarrSend.send(e, listOf(want()), client(lidarr), log = {}, lookup = search)
        assertTrue(third.songs.isEmpty())
    }

    @Test fun aRedirectIsAnErrorThatSaysWhereItLeadsAndNeverAnAnswer() = runBlocking {
        // The address itself redirects (http to https at a proxy, a login page): said, with where it leads, without its query, its user name or the key.
        val moved = FakeHttp { LidarrHttpResponse(301, "", "https://user:pw@music.example.org/lidarr/api/v1/system/status?rd=secret-token#x") }
        val failure = try { client(moved).testConnection(); null } catch (e: LidarrException) { e }
        val said = failure!!.message!!
        assertTrue(said, "redirects to https://music.example.org/lidarr/api/v1/system/status (HTTP 301)" in said)
        assertFalse(said, "secret-token" in said || "user:pw" in said || key in said)
        assertEquals(1, moved.calls.size)

        // A write that was redirected did not happen: a search that did not start, never one that was "searched".
        val e = env()
        val lidarr = lidarr().apply {
            add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single"))
            intercept = { call -> if (call.method == "POST" && call.path == "/api/v1/command") LidarrHttpResponse(302, "", "https://login.example.org/sso?rd=1") else null }
        }
        val result = LidarrSend.send(e, listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertTrue(result.albumsSearched.isEmpty())
        assertEquals(LidarrSend.Status.MONITORED, result.songs.single().status)
        assertTrue(result.songs.single().message!!.contains("did not start"))
        assertTrue(result.errors.toString(), result.errors.any { "redirects to https://login.example.org/sso (HTTP 302)" in it.message })
        assertEquals("11:search", e.keyValues("lidarr_sent_albums")["w1"])

        // An artist whose adding was redirected is not added: the song failed.
        val adding = lidarr().apply {
            catalog[artistMbid] = listOf("single")
            intercept = { call -> if (call.method == "POST" && call.path == "/api/v1/artist") LidarrHttpResponse(307, "", "http://elsewhere/") else null }
        }
        val failed = LidarrSend.send(env(), listOf(want()), client(adding), log = {}, lookup = find(group("single", "Single", "Song")))
        assertEquals(LidarrSend.Status.FAILED, failed.songs.single().status)
        assertTrue(failed.addedArtists.isEmpty())
        assertTrue(failed.songs.single().message!!, failed.songs.single().message!!.contains("redirects to http://elsewhere/ (HTTP 307)"))
    }

    @Test fun allArtistsShareOneMonitorRequestAndOneAlbumSearch() = runBlocking {
        val lidarr = lidarr().apply {
            add(1, artistMbid, true, "One", FakeLidarr.Alb(11, "single-1"))
            add(2, "artist-2", true, "Two", FakeLidarr.Alb(21, "single-2"))
        }
        val w1 = want("w1", title = "One")
        val w2 = want("w2", title = "Two").copy(artistMbids = listOf("artist-2"))
        val result = LidarrSend.send(env(), listOf(w1, w2), client(lidarr), log = {}, lookup = { w ->
            val suffix = if (w.id == "w1") "1" else "2"
            val artist = if (w.id == "w1") artistMbid else "artist-2"
            listOf(LidarrSend.Recording("r-$suffix", w.title, listOf(artist), listOf("Artist"), w.durationMs,
                listOf(group("single-$suffix", "Single", w.title, artistMbid = artist))))
        })
        assertEquals(listOf(11, 21), result.albumsMonitored)
        assertEquals(1, lidarr.puts().size)
        assertEquals(1, lidarr.commands().size)
        assertEquals(listOf(11, 21), lidarr.ids(lidarr.puts().single()))
        assertEquals(listOf(11, 21), lidarr.ids(lidarr.commands().single()))
    }

    @Test fun whatWasSentBelongsToOneLidarr() = runBlocking {
        val e = env()
        val a = lidarr().apply { add(7, artistMbid, true, "Artist", FakeLidarr.Alb(11, "single")) }
        val b = lidarr().apply { add(8, artistMbid, true, "Artist", FakeLidarr.Alb(51, "single")) }
        val search = find(group("single", "Single", "Song"))
        LidarrSend.send(e, listOf(want()), client(a, url = "http://lidarr-a:8686"), log = {}, lookup = search)
        assertEquals(1, a.puts().size)
        // A dry run against another Lidarr plans the song again and does not wipe what the first one remembers.
        val preview = LidarrSend.send(e, listOf(want()), client(b, url = "http://lidarr-b:8686"), dryRun = true, log = {}, lookup = search)
        assertEquals(1, preview.plan.songs.size)
        assertEquals("11", e.keyValues("lidarr_sent_albums")["w1"])
        // The other Lidarr is a new start: the song is sent to it.
        val sent = LidarrSend.send(e, listOf(want()), client(b, url = "http://lidarr-b:8686"), log = {}, lookup = search)
        assertEquals(listOf(51), sent.albumsMonitored)
        assertEquals("http://lidarr-b:8686", e.keyValues("lidarr_sent_albums")["@instance"])
        assertTrue(LidarrSend.send(e, listOf(want()), client(b, url = "http://lidarr-b:8686/"), log = {}, lookup = search).songs.isEmpty())
    }

    @Test fun onlyOneSendRunsAtATimeForAPerson() = runBlocking {
        val e = env()
        val order = Collections.synchronizedList(ArrayList<String>())
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fun http(tag: String, gate: Boolean) = LidarrHttp { method, url, _, _ ->
            val path = URI(url).path
            order += "$tag $method $path"
            if (gate && method == "GET" && path == "/api/v1/artist") {
                inside.complete(Unit)
                release.await()
            }
            when {
                path == "/api/v1/artist" -> ok(array(artist(7)))
                path == "/api/v1/album" -> ok("""[{"id":11,"foreignAlbumId":"single-$tag","title":"t","monitored":false}]""")
                else -> ok("""{"id":1}""")
            }
        }
        fun send(tag: String, gate: Boolean) = async(Dispatchers.Default) {
            val w = want("w-$tag", title = "Song $tag")
            LidarrSend.send(e, listOf(w), client(http(tag, gate)), log = {}, lookup = { listOf(recording(w, listOf(group("single-$tag", "Single", w.title)))) })
        }
        val first = send("A", true)
        withTimeout(10_000) { inside.await() }
        val second = send("B", false)
        delay(300)
        assertTrue("the second send waits for the first: ${order.toList()}", order.none { it.startsWith("B") })
        release.complete(Unit)
        withTimeout(10_000) { first.await(); second.await() }
        val firstB = order.indexOfFirst { it.startsWith("B") }
        assertTrue(order.toList().toString(), firstB > order.indexOfLast { it.startsWith("A") })
    }

    // ------------------------------------------------------------------ the client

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

        val (unknown, _) = runWith(FakeHttp { throw UnknownHostException("lidarr: Name or service not known") })
        assertTrue(unknown.errors.joinToString(), unknown.errors.any { "host name was not found" in it.message })
        assertEquals(LidarrSend.Status.FAILED, unknown.songs.single().status)
    }

    private suspend fun failure(http: LidarrHttp, url: String = "http://lidarr/"): String =
        try { client(http, url = url).testConnection(); "no error" } catch (e: LidarrException) { e.message.orEmpty() }

    @Test fun commonMistakesGetAClearMessage() = runBlocking {
        assertTrue(failure(FakeHttp { LidarrHttpResponse(403, "") }).contains("HTTP 403"))
        assertTrue(failure(FakeHttp { LidarrHttpResponse(404, "<html>") }).contains("URL base"))
        assertTrue(failure(FakeHttp { ok("<html><body>Login</body></html>") }).contains("not JSON"))
        assertTrue(failure(FakeHttp { LidarrHttpResponse(502, "") }).contains("HTTP 502"))
        assertEquals("Lidarr answered without a version.", failure(FakeHttp { ok("{}") }))
        // Lidarr's own validation message is shown, without the key it may repeat.
        val message = failure(FakeHttp { LidarrHttpResponse(400, """[{"propertyName":"Path","errorMessage":"Path is $key already configured"}]""") })
        assertTrue(message, "already configured" in message && key !in message && "[redacted]" in message)
    }

    @Test fun anAddressWithAPasswordNeverShowsIt() = runBlocking {
        val message = failure(FakeHttp { throw ConnectException("connection refused") }, url = "http://user:hunter2@lidarr:8686/")
        assertTrue(message, "hunter2" !in message && "user" !in message && "lidarr:8686" in message)
    }

    @Test fun anEmptyAnswerToAPutIsSuccessAndACommandAnswerThatIsAListIsNot() = runBlocking {
        val put = FakeHttp { LidarrHttpResponse(202, "") }
        client(put).monitorAlbums(listOf(1, 2))
        assertEquals(listOf(1, 2), put.calls.single().json["albumIds"].arr.map { it.int })
        assertEquals(true, put.calls.single().json["monitored"].bool)
        assertEquals("a command is never posted for nothing", 0, FakeHttp { error("none") }.also { client(it).searchAlbums(emptyList()) }.calls.size)
        try {
            client(FakeHttp { ok("[]") }).searchAlbums(listOf(1))
            fail("a list is the commands' list: the POST became a GET")
        } catch (e: LidarrException) {
            assertTrue(e.message, "did not take the search" in e.message.orEmpty())
        }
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

    @Test fun theCheckSaysWhatNewArtistsWouldGet() = runBlocking {
        val check = client(lidarr()).check()
        assertEquals(LidarrCheck("2.1.0", "Any", "Standard", false, "/music"), check)
        val picked = client(lidarr(), quality = "lossless", metadata = "Albums and singles", root = "/other/").check()
        assertEquals(LidarrCheck("2.1.0", "Lossless", "Albums and singles", true, "/other"), picked)
    }

    @Test fun configuredProfilesAndFoldersAreFoundByNameOrIdAndMistakesListWhatExists() = runBlocking {
        val lidarr = lidarr().apply { catalog[artistMbid] = listOf("single") }
        LidarrSend.send(env(), listOf(want()), client(lidarr, quality = "9", metadata = "albums and SINGLES", root = "/other"), log = {}, lookup = find(group("single", "Single", "Song")))
        val posted = lidarr.posts().single().json
        assertEquals(9, posted["qualityProfileId"].int)
        assertEquals(7, posted["metadataProfileId"].int)
        assertEquals("/other", posted["rootFolderPath"].str)

        try {
            client(lidarr(), quality = "Lossles").check()
            fail("an unknown profile is an error")
        } catch (e: LidarrException) {
            assertTrue(e.message, "no quality profile \"Lossles\"" in e.message.orEmpty() && "Any, Lossless" in e.message.orEmpty())
        }
        try {
            client(lidarr(), root = "/nowhere").check()
            fail("an unknown folder is an error")
        } catch (e: LidarrException) {
            assertTrue(e.message, "/music, /other" in e.message.orEmpty())
        }
    }

    @Test fun theRootFoldersOwnDefaultsAreUsedWhenNothingIsConfigured() = runBlocking {
        val lidarr = lidarr().apply {
            rootFolders = """[{"path":"/music","defaultQualityProfileId":9,"defaultMetadataProfileId":7}]"""
            catalog[artistMbid] = listOf("single")
        }
        LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        val posted = lidarr.posts().single().json
        assertEquals(9, posted["qualityProfileId"].int)
        assertEquals(7, posted["metadataProfileId"].int)
    }

    @Test fun aLidarrWithoutAProfileOrFolderSaysSo() = runBlocking {
        val none = lidarr().apply { rootFolders = "[]" }
        try {
            client(none).check()
            fail("no root folder")
        } catch (e: LidarrException) {
            assertTrue(e.message, "no root folder" in e.message.orEmpty())
        }
        val noProfiles = lidarr().apply { qualityProfiles = "[]" }
        try {
            client(noProfiles).check()
            fail("no quality profile")
        } catch (e: LidarrException) {
            assertTrue(e.message, "no quality profile" in e.message.orEmpty())
        }
    }

    @Test fun theAddedArtistsIdIsRequired() = runBlocking {
        val lidarr = lidarr().apply {
            catalog[artistMbid] = listOf("single")
            intercept = { call -> if (call.method == "POST" && call.path == "/api/v1/artist") LidarrHttpResponse(201, "") else null }
        }
        val result = LidarrSend.send(env(), listOf(want()), client(lidarr), log = {}, lookup = find(group("single", "Single", "Song")))
        assertTrue(result.errors.any { "no artist id" in it.message })
        assertNotNull(result.songs.singleOrNull { it.status == LidarrSend.Status.FAILED })
        assertEquals(emptyList<Int>(), result.albumsMonitored)
        // The key never went into the log, whatever failed.
        assertFalse(result.errors.joinToString().contains(key))
    }
}
