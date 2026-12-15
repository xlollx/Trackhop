package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.ytmbridge.BridgeNet
import com.xlollx.songport.ytmbridge.QobuzWebClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections

/**
 * Qobuz's favourite tracks (Liked songs) as a two-way pair counts them: `tracks.total` beside the
 * items of favorite/getUserFavorites. The listing must make that total, the entries the connector
 * leaves out on purpose (no id, no title) counted with it, or the pair removes nothing on that run.
 * A favourite gone from the list is looked up by id (track/get): still streamed, it was unliked, and
 * any number go; no longer streamed or found, it is no unlike; no word on it, not confirmed (at
 * most five such go in a run, as where Qobuz cannot be asked).
 * Every request goes to a local stub through the client's own hook, never to Qobuz; the answers
 * are made up, in the shape the web player gets (track/get's was not recorded).
 */
class QobuzLikedCountTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Seen(val method: String, val path: String, val query: Map<String, String>, val body: String)

    private lateinit var stub: HttpServer
    private val seen: MutableList<Seen> = Collections.synchronizedList(ArrayList())

    /** The favourites as Qobuz gives them (JSON items, in order), the total it gives beside them (none: null), and the most a page holds. */
    @Volatile private var favourites: List<String> = emptyList()
    @Volatile private var total: Int? = null
    @Volatile private var pageHolds = 500
    /** track/get's answers by track id, (HTTP status, body); any other track is there and streams. */
    private val lookups: MutableMap<String, Pair<Int, String>> = java.util.concurrent.ConcurrentHashMap()

    private val token = "tok" + "a1B2".repeat(12)
    private val liked = MusicProvider.LIKED_ID

    /** Playlist "pa" in memory: one side of the pair. */
    private class Mem : MusicProvider {
        val list = ArrayList<Track>()
        override val serviceId = "mem"
        override val displayName = "Mem"
        override val brandColor = 0xFF336699
        override val noteName = ""
        override val requiresAuth = false
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "listener"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env): List<Playlist> = listOf(Playlist("pa", "pa", list.size))
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = list.toList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = Playlist(name, name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { list += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { list.removeAll { t -> tracks.any { it.id == t.id } } }
    }

    private val mem = Mem()
    private lateinit var env: ServerEnv
    private lateinit var qobuz: QobuzWebServerProvider

    @Before fun start() {
        Log.reset()
        stub = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        stub.createContext("/") { ex ->
            val s = Seen(
                method = ex.requestMethod, path = ex.requestURI.path,
                query = ex.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }
                    .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") },
                body = ex.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            seen += s
            val (code, body) = answer(s)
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
        Providers.testDoubles = listOf(mem, qobuz)
        runBlocking { qobuz.connect(env, token, null) }
        seen.clear()
    }

    @After fun stop() {
        Providers.testDoubles = emptyList()
        QobuzWebClient.gapMs = 400
        BridgeNet.interceptor = null
        stub.stop(0)
    }

    private fun answer(s: Seen): Pair<Int, String> = when {
        s.path.endsWith("/playlist/getUserPlaylists") ->
            200 to """{"user":{"id":"7","display_name":"Listener"},"playlists":{"offset":0,"limit":50,"total":0,"items":[]}}"""
        s.path.endsWith("/favorite/getUserFavorites") && s.query["type"] == "tracks" -> {
            val offset = s.query["offset"]!!.toInt()
            val page = favourites.drop(offset).take(minOf(s.query["limit"]!!.toInt(), pageHolds))
            val counted = total?.let { "\"total\":$it," } ?: ""
            200 to """{"user":{"id":"7"},"tracks":{"offset":$offset,"limit":${s.query["limit"]},$counted"items":[${page.joinToString(",")}]}}"""
        }
        s.method == "POST" && (s.path.endsWith("/favorite/create") || s.path.endsWith("/favorite/delete")) -> 200 to """{"status":"success"}"""
        s.path.endsWith("/track/get") -> lookups[s.query["track_id"]]
            ?: (200 to """{"id":${s.query["track_id"]},"title":"Song","streamable":true,"purchasable":true,"displayable":true}""")
        else -> 404 to """{"status":"error","code":404,"message":"not stubbed"}"""
    }

    /** A favourite as the listing gives it: song [n] (id 10[n]), or one without its id or its title. */
    private fun item(n: Int, title: String? = "Song $n", withId: Boolean = true): String = "{" + listOfNotNull(
        "\"id\":${100 + n}".takeIf { withId },
        title?.let { "\"title\":\"$it\"" },
        "\"performer\":{\"id\":9,\"name\":\"Band\"}",
        "\"album\":{\"title\":\"Album\",\"artist\":{\"name\":\"Band\"}}",
        "\"duration\":200", "\"streamable\":true",
    ).joinToString(",") + "}"

    private fun song(n: Int) = Track(id = "a-$n", title = "Song $n", artists = listOf("Band"), album = "Album", durationMs = 200_000)

    private fun run(id: String): SyncReport = runBlocking { SyncEngine(env).run(env.store.job(id)!!) }
    private fun both(): Pair<SyncReport, SyncReport> = run("ab") to run("ba")
    private fun favouriteWrites() = seen.filter { it.method == "POST" }
    private fun lookedUp() = seen.filter { it.path.endsWith("/track/get") }.map { it.query["track_id"] }

    /** Playlist "pa" ↔ Liked songs on Qobuz, run once: both hold songs 1 to [n]. "ba" reads Qobuz's favourites. */
    private fun pair(n: Int = 3) {
        mem.list += (1..n).map { song(it) }
        favourites = (1..n).map { item(it) }
        total = n
        env.store.upsertJob(SyncJob(id = "ab", name = "likes", source = PlaylistRef("mem", "pa", "pa"), target = PlaylistRef(qobuz.id, liked, "Liked songs"), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob(id = "ba", name = "likes ↔", source = PlaylistRef(qobuz.id, liked, "Liked songs"), target = PlaylistRef("mem", "pa", "pa"), linkedJobId = "ab", twoWayRemovals = true, twin = true))
        both()
        assertEquals(n, env.store.pairState(env.store.job("ab")!!)!!.links.size)
        assertTrue(favouriteWrites().isEmpty())
        seen.clear()
        Log.reset()
    }

    @Test fun theFavouritesAreReadPageAfterPageAsFarAsTheirTotal() = runBlocking {
        // Qobuz sends two at a time, whatever the limit asked: a short page does not end the listing.
        favourites = (1..5).map { item(it) }
        total = 5
        pageHolds = 2
        assertEquals((1..5).map { "${100 + it}" }, qobuz.tracks(env, liked).map { it.id })
        val pages = seen.filter { it.path.endsWith("/favorite/getUserFavorites") }
        assertEquals(listOf("0", "2", "4"), pages.map { it.query["offset"] })
        assertTrue(pages.all { it.query["limit"] == "500" })
        assertEquals(LikedCount(5), qobuz.likedCount(env))
        // No total in the answer: one page, and no count to go by.
        seen.clear()
        total = null
        assertEquals(2, qobuz.tracks(env, liked).size)
        assertEquals(1, seen.size)
        assertNull(qobuz.likedCount(env))
    }

    @Test fun aListingThatMakesItsTotalLetsAnUnlikeThrough() {
        pair()
        // Song 3 unliked on Qobuz: two listed, two counted, and Qobuz still streams it.
        favourites = (1..2).map { item(it) }
        total = 2
        val (ab, ba) = both()
        assertEquals("not liked again", 0, ab.added)
        assertEquals(1, ba.removed)
        assertTrue(ba.notes.toString(), ba.notes.none { "tracks it counts" in it })
        assertEquals(listOf("a-1", "a-2"), mem.list.map { it.id })
        assertTrue(favouriteWrites().isEmpty())
        assertEquals(listOf("103"), lookedUp())
    }

    @Test fun unlikesQobuzConfirmsGoPastTheFiveThatNeedNoConfirmation() {
        pair(40)
        // Six unliked on Qobuz, each still streamed: counted and looked up, all six go.
        favourites = (1..34).map { item(it) }
        total = 34
        val ba = both().second
        assertEquals(6, ba.removed)
        assertEquals(0, ba.heldBack)
        assertEquals((35..40).map { "${100 + it}" }, lookedUp())
        assertEquals((1..34).map { "a-$it" }, mem.list.map { it.id })
        assertTrue(favouriteWrites().isEmpty())
    }

    @Test fun aFavouriteQobuzNoLongerStreamsOrFindsIsNoUnlike() {
        pair(4)
        // Songs 3 and 4 gone from the favourites: Qobuz no longer streams the one and no longer finds the other.
        favourites = (1..2).map { item(it) }
        total = 2
        lookups["103"] = 200 to """{"id":103,"title":"Song 3","streamable":false,"purchasable":true,"previewable":true}"""
        lookups["104"] = 404 to """{"status":"error","code":404,"message":"No result matching given argument"}"""
        val (ab, ba) = both()
        assertEquals("not liked again either", 0, ab.added)
        assertEquals(0, ba.removed)
        assertEquals((1..4).map { "a-$it" }, mem.list.map { it.id })
        val log = Log.recent()
        assertTrue(log.toString(), log.any { "2 liked tracks no longer available on Qobuz (web) (gone from its list, not unliked), kept on Mem: Band – Song 3; Band – Song 4" in it })
        assertTrue(favouriteWrites().isEmpty())
    }

    @Test fun aFavouriteQobuzSaysNothingOfIsNotConfirmed() {
        pair(40)
        // Six unliked on Qobuz, its answers silent on whether they stream (no `streamable`): none is
        // confirmed, so the bound of five without a confirmation holds them all back.
        (35..40).forEach { lookups["${100 + it}"] = 200 to """{"id":${100 + it},"title":"Song $it","purchasable":true}""" }
        favourites = (1..34).map { item(it) }
        total = 34
        val held = both().second
        assertEquals(0, held.removed)
        assertEquals(6, held.heldBack)
        assertEquals((35..40).map { "${100 + it}" }, lookedUp())
        assertTrue(Log.recent().toString(), Log.recent().any { "6 songs gone from Qobuz (web)'s Liked songs looked up: 0 unliked, 0 no longer available, 0 waiting, 6 not confirmed" in it })
        assertEquals((1..40).map { "a-$it" }, mem.list.map { it.id })
        // Qobuz now says four of them stream: two unconfirmed are within the five, and all six go.
        (37..40).forEach { lookups.remove("${100 + it}") }
        Log.reset()
        val ba = both().second
        assertEquals(6, ba.removed)
        assertEquals(0, ba.heldBack)
        assertTrue(Log.recent().toString(), Log.recent().any { "6 songs gone from Qobuz (web)'s Liked songs looked up: 4 unliked, 0 no longer available, 0 waiting, 2 not confirmed" in it })
        assertEquals((1..34).map { "a-$it" }, mem.list.map { it.id })
        assertTrue(favouriteWrites().isEmpty())
    }

    @Test fun aLimitEndsTheLookupsOfTheRun() {
        pair(8)
        favourites = (1..6).map { item(it) }
        total = 6
        lookups["107"] = 429 to ""
        val ba = both().second
        assertEquals(0, ba.removed)
        assertEquals("the first refusal ends them", listOf("107"), lookedUp())
        assertTrue(Log.recent().toString(), Log.recent().any { "2 tracks gone from Qobuz (web)'s Liked songs not checked yet (the lookup failed: " in it && "(429)" in it })
        assertEquals((1..8).map { "a-$it" }, mem.list.map { it.id })
    }

    @Test fun aListingShortOfItsTotalRemovesNothing() {
        pair()
        // Qobuz counts three and sends two: song 3 left out, not unliked.
        favourites = (1..2).map { item(it) }
        total = 3
        val (ab, ba) = both()
        assertEquals(0, ab.added)
        assertEquals(0, ba.removed)
        assertTrue(ba.notes.toString(), ba.notes.any { "Qobuz (web) listed 2 of the 3 tracks it counts" in it })
        assertEquals(listOf("a-1", "a-2", "a-3"), mem.list.map { it.id })
        assertTrue(favouriteWrites().isEmpty())
        assertEquals(3, env.store.pairState(env.store.job("ab")!!)!!.links.size)
    }

    @Test fun entriesLeftOutOnPurposeMakeTheTotalAndAreNoUnlikes() {
        pair()
        // Song 3 comes without its title and another favourite without its id: both left out, both counted.
        favourites = (1..2).map { item(it) } + item(3, title = null) + item(4, title = "Lost Song", withId = false)
        total = 4
        val (ab, ba) = both()
        assertEquals("song 3 is still a favourite: not liked again", 0, ab.added)
        assertEquals(0, ba.removed)
        assertTrue(ab.notes.toString() + ba.notes, (ab.notes + ba.notes).none { "tracks it counts" in it })
        assertEquals(listOf("a-1", "a-2", "a-3"), mem.list.map { it.id })
        assertTrue(favouriteWrites().isEmpty())
        val log = Log.recent()
        assertTrue(log.toString(), log.any {
            "Liked songs: 2 favourites not readable on Qobuz (no id or no title), left out: an entry without a title by Band, from Album, id 103; Band – Lost Song (no id)" in it
        })
        assertTrue(log.toString(), log.any { "1 liked track Qobuz (web) lists but cannot read, not unliked on Mem: Band – Song 3" in it })
        assertTrue("nothing to look up", lookedUp().isEmpty())
        assertFalse(log.toString(), log.any { "two-way removals wait for a whole listing" in it })
        val count = runBlocking { qobuz.likedCount(env) }!!
        assertEquals(4, count.total)
        assertEquals(listOf("103" to "", "" to "Lost Song"), count.skipped.map { it.id to it.title })
        assertTrue(count.whole(2))
    }
}
