package com.xlollx.songport.providers

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Base64

/**
 * Kodi against a stand-in: a local HTTP server answering /jsonrpc as Kodi's JSON-RPC API documents
 * (Files.GetDirectory, AudioLibrary.GetSongs / SetSongDetails, JSONRPC.Version), with HTTP Basic
 * credentials when set. A playlist made here goes to a folder as an .m3u (Kodi has no call for it).
 */
class KodiProviderTest {
    private class Song(val id: Int, val title: String, val artist: String, val album: String, val secs: Int, val file: String, var rating: Int = 0) {
        fun json() = """{"songid":$id,"id":$id,"type":"song","label":"$title","title":"$title","artist":["$artist"],"album":"$album","duration":$secs,"file":"$file","year":2000,"userrating":$rating}"""
    }

    private val library = listOf(
        Song(1, "Battery", "Metallica", "Master of Puppets", 312, "/music/Metallica/Battery.flac", rating = 10),
        Song(2, "Home", "Måneskin", "Rush!", 180, "/music/Maneskin/Home.flac", rating = 8),
        Song(3, "Home", "Beyoncé", "Renaissance", 201, "/music/Beyonce/Home.flac", rating = 6),
        Song(4, "One", "Metallica", "...And Justice for All", 446, "smb://nas/music/Metallica/One.flac"),
    )
    private val calls = mutableListOf<Pair<String, JsonElement?>>()
    var needUser: String? = null
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/jsonrpc") { ex ->
            val req = parseJson(ex.requestBody.readBytes().toString(Charsets.UTF_8))
            assertEquals("2.0", req["jsonrpc"].str)
            val auth = ex.requestHeaders.getFirst("Authorization")
            val (code, text) = if (needUser != null && auth != "Basic " + Base64.getEncoder().encodeToString("$needUser:secret".toByteArray())) 401 to ""
            else {
                val m = req["method"].str ?: ""
                synchronized(calls) { calls += m to req["params"] }
                val result = answer(m, req["params"])
                200 to if (result == null) """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"Method not found."}}""" else """{"jsonrpc":"2.0","id":1,"result":$result}"""
            }
            val bytes = text.toByteArray()
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
        }
        createContext("/") { ex -> ex.sendResponseHeaders(404, -1); ex.close() }
        start()
    }
    private val url = "127.0.0.1:${server.address.port}"
    private val ctx = ContractEnv().apply { kodiFiles = mutableMapOf() }
    private val p = KodiProvider()

    @After fun stop() = server.stop(0)

    private fun matches(s: Song, f: JsonElement?): Boolean {
        if (f == null) return true
        f["and"].arr.takeIf { it.isNotEmpty() }?.let { rules -> return rules.all { matches(s, it) } }
        val v = f["value"].str ?: return true
        return when (f["field"].str) {
            "title" -> v.lowercase() in s.title.lowercase()
            "artist" -> v.lowercase() in s.artist.lowercase()
            "userrating" -> s.rating > v.toInt()
            else -> false
        }
    }

    private fun answer(m: String, params: JsonElement?): String? = when (m) {
        "JSONRPC.Version" -> """{"version":{"major":13,"minor":5,"patch":0}}"""
        "Files.GetDirectory" -> when (params["directory"].str) {
            "special://musicplaylists/" -> """{"files":[
                {"file":"special://musicplaylists/Road trip.m3u","filetype":"file","label":"Road trip","type":"unknown"},
                {"file":"special://musicplaylists/Rated.xsp","filetype":"file","label":"Rated","type":"unknown"},
                {"file":"special://musicplaylists/Old/","filetype":"directory","label":"Old","type":"unknown"},
                {"file":"special://musicplaylists/notes.txt","filetype":"file","label":"notes.txt","type":"unknown"}],
                "limits":{"start":0,"end":4,"total":4}}"""
            "special://musicplaylists/Road trip.m3u" -> """{"files":[${library[0].json()},${library[3].json()},
                {"file":"http://radio.example/stream","filetype":"file","label":"Radio","type":"unknown"}],"limits":{"start":0,"end":3,"total":3}}"""
            else -> null
        }
        "AudioLibrary.GetSongs" -> {
            val found = library.filter { matches(it, params["filter"]) }
            val start = params["limits"]["start"].int ?: 0
            val end = params["limits"]["end"].int ?: found.size
            val page = found.drop(start).take(end - start)
            """{"songs":[${page.joinToString(",") { it.json() }}],"limits":{"start":$start,"end":${start + page.size},"total":${found.size}}}"""
        }
        "AudioLibrary.SetSongDetails" -> {
            library.first { it.id == params["songid"].int }.rating = params["userrating"].int!!
            "\"OK\""
        }
        else -> null
    }

    @Test fun connectsWithTheAddressAndAnOptionalLogin() = runBlocking {
        needUser = "kodi"
        assertEquals("error_kodi_password", runCatching { p.login(ctx, url, "", "") }.exceptionOrNull()?.message)
        assertNull(ctx.tokens.get(p.id))
        p.login(ctx, "http://$url/jsonrpc", "kodi", "secret")
        assertTrue(p.isConnected(ctx))
        assertEquals("http://$url", ctx.tokens.get(p.id)?.extra?.get("url"))
        assertEquals("kodi", p.loginForm.let { "kodi" })
        assertTrue(p.loginForm.needsUrl && p.loginForm.userOptional && p.loginForm.secretOptional)
    }

    @Test fun anAddressThatIsNotKodiIsRefused() = runBlocking {
        val e = runCatching { p.login(ctx, "$url/elsewhere", "", "") }.exceptionOrNull()
        assertEquals("error_kodi_not_found", e?.message)
        assertEquals("error_not_connected(Kodi)", runCatching { p.playlists(ctx) }.exceptionOrNull()?.message)
    }

    @Test fun listsTheSavedPlaylistsAndReadsOne() = runBlocking {
        p.login(ctx, url, "", "")
        assertEquals(listOf("special://musicplaylists/Road trip.m3u" to "Road trip", "special://musicplaylists/Rated.xsp" to "Rated"), p.playlists(ctx).map { it.id to it.name })
        val tracks = p.tracks(ctx, "special://musicplaylists/Road trip.m3u")
        assertEquals(listOf("1", "4", "http://radio.example/stream"), tracks.map { it.id })
        val battery = tracks[0]
        assertEquals("Battery", battery.title)
        assertEquals(listOf("Metallica"), battery.artists)
        assertEquals("Master of Puppets", battery.album)
        assertEquals(312_000L, battery.durationMs)
        assertEquals("/music/Metallica/Battery.flac", battery.uri)
        assertEquals(listOf("0", "1", "2"), tracks.map { it.itemId })
        assertEquals("Radio", tracks[2].title)
    }

    @Test fun likedSongsAreTheOnesRatedEightOrMoreAndLikingSetsTen() = runBlocking {
        p.login(ctx, url, "", "")
        assertEquals(listOf("1", "2"), p.tracks(ctx, MusicProvider.LIKED_ID).map { it.id })
        p.addTracks(ctx, MusicProvider.LIKED_ID, listOf(Track(id = "4", title = "One"), Track(id = "/not/in/library.mp3", title = "X")))
        assertEquals(10, library[3].rating)
        assertEquals(listOf("1", "2", "4"), p.tracks(ctx, MusicProvider.LIKED_ID).map { it.id })
        p.removeTracks(ctx, MusicProvider.LIKED_ID, listOf(Track(id = "1", title = "Battery")))
        assertEquals(0, library[0].rating)
        // A song not in the library has no rating to set: nothing was asked for it.
        assertEquals(2, calls.count { it.first == "AudioLibrary.SetSongDetails" })
        assertTrue(p.supportsLikedSongs && p.supportsLikedTarget)
    }

    @Test fun searchesTitleAndArtistThenTheTitleAlone() = runBlocking {
        p.login(ctx, url, "", "")
        assertEquals(listOf("3"), p.search(ctx, Track(id = "q", title = "Home", artists = listOf("Beyoncé"))).map { it.id })
        calls.clear()
        val found = p.search(ctx, Track(id = "q", title = "Home (Remastered 2011)", artists = listOf("Beyonce")))
        assertEquals(listOf("3", "2"), found.map { it.id })
        assertEquals("/music/Beyonce/Home.flac", found[0].uri)
        assertEquals(emptyList<Track>(), p.search(ctx, Track(id = "q", title = "Nothing Like This", artists = listOf("Nobody"))))
        assertEquals(emptyList<Track>(), p.search(ctx, Track(id = "q", title = "Rush!", kind = Track.KIND_ALBUM)))
    }

    @Test fun aPlaylistMadeHereIsAnM3uInTheFolderAndKodisOwnAreNeverChanged() = runBlocking {
        p.login(ctx, url, "", "")
        val files = ctx.kodiFiles!!
        val made = p.createPlaylist(ctx, "Thrash", "")
        assertEquals("out:Thrash", made.id)
        p.addTracks(ctx, made.id, listOf(
            Track(id = "1", title = "Battery", artists = listOf("Metallica"), durationMs = 312_000, uri = library[0].file),
            Track(id = "4", title = "One", artists = listOf("Metallica"), durationMs = 446_000, uri = library[3].file),
            Track(id = "x", title = "No file"),
        ))
        assertEquals(
            "#EXTM3U\n#EXTINF:312,Metallica - Battery\n/music/Metallica/Battery.flac\n#EXTINF:446,Metallica - One\nsmb://nas/music/Metallica/One.flac\n",
            files.getValue("Thrash.m3u").toString(Charsets.UTF_8),
        )
        assertEquals(listOf("1", "4"), p.tracks(ctx, made.id).map { it.id })
        // Added again: once. Removed: the file is written again without it.
        p.addTracks(ctx, made.id, listOf(Track(id = "1", title = "Battery", uri = library[0].file)))
        p.removeTracks(ctx, made.id, listOf(Track(id = "1", title = "Battery")))
        assertEquals("#EXTM3U\n#EXTINF:446,Metallica - One\nsmb://nas/music/Metallica/One.flac\n", files.getValue("Thrash.m3u").toString(Charsets.UTF_8))
        assertTrue(p.playlists(ctx).any { it.id == made.id })
        // A name Kodi already has, with or without the extension's case: never made over it.
        assertEquals("error_server_name_taken(road TRIP)", runCatching { p.createPlaylist(ctx, "road TRIP", "") }.exceptionOrNull()?.message)
        assertEquals("error_kodi_playlist_read_only", runCatching { p.addTracks(ctx, "special://musicplaylists/Road trip.m3u", listOf(Track(id = "2", title = "Home", uri = "x"))) }.exceptionOrNull()?.message)
        assertEquals(1, files.size)
    }

    @Test fun withoutAFolderAPlaylistIsNotMadeAndSaysSo() = runBlocking {
        val bare = ContractEnv()
        p.login(bare, url, "", "")
        assertEquals("kodi_folder_missing", runCatching { p.createPlaylist(bare, "Thrash", "") }.exceptionOrNull()?.message)
    }

    @Test fun declaresWhatItCanDo() {
        assertTrue(p.beta && p.canWrite && p.canCreatePlaylists && p.canRemoveTracks)
        assertFalse(p.canRenamePlaylists || p.canDeletePlaylists)
        assertEquals(ServiceCatalog.Category.SERVER, p.category)
        assertTrue(Providers.engineFactories().any { it.service == "kodi" })
    }
}
