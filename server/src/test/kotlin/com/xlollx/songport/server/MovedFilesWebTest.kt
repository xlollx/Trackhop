package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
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

/** "After tidying your files" on Desktop and Docker: the page, without JavaScript, the API and the command line. The songs are invented. */
class MovedFilesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var data: File
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val service = Fake()

    /** A personal server: a file that moves is a new song, and its lists lose the old one. */
    private class Fake : MusicProvider {
        val files = ArrayList<Track>()
        val lists = LinkedHashMap<String, MutableList<Track>>()
        override val serviceId = "subsonic"
        override val displayName = "Navidrome"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val losesIds get() = true
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.filterKeys { it != MusicProvider.LIKED_ID }.map { (id, t) -> Playlist(id, "List $id", t.size) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = lists.getValue(playlistId).toList()
        override suspend fun librarySongs(ctx: Env, onProgress: (Int) -> Unit) = files.toList()
        override suspend fun search(ctx: Env, track: Track) = files.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { lists[name] = ArrayList(); return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.getValue(playlistId) += tracks }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.getValue(playlistId).removeAll { t -> tracks.any { it.id == t.id } } }
        fun ids(id: String) = lists.getValue(id).map { it.id }
        fun move(id: String, how: (Track) -> Track = { it }) {
            val i = files.indexOfFirst { it.id == id }
            files[i] = how(files[i]).copy(id = "new-$id")
            lists.values.forEach { l -> l.removeAll { it.id == id } }
        }
    }

    private val names = listOf("Amber <One>", "Bridge Two", "Cobalt Three", "Desert Four")

    @Before fun start() {
        rereadPause(0)
        installServerConnectors()
        names.forEachIndexed { i, n -> service.files += Track("s$i", n, listOf("Paper Owls $i"), "Album $i", 180_000L + i * 7_000) }
        service.lists["A"] = service.files.toMutableList()
        service.lists[MusicProvider.LIKED_ID] = service.files.take(2).toMutableList()
        Providers.testDoubles = listOf(service)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("subsonic"), connectorsInit = true) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        aiSongsPollMs = 20
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
        Providers.testDoubles = emptyList()
        rereadPause(3_000)
        aiSongsPollMs = 1_500
    }

    private fun rereadPause(ms: Long) { Class.forName("com.xlollx.songport.sync.SyncEngineKt").getMethod("setShrinkRereadMs", Long::class.java).invoke(null, ms) }
    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun post(vararg fields: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base/tools/moved")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString((listOf("service" to "subsonic") + fields).joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun page(): String {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val body = get("/tools/moved?service=subsonic").body()
            if ("<progress" !in body) return body
            Thread.sleep(50)
        }
        throw AssertionError("it never ended")
    }
    private fun has(page: String, text: String) = assertTrue("$text in ${page.substringAfter("</header>").take(3000)}", text in page)

    @Test fun aCopyThenTheFilesMoveThenTheListsAreAsTheyWere() {
        has(get("/tools").body(), "/tools/moved")
        has(page(), "No copy yet")
        post("action" to "copy")
        val copied = page()
        has(copied, "Copied. Lists: 2, songs: 6"); has(copied, "Last copy:")
        service.move("s0"); service.move("s2") { it.copy(durationMs = it.durationMs + 25_000, album = "Best of") }
        service.lists.getValue("A").removeAll { it.id == "s3" }
        post("action" to "look")
        val p = page()
        has(p, "3 songs can go back")
        has(p, "Amber &lt;One&gt;"); assertFalse("<One>" in p)
        has(p, "Perhaps: Paper Owls 2 · Cobalt Three · Best of")
        has(p, "data-put=\"Put back\">Put back the ticked ones</button>")
        has(p, "Left out because somebody took them off: 1")
        assertEquals("the sure ones", 2, Regex(" checked").findAll(p).count())
        assertEquals("a look only reads", listOf("s1"), service.ids("A"))
        val at = Regex("name=\"at\" value=\"(\\d+)\"").find(p)!!.groupValues[1]
        assertTrue("a page of another look", post("action" to "put", "at" to "1", "s" to "A|s0").headers().firstValue("Location").get().contains("err="))
        assertTrue(post("action" to "put", "at" to at).headers().firstValue("Location").get().contains("err="))
        val ticked = arrayOf("action" to "put", "at" to at, "s" to "A|s0", "s" to "A|s2", "s" to "${MusicProvider.LIKED_ID}|s0")
        // Asked first, as the app does: nothing is written yet.
        val before = service.lists.mapValues { it.value.map { t -> t.id } }
        val ask = post(*ticked).body()
        has(ask, "name=\"confirmed\" value=\"1\""); has(ask, "Paper Owls 0 – Amber &lt;One&gt;")
        assertEquals("nothing written before the answer", before, service.lists.mapValues { it.value.map { t -> t.id } })
        post(*ticked, "confirmed" to "1")
        has(page(), "3 songs put back")
        assertFalse("said once", "3 songs put back" in page())
        assertEquals(setOf("new-s0", "s1", "new-s2"), service.ids("A").toSet())
        assertEquals(setOf("new-s0", "s1"), service.ids(MusicProvider.LIKED_ID).toSet())
        has(page(), "No song was lost with the files")
    }

    private fun call(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content

    @Test fun theApi() {
        val path = "services/subsonic/moved"
        assertEquals("null", call("GET", path).second["result"].toString())
        assertEquals(409, call("POST", "$path/apply", """{"all":true}""").first)
        assertEquals("2", call("POST", "$path/copy").second.s("lists"))
        service.move("s1")
        assertEquals(202, call("POST", path).first)
        page()
        val r = call("GET", path).second
        assertEquals(1, r["copies"]!!.jsonArray.size)
        val look = r["result"]!!.jsonObject
        assertEquals("2", look.s("found"))
        val song = look["playlists"]!!.jsonArray[0].jsonObject["songs"]!!.jsonArray[0].jsonObject
        assertEquals("s1" to "new-s1", song["was"]!!.jsonObject.s("id") to song["now"]!!.jsonObject.s("id"))
        assertEquals("true", song.s("sure"))
        assertEquals(400, call("POST", "$path/apply", """{"songs":[]}""").first)
        val done = call("POST", "$path/apply", """{"all":true}""").second
        assertEquals("2" to "2", done.s("added") to done.s("lists"))
        assertEquals(409, call("POST", "$path/stop").first)
        assertEquals(404, call("GET", "services/nope/moved").first)
        assertEquals(400, call("POST", path, """{"asOf":"x"}""").first)
        assertEquals(Scopes.READ, Scopes.forRoute("POST", listOf("services", "subsonic", "moved")))
        assertEquals(Scopes.PLAYLISTS, Scopes.forRoute("POST", listOf("services", "subsonic", "moved", "apply")))
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    @Test fun theCommandLine() {
        has(cli("moved", "copy", "subsonic").second, "Copied: 2 lists, 6 songs")
        service.move("s0"); service.move("s3") { it.copy(title = "Another Name Altogether") }
        val (code, out) = cli("moved", "subsonic")
        assertEquals(out, 0, code)
        has(out, "2 songs can go back, 1 not found"); has(out, "1. Paper Owls 0 - Amber <One>"); has(out, "Desert Four: not found")
        has(cli("moved", "put", "subsonic", "all").second, "2 to put back. Nothing was changed: add --yes")
        val (done, said) = cli("moved", "put", "subsonic", "2", "--yes")
        assertEquals(said, 0, done); has(said, "Put back: 1 songs in 1 lists")
        assertEquals(1, cli("moved", "put", "subsonic", "9").first)
        assertEquals(0, cli("moved", "show", "subsonic").first)
        assertEquals(1, cli("moved", "subsonic", "--as-of", "nope").first)
    }
}
