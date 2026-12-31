package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.DailyLimit
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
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

/** "How much of my music is there?" on Desktop and Docker: the page, without JavaScript, the API and the command line. The songs are invented. */
class CoverageWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var data: File
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val from = Fake("deezer", "Deezer")
    private val to = Fake("tidal", "TIDAL")

    private class Fake(override val serviceId: String, override val displayName: String) : MusicProvider {
        val lists = LinkedHashMap<String, List<Track>>()
        val catalogue = ArrayList<Track>()
        var writes = 0
        var limit: String? = null
        override val brandColor = 0xFF888888
        override val noteName = ""
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, "List $id", t.size) }
        override suspend fun tracks(ctx: Env, playlistId: String) = lists.getValue(playlistId)
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            if (limit != null && track.title.startsWith(limit!!)) throw ProviderException("$displayName: enough for today", DailyLimit("tomorrow", System.currentTimeMillis() + 3_600_000), 403)
            return catalogue.filter { it.title == track.title }
        }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { writes++; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
    }

    private fun song(p: String, i: Int) = Track("$p$i", listOf("Amber <One>", "Bridge Two", "Cobalt Three", "Desert Four")[i], listOf("Paper Owls $i"), "Album $i", 180_000L + i * 7_000)

    @Before fun start() {
        installServerConnectors()
        from.lists["A"] = (0..2).map { song("d", it) }
        from.lists["B"] = (2..3).map { song("d", it) }
        to.catalogue += listOf(song("t", 0), song("t", 1), song("t", 3))
        Providers.testDoubles = listOf(from, to)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("deezer", "tidal"), connectorsInit = true, isrcLookup = false) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        aiSongsPollMs = 20
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList(); aiSongsPollMs = 1_500 }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
    private fun post(vararg fields: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base/tools/coverage")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString((listOf("service" to "deezer", "to" to "tidal") + fields).joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun page(): String {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            val body = get("/tools/coverage?service=deezer&to=tidal").body()
            if ("http-equiv=\"refresh\"" !in body && "value=\"stop\"" !in body) return body.substringAfter("</header>")
            Thread.sleep(50)
        }
        throw AssertionError("it never ended")
    }
    private fun has(page: String, text: String) = assertTrue("$text in ${page.take(4000)}", text in page)

    @Test fun theShareWhatIsMissingAndItsFile() {
        has(get("/tools").body(), "/tools/coverage")
        has(page(), "Look for my songs")
        post("action" to "look", "playlist" to "")
        val p = page()
        has(p, "About 75% of your songs are on TIDAL"); has(p, "Found: 3 of 4 songs"); has(p, "Not found: 1"); has(p, "Paper Owls 2 – Cobalt Three")
        has(p, "An estimate, made on"); has(p, "Playlists that would lose songs"); has(p, "Not found or uncertain: 1 of 3")
        assertEquals("nothing is written", 0, from.writes + to.writes)
        has(post("action" to "save").headers().firstValue("Location").get(), "ok=")
        assertEquals(listOf("Cobalt Three"), kotlinx.coroutines.runBlocking { LocalFilesProvider.tracks(env, LocalFilesProvider.playlists(env).single().id) }.map { it.title })
    }

    @Test fun aLimitStopsItAndItGoesOn() {
        to.limit = "Desert"
        post("action" to "look", "playlist" to "")
        val p = page()
        has(p, "So far, about"); has(p, "Continue"); has(p, "Stopped. Playlists read so far: 1 of 2")
        to.limit = null
        post("action" to "look", "playlist" to "")
        has(page(), "About 75% of your songs")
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
        val path = "services/deezer/coverage"
        val first = call("GET", path).second
        assertEquals("[\"tidal\"]", first["targets"].toString()); assertEquals(0, first["results"]!!.jsonArray.size)
        assertEquals(404, call("GET", "$path/tidal").first)
        assertEquals(400, call("POST", path, """{"to":"deezer"}""").first)
        assertEquals(202, call("POST", path, """{"to":"tidal"}""").first)
        page()
        assertEquals("75", call("GET", path).second["results"]!!.jsonArray[0].jsonObject.s("percent"))
        val r = call("GET", "$path/tidal").second
        assertEquals("d2", r["missingSongs"]!!.jsonArray.single().jsonObject.s("id")); assertEquals("4", r.s("songs")); assertEquals("true", r.s("estimate"))
        assertEquals(409, call("POST", "$path/stop").first)
        assertEquals(Scopes.READ, Scopes.forRoute("POST", listOf("services", "deezer", "coverage")))
    }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    @Test fun theCommandLine() {
        val (code, out) = cli("coverage", "deezer", "tidal")
        assertEquals(out, 0, code)
        has(out, "About 75% of the songs of deezer are on tidal: 3 of 4; 1 missing"); has(out, "An estimate, made on"); has(out, "missing: Paper Owls 2 - Cobalt Three")
        has(cli("coverage", "show", "deezer").second, "about 75% on tidal")
        assertEquals(2, cli("coverage", "deezer").first)
        assertFalse(cli("coverage", "stop", "deezer").first == 0)
    }
}
