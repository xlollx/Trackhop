package com.xlollx.songport.providers

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * Funkwhale on the Subsonic connector, against a stand-in pod that answers as Funkwhale's source does
 * (api/funkwhale_api/subsonic: views.py, renderers.py, serializers.py, authentication.py): every answer
 * names `type: funkwhale`, ids are numbers, `public` is the string "false", `star` and `updatePlaylist`
 * read the last value of a repeated parameter, a playlist with no song is "not found" (70), and
 * `createPlaylist` with a `playlistId` only adds.
 */
class FunkwhaleProviderTest {
    private class Req(val path: String, val query: Map<String, List<String>>)

    private val requests = mutableListOf<Req>()
    private val user = "ada"
    private val subsonicPassword = "k3Qd9xT0pLw2"
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val q = (ex.requestURI.rawQuery ?: "").split('&').filter { it.isNotEmpty() }.map { kv ->
                URLDecoder.decode(kv.substringBefore('='), "UTF-8") to URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
            }.groupBy({ it.first }, { it.second })
            val req = Req(ex.requestURI.path, q)
            val (code, body) = synchronized(requests) { requests += req; answer(req) }
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"
    private val ctx = TestEnv()

    @After fun stop() = server.stop(0)

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The envelope Funkwhale's renderer builds around every payload. */
    private fun ok(extra: String = "") = """{"subsonic-response":{"funkwhaleVersion":"2.0.18","openSubsonic":true,"serverVersion":"2.0.18","status":"ok","type":"funkwhale","version":"1.16.0"$extra}}"""
    private fun failed(code: Int, message: String) = """{"subsonic-response":{"funkwhaleVersion":"2.0.18","openSubsonic":true,"serverVersion":"2.0.18","status":"failed","type":"funkwhale","version":"1.16.0","error":{"code":$code,"message":"$message"}}}"""

    private val song1 = """{"id":4411,"parent":981,"isDir":false,"title":"Teardrop","album":"Mezzanine","artist":"Massive Attack","track":3,"year":1998,"duration":330,"created":"2026-03-02T18:25:09Z","albumId":981,"artistId":77,"type":"music","isVideo":false,"suffix":"mp3","contentType":"audio/mpeg"}"""
    private val song2 = """{"id":4412,"parent":982,"isDir":false,"title":"Karma Police","album":"OK Computer","artist":"Radiohead","track":6,"year":1997,"duration":264,"created":"2026-03-02T18:26:00Z","albumId":982,"artistId":78,"type":"music","isVideo":false}"""
    private val playlists = ""","playlists":{"playlist":[
        {"id":12,"name":"Late night","owner":"$user","public":"false","songCount":2,"duration":0,"created":"2026-04-11T21:03:10Z"},
        {"id":13,"name":"Shared by Grace","owner":"grace","public":"false","songCount":9,"duration":0,"created":"2026-05-01T08:00:00Z"}]}"""

    /** Funkwhale's token sign-in: the username and md5(Subsonic password + salt). */
    private fun signedIn(r: Req): Boolean {
        val salt = r.query["s"]?.single() ?: return false
        return r.query["u"]?.single() == user && r.query["t"]?.single() == md5(subsonicPassword + salt)
    }

    private var playlistEntries = "$song1,$song2"
    private var playlistCount = 2
    private var answer: (Req) -> Pair<Int, String> = { r ->
        200 to when {
            // Authentication runs on every call that carries a user, ping included.
            r.query["u"] != null && !signedIn(r) -> failed(40, "Wrong username or password.")
            r.path.endsWith("/getPlaylists") -> ok(playlists)
            r.path.endsWith("/getPlaylist") -> when (r.query["id"]?.single()) {
                "99" -> failed(70, "Playlist not found")
                else -> ok(""","playlist":{"id":${r.query["id"]?.single()},"name":"Late night","owner":"$user","public":"false","songCount":$playlistCount,"duration":0,"created":"2026-04-11T21:03:10Z","entry":[$playlistEntries]}""")
            }
            r.path.endsWith("/createPlaylist") -> ok(""","playlist":{"id":31,"name":"${r.query["name"]?.single()}","owner":"$user","public":"false","songCount":0,"duration":0,"created":"2026-11-17T10:00:00Z","entry":[]}""")
            r.path.endsWith("/getStarred2") -> ok(""","starred2":{"song":[$song1]}""")
            else -> ok()
        }
    }

    @Test fun signsInWithTheSubsonicPasswordAndKnowsThePod() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, " $user ", " $subsonicPassword\n")
        val t = ctx.tokens.get(p.id)!!
        assertEquals(user, t.userName)
        // The kind comes from the answer itself: ping names it, nothing else is asked.
        assertEquals("funkwhale", t.extra[SubsonicProvider.TYPE])
        val ping = requests.single()
        assertTrue(ping.path.endsWith("/rest/ping"))
        assertNull(ping.query["p"]); assertNull(ping.query["apiKey"])
        assertFalse(ping.query.values.flatten().any { it == subsonicPassword })
    }

    @Test fun theAccountPasswordInPlaceOfTheSubsonicPasswordIsExplained() = runBlocking {
        val e = runCatching { FunkwhaleProvider().login(ctx, url, user, "my-account-password") }.exceptionOrNull()
        assertEquals("funkwhale_signin_refused", e?.message)
        assertNull(ctx.tokens.get(FunkwhaleProvider().id))
    }

    @Test fun aPodWithTheSubsonicApiOffIsSaidSo() = runBlocking {
        answer = { 405 to "{}" }
        val e = runCatching { FunkwhaleProvider().login(ctx, url, user, subsonicPassword) }.exceptionOrNull()
        assertEquals("funkwhale_subsonic_off", e?.message)
    }

    @Test fun readsPlaylistsAndTheirSongs() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        val lists = p.playlists(ctx)
        assertEquals(listOf("Late night", "Shared by Grace"), lists.map { it.name })
        assertEquals(listOf("12", "13"), lists.map { it.id })
        assertEquals(listOf(true, false), lists.map { it.ownedByMe })
        assertEquals(listOf(2, 9), lists.map { it.trackCount })
        val tracks = p.tracks(ctx, "12")
        assertEquals(listOf("Teardrop", "Karma Police"), tracks.map { it.title })
        assertEquals(listOf("4411", "4412"), tracks.map { it.id })
        assertEquals(listOf("Massive Attack"), tracks[0].artists)
        assertEquals(330_000L, tracks[0].durationMs)
        assertEquals(listOf("0", "1"), tracks.map { it.itemId })
        assertEquals(listOf("Teardrop"), p.tracks(ctx, MusicProvider.LIKED_ID).map { it.title })
    }

    @Test fun aPlaylistWithNoSongReadsAsEmpty() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        // The pod answers "not found" (70) for a playlist with no song, as one just created is.
        assertEquals(emptyList<Track>(), p.tracks(ctx, "99"))
    }

    @Test fun writesPlaylistsAndRemovesOneSongAtATimeFromTheEnd() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        val made = p.createPlaylist(ctx, "From Spotify", "")
        assertEquals("31", made.id)
        p.addTracks(ctx, made.id, listOf(Track(id = "4411", title = "A"), Track(id = "4412", title = "B")))
        assertEquals(listOf("4411", "4412"), requests.single { it.path.endsWith("/updatePlaylist") }.query["songIdToAdd"])
        requests.clear()
        // The pod reads only the last songIndexToRemove of a call: one call each, the highest position first.
        p.removeTracks(ctx, "12", listOf(Track(id = "4411", title = "A", itemId = "0"), Track(id = "4412", title = "B", itemId = "1")))
        val updates = requests.filter { it.path.endsWith("/updatePlaylist") }
        assertEquals(listOf(listOf("1"), listOf("0")), updates.map { it.query["songIndexToRemove"] })
        assertTrue(updates.all { it.query["playlistId"] == listOf("12") })
        p.renamePlaylist(ctx, "12", "Renamed")
        p.deletePlaylist(ctx, "12")
        assertEquals(listOf("12"), requests.single { it.path.endsWith("/deletePlaylist") }.query["id"])
    }

    @Test fun refusesToRemoveByPositionWhenTheListIsMissingSongs() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        // Three songs in the playlist, two listed (one has no file): the positions are not the pod's own.
        playlistCount = 3
        requests.clear()
        val e = runCatching { p.removeTracks(ctx, "12", listOf(Track(id = "4412", title = "B", itemId = "1"))) }.exceptionOrNull()
        assertEquals("funkwhale_positions_unsure", e?.message)
        assertTrue(requests.none { it.path.endsWith("/updatePlaylist") })
    }

    @Test fun likesAreStarredOneTrackAtATime() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        requests.clear()
        p.addTracks(ctx, MusicProvider.LIKED_ID, listOf(Track(id = "4411", title = "A"), Track(id = "4412", title = "B")))
        p.removeTracks(ctx, MusicProvider.LIKED_ID, listOf(Track(id = "4411", title = "A")))
        assertEquals(listOf(listOf("4411"), listOf("4412")), requests.filter { it.path.endsWith("/star") }.map { it.query["id"] })
        assertEquals(listOf(listOf("4411")), requests.filter { it.path.endsWith("/unstar") }.map { it.query["id"] })
    }

    @Test fun whatFunkwhaleDoesNotOffer() = runBlocking {
        val p = FunkwhaleProvider()
        p.login(ctx, url, user, subsonicPassword)
        requests.clear()
        // createPlaylist with an id adds songs: a whole-list rewrite (and so a reorder) is not offered.
        assertFalse(p.replaceTracks(ctx, "12", listOf(Track(id = "4411", title = "A"))))
        assertFalse(p.canReorder)
        assertFalse(p.canSetVisibility)
        assertTrue(runCatching { p.setPlaylistVisibility(ctx, "12", true) }.isFailure)
        assertFalse(p.supportsAlbums); assertFalse(p.supportsArtists)
        assertNull(RatingWriter.of(p))
        assertEquals(LyricsSupport.NONE, p.lyricsSupport)
        assertTrue(p.topPlays(ctx).plays.isEmpty())
        assertNull(p.lastScan(ctx))
        assertTrue(requests.isEmpty())
        assertEquals("login_hint_funkwhale", p.loginForm.hintName)
    }

    @Test fun isItsOwnEntryOfTheUsersOwnServers() {
        assertEquals("funkwhale", FunkwhaleProvider().serviceId)
        assertEquals("funkwhale@2", FunkwhaleProvider("2").id)
        assertEquals("Funkwhale", FunkwhaleProvider().displayName)
        assertTrue(Wanted.isServer("funkwhale"))
        assertEquals("https://pod.example.com", PlaylistLinks.webUrl("funkwhale", "12", base = "https://pod.example.com/"))
        assertTrue(Providers.engineFactories().any { it.service == "funkwhale" })
        assertEquals(ServiceCatalog.Category.SERVER, FunkwhaleProvider().category)
    }
}
