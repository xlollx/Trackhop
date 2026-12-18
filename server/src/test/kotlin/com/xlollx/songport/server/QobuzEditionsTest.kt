package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Track
import com.xlollx.songport.ytmbridge.BridgeNet
import com.xlollx.songport.ytmbridge.QobuzWebClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

/**
 * Qobuz, 18/12/2026: a refused track's album looked for under other editions, as the connector reads
 * them: the albums of a catalog/search and of the refused track's artist (artist/get), the track's
 * own edition left out, each picked one read with album/get. Every request goes to a local stub
 * through the client's own hook, never to Qobuz; the answers are made up in the shape the player's
 * other answers have (the `albums` of catalog/search and artist/get were not recorded).
 */
class QobuzEditionsTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var stub: HttpServer
    private val seen: MutableList<Pair<String, Map<String, String>>> = Collections.synchronizedList(ArrayList())
    @Volatile private var searchAlbums = true
    private lateinit var env: ServerEnv
    private lateinit var qobuz: QobuzWebServerProvider
    private val token = "tok" + "a1B2".repeat(12)

    private fun album(id: String, title: String, artist: String, streamable: Boolean = true) =
        """{"id":"$id","title":"$title","artist":{"id":55,"name":"$artist"},"streamable":$streamable,"release_date_original":"2022-10-21","tracks_count":11}"""

    private fun answer(path: String, q: Map<String, String>): Pair<Int, String> = when {
        path.endsWith("/playlist/getUserPlaylists") -> 200 to """{"user":{"id":"7"},"playlists":{"offset":0,"limit":50,"total":0,"items":[]}}"""
        path.endsWith("/track/get") -> 200 to """{"id":${q["track_id"]},"title":"deep fake","streamable":false,"displayable":true,"performer":{"id":55,"name":"Architects"},"album":{"id":"old7","title":"$ALBUM","artist":{"id":55,"name":"Architects"}}}"""
        path.endsWith("/catalog/search") -> 200 to (if (searchAlbums) """{"tracks":{"items":[]},"albums":{"items":[${album("old7", ALBUM, "Architects", false)},${album("pputstjog9uh3", ALBUM, "Architects")},${album("kar1", ALBUM, "Karaoke Band")}]}}""" else """{"tracks":{"items":[]}}""")
        path.endsWith("/artist/get") -> 200 to """{"id":55,"name":"Architects","albums":{"items":[${album("old7", ALBUM, "Architects", false)},${album("pputstjog9uh3", ALBUM, "Architects")},${album("ftt", "For Those That Wish to Exist", "Architects")}]}}"""
        path.endsWith("/album/get") && q["album_id"] == "pputstjog9uh3" -> 200 to """{"id":"pputstjog9uh3","title":"$ALBUM","artist":{"name":"Architects"},"release_date_original":"2022-10-21","tracks":{"items":[
            {"id":463992554,"title":"deep fake","duration":213,"streamable":true,"performer":{"name":"Architects"}},
            {"id":463992555,"title":"tear gas","duration":257,"streamable":true,"performer":{"name":"Architects"}}]}}"""
        else -> 404 to """{"status":"error","code":404,"message":"not stubbed"}"""
    }

    @Before fun start() {
        Log.reset()
        stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        stub.createContext("/") { ex ->
            val q = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }
                .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            seen += ex.requestURI.path to q
            val (code, body) = answer(ex.requestURI.path, q)
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        stub.start()
        val port = stub.address.port
        BridgeNet.interceptor = Interceptor { chain ->
            val u = chain.request().url
            chain.proceed(chain.request().newBuilder().url(u.newBuilder().scheme("http").host("127.0.0.1").port(port).build()).build())
        }
        QobuzWebClient.gapMs = 0
        env = ServerEnv(tmp.root, Strings.load(null), "http://localhost:8080")
        qobuz = QobuzWebServerProvider()
        runBlocking { qobuz.connect(env, token, null) }
        seen.clear()
    }

    @After fun stop() {
        QobuzWebClient.gapMs = 400
        BridgeNet.interceptor = null
        stub.stop(0)
    }

    private val source = Track(id = "s1", title = "deep fake", artists = listOf("Architects"), album = ALBUM, durationMs = 213_000)

    @Test fun theEditionPlayedIsReadAndTheRefusedOneLeftOut() {
        val found = runBlocking { qobuz.otherEditions(env, source, "111") }
        assertEquals(listOf("463992554", "463992555"), found.songs.map { it.id })
        assertTrue(found.songs.all { it.album == ALBUM && it.available == true })
        assertTrue(found.said, "refused track on album old7, artist 55" in found.said && "search: 3 albums" in found.said && "artist's albums: 3 albums" in found.said)
        val albumsRead = seen.filter { it.first.endsWith("/album/get") }.map { it.second["album_id"] }
        assertEquals(listOf("pputstjog9uh3"), albumsRead)
        assertEquals("architects $ALBUM", seen.first { it.first.endsWith("/catalog/search") }.second["query"])
        assertEquals("55", seen.first { it.first.endsWith("/artist/get") }.second["artist_id"])
    }

    @Test fun theArtistsAlbumsFindItWhereTheSearchListsNone() {
        searchAlbums = false
        val found = runBlocking { qobuz.otherEditions(env, source, "111") }
        assertEquals(listOf("463992554", "463992555"), found.songs.map { it.id })
    }

    @Test fun anAlbumsLinkListsItsTracks() {
        assertEquals("pputstjog9uh3", qobuz.albumLink("https://open.qobuz.com/album/pputstjog9uh3"))
        assertEquals(2, runBlocking { qobuz.albumTracks(env, "pputstjog9uh3") }.size)
    }

    companion object { const val ALBUM = "the classic symptoms of a broken spirit" }
}
