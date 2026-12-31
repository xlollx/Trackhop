package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Offer
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaylistNotices.Kind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Songs gone or swapped on Desktop and Docker: the two answers on the page, through the API and from the command line, the switch and the offer. */
class SongAnswersTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var data: File
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A service that puts songs where it is told and still has the version the person chose. */
    private class Mem : MusicProvider {
        val songs = ArrayList<Track>()
        val offered = ArrayList<Track>()
        override val serviceId = "mem"
        override val displayName = "Mem"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val detectsUnplayable = true
        override val canReorder = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("road", "Road trip", songs.size))
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = songs.toList()
        override suspend fun offer(ctx: Env, trackId: String) = if (offered.any { it.id == trackId }) Offer.PLAYABLE else Offer.UNAVAILABLE
        override suspend fun search(ctx: Env, track: Track): List<Track> = offered.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = throw IllegalStateException()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { songs.removeAll { s -> tracks.any { it.id == s.id } } }
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { songs.clear(); songs += ordered }
    }

    private val mem = Mem()
    private fun song(id: String, title: String, album: String = "Album", length: Long = 200_000, plays: Boolean = true) = Track(id, title, listOf("Band"), album, length, available = plays)
    private val mine = song("mine", "Hit")
    private val theirs = song("live", "Hit (Live)", "Live in Rome", 260_000)
    private val gone = song("gone", "Vanished", plays = false)

    @Before fun start() {
        Providers.install(Providers.engineFactories() + Providers.Factory("mem") { mem })
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("mem")) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        LocalKey.write(data, server.address.port)
        mem.songs += listOf(song("a", "First"), theirs, gone, song("z", "Last"))
        mem.offered += mine
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); installServerConnectors() }

    private fun noted() {
        PlaylistNotices.put(env, Kind.SWAPPED, "mem", "road", "Road trip", pairs = listOf(PlaylistNotices.Pair(mine, theirs, 1, "entry")))
        PlaylistNotices.put(env, Kind.GONE, "mem", "road", "Road trip", went = listOf(gone))
    }
    private fun entry(kind: Kind) = PlaylistNotices.entries(env).firstOrNull { it.kind == kind }

    private fun send(r: HttpRequest.Builder) = client.send(r.header("Authorization", auth).build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String) = send(HttpRequest.newBuilder(URI("$base$path"))).body()
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun post(path: String, vararg fields: Pair<String, String>): String = send(
        HttpRequest.newBuilder(URI("$base$path")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }))).also { assertEquals(it.body(), 303, it.statusCode()) }.headers().firstValue("Location").orElse("")
    private fun api(body: String, id: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/playlist-notices/$id/answer")).header("Authorization", "Bearer " + Api.newToken(env)).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8")
    }
    private fun ids() = mem.songs.map { it.id }

    @Test fun mineGoesBackInItsPlaceAndCanBeUndone() {
        noted()
        val page = get(PlaylistNews.PATH)
        for (s in listOf("Yours", "<b>Hit</b>", "<b>Hit (Live)</b>", "<b>3:20</b>", "<b>4:20</b>", "Put mine back", "It&#39;s fine like this")) assertTrue("$s in $page", s in page || s.replace("&#39;", "'") in page)
        val to = post(PlaylistNews.PATH, "action" to "back", "id" to entry(Kind.SWAPPED)!!.id, "song" to "mine")
        assertEquals(listOf("a", "mine", "gone", "z"), ids())
        assertEquals("answered", null, entry(Kind.SWAPPED))
        val after = get(to)
        assertTrue(after, "back in its place" in after && "Undo last fix" in after || "name=\"action\" value=\"undo\"" in after)
        post("/tools/unplayable", "service" to "mem", "action" to "undo", "playlist" to "road")
        assertTrue("undone", "live" in ids() && "mine" !in ids())
    }

    @Test fun whatTheServiceNoLongerHasChangesNothing() {
        noted(); mem.offered.clear()
        val to = post(PlaylistNews.PATH, "action" to "back", "id" to entry(Kind.SWAPPED)!!.id, "song" to "mine")
        assertTrue(to, "no+longer+has+your+version" in to)
        assertEquals(listOf("a", "live", "gone", "z"), ids())
        assertTrue("still there to answer", entry(Kind.SWAPPED) != null)
    }

    @Test fun fineLikeThisIsNotBroughtUpAgain() {
        noted()
        post(PlaylistNews.PATH, "action" to "fine", "id" to entry(Kind.SWAPPED)!!.id, "song" to "mine")
        post(PlaylistNews.PATH, "action" to "fine", "id" to entry(Kind.GONE)!!.id, "song" to "gone")
        assertEquals(emptyList<Any>(), PlaylistNotices.entries(env))
        assertEquals("nothing touched", listOf("a", "live", "gone", "z"), ids())
        val task = post(PlaylistNews.PATH, "action" to "weekly", "weekly" to "on", "now" to "1")
        val deadline = System.currentTimeMillis() + 20_000
        while ("<progress" in get(task) && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertEquals("looked at again, still fine", null, entry(Kind.GONE))
    }

    @Test fun theLookFindsWhatNoLongerPlaysAndTakenOffTheListItStaysOff() {
        val task = post("/tools/unplayable", "action" to "weekly", "now" to "1")
        fun wait(t: String): String { val end = System.currentTimeMillis() + 20_000; while (System.currentTimeMillis() < end) { get(t).let { if ("<progress" !in it) return it }; Thread.sleep(50) }; throw AssertionError("never finished") }
        assertTrue("1 unplayable track in 1 playlist." in wait(task))
        val e = entry(Kind.GONE)!!
        assertEquals(listOf("gone"), e.went.map { it.id })
        assertTrue("Replace" in get(PlaylistNews.PATH))
        val scan = wait(post("/tools/unplayable", "service" to "mem", "action" to "scan", "playlist" to "road"))
        assertTrue("the way to replace it", "Vanished" in scan)
        post(PlaylistNews.PATH, "action" to "remove", "id" to e.id)
        wait(post("/tools/unplayable", "action" to "weekly", "now" to "1"))
        assertEquals(null, entry(Kind.GONE))
    }

    @Test fun theOfferIsMadeOnceAfterASyncThatWentWell() {
        val asks = "Shall I tell you when a song disappears?"
        assertFalse(asks in get("/"))
        env.store.addReport(SyncReport("r1", "j1", "Mine", 1_780_000_000_000, 10))
        assertTrue(asks in get("/"))
        post(PlaylistNews.PATH, "action" to "offer", "answer" to "no")
        assertFalse(asks in get("/"))
        assertFalse(env.store.data.settings.unplayableCheck)
        // The playlist's own page still has the way to it.
        assertTrue("Yes, tell me" in get("/playlists/mem/road"))
        assertTrue(post(PlaylistNews.PATH, "action" to "weekly", "weekly" to "on", "service" to "mem", "playlist" to "road").startsWith("/playlists/mem/road?ok="))
        assertTrue(env.store.data.settings.unplayableCheck)
        assertTrue("the other switch is left alone", env.store.data.settings.watchNotices)
        noted()
        assertTrue("1 song is no longer there" in get("/playlists/mem/road"))
    }

    @Test fun theAnswersThroughTheApi() {
        noted()
        val swap = entry(Kind.SWAPPED)!!.id; val went = entry(Kind.GONE)!!.id
        assertEquals(400, api("{}", swap).statusCode())
        assertEquals(404, api("""{"answer":"fine","song":"nope"}""", swap).statusCode())
        assertEquals("a song that is gone has no version to put back", 400, api("""{"answer":"mine","song":"gone"}""", went).statusCode())
        api("""{"answer":"mine","song":"mine"}""", swap).let { assertEquals(it.body(), 200, it.statusCode()); assertTrue(it.body(), "\"outcome\":\"done\"" in it.body()) }
        assertEquals(listOf("a", "mine", "gone", "z"), ids())
        assertEquals(200, api("""{"answer":"fine","song":"gone"}""", went).statusCode())
        assertEquals(emptyList<Any>(), PlaylistNotices.entries(env))
        assertEquals(404, api("""{"answer":"fine","song":"gone"}""", went).statusCode())
    }

    @Test fun theAnswersFromTheCommandLine() {
        assertTrue("Nothing to tell" in cli("news").second)
        noted()
        val (_, list) = cli("news")
        assertTrue(list, "yours: Band - Hit (Album)  [mine]" in list && "now: Band - Hit (Live) (Live in Rome)" in list && "- Band - Vanished (Album)  [gone]" in list)
        assertEquals(2, cli("news", "mine", entry(Kind.SWAPPED)!!.id).first)
        cli("news", "mine", entry(Kind.SWAPPED)!!.id, "hit").let { assertEquals(it.second, 0, it.first); assertTrue(it.second, "back in its place" in it.second) }
        assertEquals(0, cli("news", "fine", entry(Kind.GONE)!!.id).first)
        assertEquals(emptyList<Any>(), PlaylistNotices.entries(env))
    }

    @Test fun theAnswersThroughAnAssistant() {
        noted()
        fun ask(tool: String, vararg given: Pair<String, String>) =
            Mcp.run(Cli.Client(base, Api.newToken(env)), Mcp.callFor(tool, JsonObject(given.associate { (k, v) -> k to JsonPrimitive(v) })))
        val swap = entry(Kind.SWAPPED)!!.id; val went = entry(Kind.GONE)!!.id
        // The tool that lists gives what the one that answers asks for.
        ask("list_playlist_news").let { (ok, said) -> assertTrue(said, ok); for (id in listOf(swap, went, "mine", "gone")) assertTrue("$id in $said", "\"$id\"" in said) }
        assertTrue("another word is refused before anything is asked", runCatching { ask("answer_playlist_news", "answer" to "sure", "notice" to swap, "song" to "mine") }.exceptionOrNull() is Cli.Failure)
        assertFalse("yes is for songs that play again", ask("answer_playlist_news", "answer" to "yes", "notice" to swap, "song" to "mine").first)
        assertFalse("no such song", ask("answer_playlist_news", "answer" to "fine", "notice" to swap, "song" to "nope").first)
        assertEquals("nothing touched so far", listOf("a", "live", "gone", "z"), ids())
        ask("answer_playlist_news", "answer" to "mine", "notice" to swap, "song" to "mine").let { (ok, said) -> assertTrue(said, ok) }
        assertEquals(listOf("a", "mine", "gone", "z"), ids())
        ask("answer_playlist_news", "answer" to "fine", "notice" to went, "song" to "gone").let { (ok, said) -> assertTrue(said, ok) }
        assertEquals(emptyList<Any>(), PlaylistNotices.entries(env))
        assertFalse("a key that only reads does not answer", Scopes.allowsTool(setOf(Scopes.READ), "answer_playlist_news"))
    }
}
