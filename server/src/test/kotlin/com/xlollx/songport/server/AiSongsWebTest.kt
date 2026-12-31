package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AiArtists
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** "AI-made songs" on Desktop and Docker: the page, without JavaScript, the API and the command line. The artists are invented. */
class AiSongsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var data: File
    private lateinit var token: String
    private val own = AiArtists.current
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val service = Fake()

    private class Fake : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        /** Reading this playlist waits. */
        @Volatile var slow: String? = null
        val go = CompletableDeferred<Unit>()
        override val serviceId = "deezer"
        override val displayName = "Deezer"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, "List $id", t.size) }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, "List $playlistId", lists.getValue(playlistId).size)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { if (playlistId == slow) go.await(); return lists.getValue(playlistId).toList() }
        override suspend fun search(ctx: Env, track: Track) = emptyList<Track>()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { lists[name] = ArrayList(); return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.getValue(playlistId) += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.getValue(playlistId).removeAll { t -> tracks.any { it.id == t.id } } }
        fun ids(id: String) = lists.getValue(id).map { it.id }
    }

    private fun t(id: String, vararg artists: String) = Track(id, "Song <$id>", artists.toList())

    @Before fun start() {
        rereadPause(0)
        AiArtists.use(AiArtists.parse("""{"updated":"2026-12-01","artists":[{"spotify":"id1","name":"Velvet Echoes","src":["cennoxx"]},{"spotify":"id5","name":"Northlight","src":["cennoxx"]}]}""")!!)
        installServerConnectors()
        service.lists["A"] = mutableListOf(t("a1", "Paper Owls"), t("ai1", "Velvet Echoes"), t("a2", "Tall Grass"), t("g1", "Paper Owls", "Velvet Echoes"))
        service.lists["B"] = mutableListOf(t("ai2", "Velvet Echoes"), t("n1", "Northlight"), t("b1", "Paper Owls"))
        Providers.testDoubles = listOf(service)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        // Nothing is downloaded.
        env.store.updateSettings { it.copy(connectors = listOf("deezer"), connectorsInit = true, aiListAt = System.currentTimeMillis()) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        aiSongsPollMs = 20
    }

    @After fun stop() {
        service.go.complete(Unit)
        server.stop(0)
        LocalKey.reset()
        Providers.testDoubles = emptyList()
        AiArtists.use(own)
        rereadPause(3_000)
        aiSongsPollMs = 1_500
    }

    private fun rereadPause(ms: Long) { Class.forName("com.xlollx.songport.sync.SyncEngineKt").getMethod("setShrinkRereadMs", Long::class.java).invoke(null, ms) }
    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun post(vararg fields: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base/tools/aisongs")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString((listOf("service" to "deezer") + fields).joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** The tool's page once nothing is at work. */
    private fun page(query: String = ""): String {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val body = get("/tools/aisongs?service=deezer$query").body()
            if ("<progress" !in body) return body
            Thread.sleep(50)
        }
        throw AssertionError("it never ended")
    }

    private fun has(page: String, text: String) = assertTrue("$text in $page", text in page)
    private fun look(): String { assertEquals(303, post("action" to "look", "playlist" to "").statusCode()); return page() }

    // ---------------------------------------------------------------- the page

    @Test fun thePageSaysHowManyWhichAndHowItKnows() {
        has(get("/tools").body(), "/tools/aisongs")
        val before = page()
        has(before, "it does not judge a song by its sound")
        has(before, AiArtists.SOURCES_URL)
        assertFalse(before, "id=\"ai-songs-share\"" in before)
        val p = look()
        has(p, "At least 28%")
        has(p, "2 of 7 songs")
        has(p, "Song &lt;ai1&gt;"); has(p, "Song &lt;ai2&gt;")
        assertFalse("never the title as it came", "Song <ai1>" in p)
        has(p, "Same name as a listed artist")
        has(p, "Featuring a listed artist")
        assertEquals("only read", listOf("a1", "ai1", "a2", "g1"), service.ids("A"))
        // Select all ticks the ones counted.
        val all = page("&all=1")
        assertEquals(2, Regex(" checked").findAll(all).count())
    }

    @Test fun removingIsAskedFirstAndUndone() {
        look()
        val ask = post("action" to "remove", "s" to "A|ai1", "s" to "B|ai2")
        assertEquals(200, ask.statusCode())
        has(ask.body(), "Remove 2 songs?"); has(ask.body(), "List A, List B")
        assertEquals("nothing yet", 4, service.ids("A").size)
        assertEquals(303, post("action" to "remove", "s" to "A|ai1", "s" to "B|ai2", "confirmed" to "1", "block" to "on").statusCode())
        val p = page()
        has(p, "2 songs removed. 1 artist blocked in syncs")
        assertEquals(listOf("a1", "a2", "g1"), service.ids("A"))
        assertEquals(listOf("n1", "b1"), service.ids("B"))
        assertEquals(listOf("Velvet Echoes"), env.store.data.settings.blocklist.map { it.artist })
        has(p, "Undo the last change: 2 songs")
        assertFalse("said once", "2 songs removed" in page())
        post("action" to "undo")
        has(page(), "2 songs put back")
        assertEquals(setOf("a1", "ai1", "a2", "g1"), service.ids("A").toSet())
    }

    @Test fun movingToANewPlaylistOrToOneThereIs() {
        look()
        val ask = post("action" to "move", "s" to "A|ai1").body()
        has(ask, "Move 1 song to"); has(ask, "name=\"to\"")
        post("action" to "move", "s" to "A|ai1", "confirmed" to "1", "to" to "", "name" to "To hear again")
        has(page(), "1 song moved to “To hear again”")
        assertEquals(listOf("ai1"), service.ids("To hear again"))
        post("action" to "move", "s" to "B|ai2", "confirmed" to "1", "to" to "A")
        assertEquals(listOf("a1", "a2", "g1", "ai2"), service.ids("A"))
        assertTrue(post("action" to "move", "s" to "A|ai2", "confirmed" to "1", "to" to "nope").headers().firstValue("Location").get().contains("err="))
    }

    @Test fun notAiAndBlocking() {
        look()
        assertTrue(post("action" to "notai").headers().firstValue("Location").get().contains("err="))
        post("action" to "block", "s" to "B|n1")
        assertEquals(listOf("Northlight"), env.store.data.settings.blocklist.map { it.artist })
        post("action" to "notai", "s" to "A|ai1")
        val p = page()
        has(p, "No song found by an artist on the list")
        assertFalse(p, "Song &lt;ai2&gt;" in p)
    }

    @Test fun aLookIsStoppedAndGoneOnWith() {
        service.slow = "B"
        post("action" to "look", "playlist" to "")
        val deadline = System.currentTimeMillis() + 10_000
        var running = ""
        while ("max=\"2\" value=\"1\"" !in running && System.currentTimeMillis() < deadline) { running = get("/tools/aisongs?service=deezer").body(); Thread.sleep(30) }
        has(running, "Reading “List B”. Playlists read: 1 of 2")
        has(running, "value=\"stop\"")
        assertTrue("one at a time", post("action" to "look").headers().firstValue("Location").get().contains("err="))
        post("action" to "stop")
        val half = page()
        has(half, "Playlists read so far: 1 of 2"); has(half, "Continue"); has(half, "Start again")
        service.slow = null
        assertTrue(look().contains("2 of 7 songs"))
    }

    @Test fun aMissingArtistIsReportedOnTheListsOwnForm() {
        val to = get("/tools/aisongs/report?artist=" + enc("Some Robot & Co")).headers().firstValue("Location").get()
        assertTrue(to, to.startsWith(AiArtists.REPORT_URL) && "Some+Robot+%26+Co" in to || "Some%20Robot%20%26%20Co" in to)
        assertEquals("/tools/aisongs", get("/tools/aisongs/report?artist=").headers().firstValue("Location").get())
    }

    // ---------------------------------------------------------------- the API and the command line

    private fun call(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private val path = "services/deezer/ai-songs"

    @Test fun theApiLooksRemovesMovesAndUndoes() {
        assertEquals("null", call("GET", path).second["result"].toString())
        assertEquals(409, call("POST", "$path/remove", """{"all":true}""").first)
        assertEquals(202, call("POST", path).first)
        page()
        val r = call("GET", path).second["result"]!!.jsonObject
        assertEquals("true", r.s("complete")); assertEquals("7", r.s("songs")); assertEquals("2", r.s("listed"))
        assertEquals("28.5714", r.s("percentAtLeast"))
        val found = r["playlists"]!!.jsonArray[0].jsonObject["found"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("artist_name", "featuring"), found.map { it.s("why") })
        assertEquals(400, call("POST", "$path/remove", """{"songs":[]}""").first)
        assertEquals(400, call("POST", "$path/remove").first)
        val gone = call("POST", "$path/remove", """{"songs":[{"playlist":"A","id":"ai1"}]}""").second
        assertEquals("1", gone.s("removed")); assertEquals("0", gone.s("left"))
        assertEquals("1", call("POST", "$path/undo").second.s("back"))
        assertEquals(4, service.ids("A").size)
        val moved = call("POST", "$path/remove", """{"all":true,"newPlaylist":"Apart"}""").second
        assertEquals("2", moved.s("removed")); assertEquals("Apart", moved["to"]!!.jsonObject.s("name"))
        assertEquals(listOf("ai1", "ai2"), service.ids("Apart"))
        assertEquals(404, call("POST", path, """{"playlist":"nope"}""").first)
        assertEquals(404, call("GET", "services/nope/ai-songs").first)
        assertEquals(409, call("POST", "$path/stop").first)
        assertEquals(200, call("POST", "ai-songs/not-ai", """{"artist":"Velvet Echoes"}""").first)
        assertEquals(1, env.store.data.settings.aiNotAi.size)
        call("POST", "ai-songs/not-ai", """{"artist":"Velvet Echoes","ai":true}""")
        assertEquals(0, env.store.data.settings.aiNotAi.size)
    }

    @Test fun readingNeedsNoMoreThanReading() {
        assertEquals(Scopes.READ, Scopes.forRoute("POST", listOf("services", "deezer", "ai-songs")))
        assertEquals(Scopes.PLAYLISTS, Scopes.forRoute("POST", listOf("services", "deezer", "ai-songs", "remove")))
        assertEquals(Scopes.SETTINGS, Scopes.forRoute("POST", listOf("ai-songs", "not-ai")))
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    @Test fun theCommandLine() {
        val (code, out) = cli("ai-songs", "deezer")
        assertEquals(out, 0, code)
        has(out, "At least 28.5714%: 2 of 7 songs"); has(out, "1. Velvet Echoes - Song <ai1>  [List A] listed, by name"); has(out, "not counted")
        has(cli("ai-songs", "remove", "deezer", "1").second, "Nothing was changed: add --yes")
        assertEquals(4, service.ids("A").size)
        val (done, said) = cli("ai-songs", "remove", "deezer", "1", "--new", "Apart", "--yes")
        assertEquals(said, 0, done); has(said, "Removed: 1, moved to Apart")
        assertEquals(3, service.ids("A").size)
        has(cli("ai-songs", "undo", "deezer").second, "Songs put back: 1")
        assertEquals(1, cli("ai-songs", "remove", "deezer", "99").first)
        assertEquals(0, cli("ai-songs", "not-ai", "Velvet", "Echoes").first)
        has(cli("ai-songs", "show", "deezer").second, "0 of 7")
        has(cli("ai-songs", "deezer", "--playlist", "List A").second, "of 5 songs".takeIf { service.ids("A").size == 5 } ?: "of 4 songs")
    }
}
