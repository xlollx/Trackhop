package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The small options of 2.6.0 on Desktop and Docker: artists with two names, Christmas and tempo in the rules, "owner:me", weekly copies, StepMania's folder. */
class SmallOptionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var data: java.io.File
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Mem(override val serviceId: String, override val displayName: String) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        /** Songs it counts and does not give. */
        var lost = 0
        var reads = 0
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val searchParallelism = 1
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, "List $id", t.size + lost, ownedByMe = id != "q") } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { reads++; lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
    }

    private val mem = Mem("mem", "Mem")
    private fun t(n: Int, year: Int = 1990 + n) = Track("s$n", "Song $n", listOf("Band $n"), year = year)

    @Before fun start() {
        installServerConnectors()
        Providers.testDoubles = listOf(mem)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        mem.lists["a/b"] = (1..5).map { t(it) }.toMutableList()
        mem.lists["q"] = mutableListOf(t(2), t(20), t(21, year = 0))
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList() }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonObject {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).let { it as? JsonObject ?: JsonObject(mapOf("list" to it)) }
    }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content
    private fun JsonObject.titles(k: String) = this[k]!!.jsonArray.map { it.jsonObject.s("title") }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    private fun mcp(tool: String, args: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) = Mcp.run(Cli.Client(base, token), Mcp.callFor(tool, buildJsonObject(args)))
    private fun pairs() = env.store.data.settings.artistPairs.map { it.toString() }

    @Test fun twoNamesOfAnArtistOnThePageAndEverywhere() {
        val empty = page("/settings/artists").body()
        assertTrue(empty, "Artists with two names" in empty && "No names yet." in empty)
        assertTrue("href=\"/settings/artists\"" in page("/settings").body())
        fun said(r: HttpResponse<String>) = java.net.URLDecoder.decode(r.headers().firstValue("Location").orElse(""), "UTF-8")
        assertTrue(said(page("/settings/artists", mapOf("artist" to "Velvet <Harbour>", "other" to "Ostrakon"))).contains("?ok="))
        assertTrue(said(page("/settings/artists", mapOf("artist" to "Same", "other" to "same"))).contains("already takes these two names as one"))
        assertTrue(said(page("/settings/artists", mapOf("artist" to "Same", "other" to " "))).contains("Write both names."))
        assertTrue("Velvet &lt;Harbour&gt;" in page("/settings/artists").body())
        // The API, the command line and an assistant, on the same list.
        assertEquals("2", api("POST", "same-artists", """{"artist":"A One","other":"B Two"}""", 201).s("count"))
        assertEquals("known: as it is", "2", api("POST", "same-artists", """{"artist":"B Two","other":"A One"}""").s("count"))
        api("POST", "same-artists", """{"artist":"A One"}""", 400); api("DELETE", "same-artists/9", code = 404)
        val listed = cli("same-artists")
        assertEquals("1. Velvet <Harbour> = Ostrakon\n2. A One = B Two\n", listed.second)
        assertEquals(0, cli("same-artists", "add", "C Three", "D Four").first); assertEquals(2, cli("same-artists", "add", "C Three").first)
        assertTrue(mcp("add_same_artist") { put("artist", "E Five"); put("other", "F Six") }.toString(), "E Five" in mcp("list_same_artists").second)
        assertTrue(mcp("remove_same_artist") { put("n", 2) }.first); assertEquals(0, cli("same-artists", "rm", "2").first)
        assertEquals(listOf("Velvet <Harbour> = Ostrakon", "E Five = F Six"), pairs())
        page("/settings/artists", mapOf("action" to "remove", "entry" to "1"))
        assertEquals(listOf("E Five = F Six"), pairs())
    }

    @Test fun rulesForChristmasAndByTempo() {
        mem.lists["a/b"]!! += Track("x", "White Christmas", listOf("Band"), bpm = 90)
        mem.lists["a/b"]!! += Track("f", "Fast", listOf("Band"), bpm = 180)
        assertEquals(0, cli("rules", "set", "Mix", "--from", "mem:List a/b", "--christmas", "none", "--order", "tempo_fast").first)
        val shown = cli("rules", "show", "Mix").second
        assertTrue(shown, "1. Band - Fast" in shown && "White Christmas" !in shown)
        val id = RulesProvider.lists(env).single().id
        assertEquals("false", api("GET", "rules/$id").toString().let { Regex("\"christmas\":(\\w+)").find(it)!!.groupValues[1] })
        assertEquals(0, cli("rules", "set", "Mix", "--christmas", "only").first)
        assertEquals(listOf("White Christmas"), kotlinx.coroutines.runBlocking { RulesProvider.lists(env).single().let { l -> Providers.byId("rules")!!.tracks(env, l.id) } }.map { it.title })
        val form = page("/tools/rules/$id").body()
        assertTrue(form, "Christmas songs" in form && "Fastest first" in form)
        assertEquals(0, cli("rules", "set", "Mix", "--christmas", "any").first); assertEquals(null, RulesProvider.lists(env).single().christmas)
        assertEquals(2, cli("rules", "set", "Mix", "--christmas", "maybe").first)
    }

    @Test fun ownPlaylistsAreFoundByOwnerMe() {
        fun names(q: String) = api("GET", "services/mem/playlists?search=" + URLEncoder.encode(q, "UTF-8"))["list"]!!.jsonArray.map { it.jsonObject.s("name") }
        assertEquals(listOf("List a/b"), names("owner:me")); assertEquals(listOf("List q"), names("list owner:others")); assertEquals(2, names("list").size)
        val out = cli("playlists", "mem", "--search", "owner:me").second
        assertTrue(out, "List a/b" in out && "List q" !in out)
        assertTrue("List q" !in mcp("list_playlists") { put("service", "mem"); put("search", "owner:me") }.second)
        // The page marks the ones of others for its search.
        val html = page("/playlists/mem").body()
        assertEquals(1, Regex("<div class=\"card row\"[^>]* data-others").findAll(html).count())
    }

    @Test fun weeklyCopiesAreAskedForAndMade() {
        val id = api("POST", "syncs", """{"source":{"service":"mem","playlist":"a/b"},"target":{"service":"mem","newPlaylist":"Mine"},"weeklyCopies":true}""", 201).s("id")
        assertEquals("true", api("GET", "syncs/$id").s("weeklyCopies"))
        assertTrue("name=\"weeklyCopies\" checked" in page("/syncs/$id").body())
        // The form without the tick turns it off; another part of the page, that does not show it, leaves it.
        val report = kotlinx.coroutines.runBlocking { com.xlollx.songport.sync.SyncEngine(env).run(env.store.job(id)!!) }
        assertTrue(report.error, report.ok)
        assertEquals("Mine ${java.time.LocalDate.now()}", env.store.job(id)!!.target.playlistName)
        assertEquals(5, mem.lists["Mine ${java.time.LocalDate.now()}"]!!.size)
        assertEquals(0, cli("edit", id, "--no-weekly-copies").first)
        assertFalse(env.store.job(id)!!.weeklyCopies)
        assertTrue(mcp("edit_sync") { put("sync", id); put("weekly_copies", true) }.toString(), env.store.job(id)!!.weeklyCopies)
        // Never into the liked songs, nor both ways.
        api("PATCH", "syncs/$id", """{"twoWay":true}""")
        api("PATCH", "syncs/$id", """{"weeklyCopies":true}""", 400)
        assertFalse(env.store.job(id)!!.weeklyCopies)
    }

    @Test fun stepManiaIsReadFromItsFolder() {
        val songs = tmp.newFolder("Songs")
        java.io.File(songs, "Pack/One").mkdirs(); java.io.File(songs, "Pack/One/one.sm").writeText("#TITLE:One;\n#ARTIST:Band;\n#NOTES:")
        api("PATCH", "settings", """{"stepManiaFolder":"/nowhere/at/all"}""", 400)
        assertEquals(songs.path, api("PATCH", "settings", """{"stepManiaFolder":${kotlinx.serialization.json.JsonPrimitive(songs.path)}}""").s("stepManiaFolder"))
        assertEquals(listOf("StepMania songs", "Pack"), api("GET", "services/stepmania/playlists")["list"]!!.jsonArray.map { it.jsonObject.s("name") })
        val html = page("/connectors/stepmania").body()
        assertTrue(html, "action=\"/connectors/stepmania/songs-folder\"" in html && songs.path in html)
        page("/connectors/stepmania/songs-folder", mapOf("folder" to ""))
        assertEquals("", env.store.data.settings.stepManiaFolder)
    }
}
