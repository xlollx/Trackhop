package com.xlollx.songport.providers

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/**
 * Synology Audio Station against a stand-in DSM. The answers are written in the shape DSM's Web API
 * uses (`{"success":true,"data":..}` / `{"success":false,"error":{"code":..}}`) and Audio Station's
 * song and playlist objects as the open-source clients' listings show them; they were not recorded
 * from a real NAS.
 */
class SynologyProviderTest {
    private class Req(val method: String, val path: String, val params: Map<String, String>) {
        val api get() = params["api"]
        val m get() = params["method"]
    }

    private val requests = mutableListOf<Req>()
    private val ctx = TestEnv()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            fun parse(s: String) = s.split('&').filter { it.isNotEmpty() }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
            val body = ex.requestBody.readBytes().decodeToString()
            val req = Req(ex.requestMethod, ex.requestURI.path, parse(ex.requestURI.rawQuery ?: "") + parse(body))
            val out = synchronized(requests) { requests += req; answer(req) }.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}"

    @After fun stop() = server.stop(0)

    private fun ok(data: String) = """{"data":$data,"success":true}"""
    private fun fail(code: Int) = """{"error":{"code":$code},"success":false}"""

    private fun song(n: Int, title: String, artist: String, album: String, secs: Int, year: Int = 1997) =
        """{"id":"music_$n","path":"/music/$artist/$album/0$n $title.flac","title":"$title","type":"file","additional":{"song_audio":{"bitrate":905000,"channel":2,"duration":$secs,"filesize":15483921},"song_tag":{"album":"$album","album_artist":"$artist","artist":"$artist","comment":"","disc":1,"genre":"Alternative","track":$n,"year":$year}}}"""

    private val s1 = song(2, "Paranoid Android", "Radiohead", "OK Computer", 387)
    private val s2 = song(7, "Teardrop", "Massive Attack", "Mezzanine", 330, 1998)
    private val s3 = song(9, "Karma Police", "Radiohead", "OK Computer", 264)
    private val pid = "playlist_personal_normal/__SYNO_AUDIO_PLAYLIST__0123456789abcdef"

    private var stored = mutableListOf("music_2", "music_7")
    private var acceptWrites = true
    private val allSongs = mapOf("music_2" to s1, "music_7" to s2, "music_9" to s3)
    private var sid = "sid-one"
    private var expireOnce = false

    private fun signedIn(r: Req) = r.params["_sid"] == sid

    private var answer: (Req) -> String = { r ->
        when {
            r.api == "SYNO.API.Auth" -> if (r.params["account"] == "ada" && r.params["passwd"] == "pw") ok("""{"sid":"$sid"}""") else fail(400)
            expireOnce && (r.m == "list" || r.m == "getinfo") -> { expireOnce = false; sid = "sid-two"; fail(119) }
            !signedIn(r) -> fail(119)
            r.api == "SYNO.AudioStation.Playlist" && r.m == "list" -> ok("""{"offset":0,"total":3,"playlists":[
                {"id":"$pid","library":"personal","name":"Late night","path":"x","sharing_status":"none","type":"normal"},
                {"id":"playlist_shared_normal/__SYNO_AUDIO_PLAYLIST__aa","library":"shared","name":"Grace shared","type":"normal"},
                {"id":"playlist_personal_smart/__SYNO_AUDIO_PLAYLIST__bb","library":"personal","name":"Recent","type":"smart"}]}""")
            r.api == "SYNO.AudioStation.Playlist" && r.m == "getinfo" -> ok("""{"playlists":[{"id":"${r.params["id"]}","library":"personal","name":"Late night","type":"normal","additional":{"songs":[${stored.joinToString(",") { allSongs.getValue(it) }}]}}]}""")
            r.api == "SYNO.AudioStation.Playlist" && r.m == "create" -> ok("""{"id":"playlist_personal_normal/__SYNO_AUDIO_PLAYLIST__new"}""")
            r.api == "SYNO.AudioStation.Playlist" && r.m == "updatesongs" -> if (!acceptWrites) fail(101) else { stored = r.params.getValue("songs").split(',').filter { it.isNotEmpty() }.toMutableList(); ok("""{"additional":{"songs_count":${stored.size}}}""") }
            r.api == "SYNO.AudioStation.Playlist" && r.m == "delete" -> ok("{}")
            r.api == "SYNO.AudioStation.Search" && r.m == "list" -> ok("""{"albumTotal":0,"albums":[],"artistTotal":0,"artists":[],"songTotal":2,"songs":[$s3,$s1]}""")
            r.api == "SYNO.AudioStation.Song" && r.m == "getinfo" -> ok("""{"songs":[$s1]}""")
            else -> fail(103)
        }
    }

    private fun connected(): SynologyProvider = SynologyProvider().also { runBlocking { it.login(ctx, url, " ada ", "pw") } }

    @Test fun signsInWithAPostedPasswordAndTheAudioStationSession() = runBlocking {
        val p = SynologyProvider()
        p.login(ctx, url, " ada ", "pw")
        val login = requests.first()
        assertEquals("POST", login.method)
        assertEquals("/webapi/auth.cgi", login.path)
        assertEquals("AudioStation", login.params["session"])
        assertEquals("sid", login.params["format"])
        assertEquals("login", login.m)
        assertEquals("ada", login.params["account"])
        val t = ctx.tokens.get(p.id)!!
        assertEquals("sid-one", t.extra["sid"])
        assertEquals("ada", t.userName)
        // Then a probe that Audio Station is there, with the session id.
        assertEquals("/webapi/AudioStation/playlist.cgi", requests[1].path)
        assertEquals("sid-one", requests[1].params["_sid"])
    }

    @Test fun thePasswordNeverTravelsInTheAddress() = runBlocking {
        val seen = mutableListOf<String>()
        val inner = answer
        answer = { r -> inner(r) }
        connected()
        assertTrue(requests.none { it.method == "GET" && it.params.containsKey("passwd") })
        seen.clear()
    }

    @Test fun everySignInErrorSaysWhatToDo() = runBlocking {
        val expected = mapOf(400 to "synology_err_credentials", 401 to "synology_err_account", 402 to "synology_err_account",
            403 to "synology_err_otp", 404 to "synology_err_otp", 406 to "synology_err_otp", 405 to "synology_err_blocked", 407 to "synology_err_blocked")
        for ((code, key) in expected) {
            answer = { r -> if (r.api == "SYNO.API.Auth") fail(code) else fail(103) }
            val e = runCatching { SynologyProvider().login(ctx, url, "ada", "pw") }.exceptionOrNull() as? com.xlollx.songport.model.ProviderException
            assertEquals("code $code", key, e?.message)
            assertEquals(code, e?.code)
        }
        assertNull(ctx.tokens.get("synology"))
    }

    @Test fun aWrongPasswordIsRefusedAndNothingIsKept() = runBlocking {
        val e = runCatching { SynologyProvider().login(ctx, url, "ada", "nope") }.exceptionOrNull()
        assertEquals("synology_err_credentials", e?.message)
        assertNull(ctx.tokens.get("synology"))
    }

    @Test fun anAccountWithoutAudioStationIsToldSoAndNotKept() = runBlocking {
        answer = { r -> if (r.api == "SYNO.API.Auth") ok("""{"sid":"x"}""") else fail(102) }
        val e = runCatching { SynologyProvider().login(ctx, url, "ada", "pw") }.exceptionOrNull()
        assertEquals("synology_err_api", e?.message)
        assertNull(ctx.tokens.get("synology"))
    }

    @Test fun aMissingAudioStationPathIsTheSameMessage() = runBlocking {
        server.removeContext("/")
        server.createContext("/") { ex ->
            val code = if (ex.requestURI.path.endsWith("auth.cgi")) 200 else 404
            val b = (if (code == 200) ok("""{"sid":"x"}""") else "<html>Not found</html>").toByteArray()
            ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        val e = runCatching { SynologyProvider().login(ctx, url, "ada", "pw") }.exceptionOrNull()
        assertEquals("synology_err_api", e?.message)
    }

    @Test fun listsPlaylistsAndOnlyOwnNormalOnesAreWritable() = runBlocking {
        val list = connected().playlists(ctx)
        assertEquals(listOf("Late night", "Grace shared", "Recent"), list.map { it.name })
        assertEquals(listOf(true, false, false), list.map { it.ownedByMe })
        assertEquals(pid, list.first().id)
        val req = requests.last()
        assertEquals("3", req.params["version"]); assertEquals("all", req.params["library"])
    }

    @Test fun readsTheSongsOfAPlaylistWithTagsDurationAndPath() = runBlocking {
        val tracks = connected().tracks(ctx, pid)
        assertEquals(listOf("music_2", "music_7"), tracks.map { it.id })
        val t = tracks.first()
        assertEquals("Paranoid Android", t.title)
        assertEquals(listOf("Radiohead"), t.artists)
        assertEquals("OK Computer", t.album)
        assertEquals(387_000L, t.durationMs)
        assertEquals(1997, t.year)
        assertEquals("/music/Radiohead/OK Computer/02 Paranoid Android.flac", t.path)
        assertEquals("0", t.itemId); assertEquals("1", tracks[1].itemId)
        assertEquals(pid, requests.last().params["id"])
    }

    @Test fun aSongWithoutTagsStillHasATitleAndNoArtist() {
        val t = SynologyProvider().toTrack(com.xlollx.songport.net.parseJson("""{"id":"music_5","title":"Untitled","path":"/music/x.mp3"}"""))!!
        assertEquals("Untitled", t.title); assertTrue(t.artists.isEmpty()); assertEquals(0L, t.durationMs)
        assertNull(SynologyProvider().toTrack(com.xlollx.songport.net.parseJson("""{"title":"no id"}""")))
    }

    @Test fun searchesByKeywordAndKeepsTheRightArtistFirst() = runBlocking {
        val found = connected().search(ctx, Track(id = "x", title = "Paranoid Android", artists = listOf("Radiohead")))
        assertTrue(found.map { it.id }.containsAll(listOf("music_2", "music_9")))
        val req = requests.first { it.api == "SYNO.AudioStation.Search" }
        assertEquals("list", req.m); assertEquals("1", req.params["version"])
        assertTrue(req.params.getValue("keyword").contains("paranoid", ignoreCase = true))
        assertEquals("/webapi/AudioStation/search.cgi", req.path)
    }

    @Test fun createsAPersonalPlaylist() = runBlocking {
        val made = connected().createPlaylist(ctx, "Road trip", "")
        assertEquals("playlist_personal_normal/__SYNO_AUDIO_PLAYLIST__new", made.id)
        val req = requests.last()
        assertEquals("POST", req.method); assertEquals("create", req.m)
        assertEquals("personal", req.params["library"]); assertEquals("Road trip", req.params["name"])
    }

    @Test fun addingSongsWritesTheWholeListAndReadsItBack() = runBlocking {
        connected().addTracks(ctx, pid, listOf(Track(id = "music_9", title = "Karma Police")))
        assertEquals(listOf("music_2", "music_7", "music_9"), stored)
        val w = requests.first { it.m == "updatesongs" }
        assertEquals("POST", w.method)
        assertEquals("music_2,music_7,music_9", w.params["songs"])
        assertEquals(pid, w.params["id"])
        assertEquals("getinfo", requests.last().m)
    }

    @Test fun readingAPlaylistAsksForTheWholeListWithExplicitPaging() = runBlocking {
        val p = connected()
        p.tracks(ctx, pid)
        val g = requests.last { it.m == "getinfo" }
        assertEquals("0", g.params["offset"])
        assertEquals("100000", g.params["limit"])
    }

    @Test fun removingSongsByPositionLeavesTheOthers() = runBlocking {
        val p = connected()
        val list = p.tracks(ctx, pid)
        p.removeTracks(ctx, pid, listOf(list[0]))
        assertEquals(listOf("music_7"), stored)
    }

    /** The whole list is written back with every song added or taken out: half a listing, once, lost the other half. */
    @Test fun aListingGivenInPartOnceTakesNoSongAway() = runBlocking {
        val p = connected()
        val inner = answer
        var short = 0
        answer = { r -> if (r.m == "getinfo" && short-- > 0) ok("""{"playlists":[{"id":"$pid","additional":{"songs":[$s1]}}]}""") else inner(r) }
        short = 1
        p.addTracks(ctx, pid, listOf(Track(id = "music_9", title = "Karma Police")))
        assertEquals(listOf("music_2", "music_7", "music_9"), stored)
        short = 1
        p.removeTracks(ctx, pid, listOf(Track(id = "music_2", title = "Paranoid Android")))
        assertEquals(listOf("music_7", "music_9"), stored)
    }

    /** Never the same twice: nothing is written, and it is said. */
    @Test fun aListingThatNeverSettlesIsNotWritten() = runBlocking {
        val p = connected()
        val inner = answer
        var n = 0
        val before = com.xlollx.songport.sync.shrinkRereadMs
        com.xlollx.songport.sync.shrinkRereadMs = 0
        try {
            answer = { r -> if (r.m == "getinfo") ok("""{"playlists":[{"id":"$pid","additional":{"songs":[${if (n++ % 2 == 0) s1 else "$s1,$s2"}]}}]}""") else inner(r) }
            val e = runCatching { p.addTracks(ctx, pid, listOf(Track(id = "music_9", title = "k"))) }.exceptionOrNull()
            assertEquals("error_list_not_whole(Synology Audio Station)", e?.message)
            assertTrue(requests.none { it.m == "updatesongs" })
        } finally { com.xlollx.songport.sync.shrinkRereadMs = before }
    }

    @Test fun replacingAndReorderingWriteTheGivenOrder() = runBlocking {
        val p = connected()
        val a = Track(id = "music_9", title = "a"); val b = Track(id = "music_2", title = "b")
        assertTrue(p.replaceTracks(ctx, pid, listOf(a, b)))
        assertEquals(listOf("music_9", "music_2"), stored)
        p.reorderTracks(ctx, pid, emptyList(), listOf(b, a))
        assertEquals(listOf("music_2", "music_9"), stored)
        assertFalse(p.replaceTracks(ctx, MusicProvider.LIKED_ID, listOf(a)))
    }

    @Test fun aWriteTheNasRefusesIsSaidPlainlyAndLeavesThePlaylist() = runBlocking {
        val p = connected()
        acceptWrites = false
        val e = runCatching { p.addTracks(ctx, pid, listOf(Track(id = "music_9", title = "k"))) }.exceptionOrNull()
        assertEquals("synology_write_failed", e?.message)
        assertEquals(listOf("music_2", "music_7"), stored)
    }

    @Test fun aWriteThatAnswersOkButDoesNotTakeIsCaughtByTheReadBack() = runBlocking {
        val p = connected()
        val inner = answer
        answer = { r -> if (r.m == "updatesongs") ok("{}") else inner(r) }
        val e = runCatching { p.addTracks(ctx, pid, listOf(Track(id = "music_9", title = "k"))) }.exceptionOrNull()
        assertEquals("synology_write_failed", e?.message)
    }

    @Test fun anEndedSessionIsRenewedOnceWithTheKeptPassword() = runBlocking {
        val p = connected()
        expireOnce = true
        val list = p.playlists(ctx)
        assertEquals(3, list.size)
        assertEquals("sid-two", ctx.tokens.get(p.id)!!.extra["sid"])
        assertEquals(2, requests.count { it.api == "SYNO.API.Auth" })
    }

    @Test fun aSessionThatStaysRefusedGivesUpAfterOneRenewal() = runBlocking {
        val p = connected()
        for (code in listOf(105, 106, 107, 119)) {
            requests.clear()
            val inner = answer
            answer = { r -> if (r.api == "SYNO.AudioStation.Playlist") fail(code) else inner(r) }
            val e = runCatching { p.playlists(ctx) }.exceptionOrNull() as? com.xlollx.songport.model.ProviderException
            assertEquals("code $code", "synology_err_session", e?.message)
            assertEquals(2, requests.count { it.api == "SYNO.AudioStation.Playlist" })
            answer = inner
        }
    }

    @Test fun deletesAPlaylist() = runBlocking {
        connected().deletePlaylist(ctx, pid)
        val req = requests.last()
        assertEquals("delete", req.m); assertEquals(pid, req.params["id"])
    }

    @Test fun readsASongById() = runBlocking {
        assertEquals("Paranoid Android", connected().track(ctx, "music_2")?.title)
    }

    @Test fun isMarkedExperimentalAndMatchesByPath() {
        val p = SynologyProvider()
        assertTrue(p.experimental); assertTrue(p.matchesByPath)
        assertEquals(ServiceCatalog.Category.SERVER, p.category)
        assertEquals("login_hint_synology", p.loginForm.hintName)
        assertFalse(SubsonicProvider().experimental)
    }
}
