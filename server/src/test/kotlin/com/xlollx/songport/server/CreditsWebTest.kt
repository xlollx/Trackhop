package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MusicBrainz
import com.xlollx.songport.sync.SongFinder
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
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Collections

/** Who made this song? on Desktop and Docker: the pages, the API, the command line and the assistants' tools, with a MusicBrainz of invented songs and people. */
class CreditsWebTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Mem : MusicProvider {
        override val serviceId = "mem"
        override val displayName = "Mem"
        val lists = LinkedHashMap<String, List<Track>>()
        @Volatile var reads = 0
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, id, t.size, ownedByMe = true) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; return lists[playlistId] ?: error("no playlist") }
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist(name, name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
    }

    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private val ada = id(901); private val ben = id(902)
    private val answers = HashMap<String, String>()
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
    @Volatile private var busy = false
    private val brainz = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val path = ex.requestURI.path.removePrefix("/")
            asked += path
            val body = answers[path]
            val bytes = (body ?: "{}").toByteArray()
            ex.sendResponseHeaders(if (busy) 503 else if (body != null) 200 else 404, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val mem = Mem()
    private lateinit var server: HttpServer
    private lateinit var data: java.io.File
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    private fun by(type: String, who: String, name: String) = """{"type":"$type","target-type":"artist","attributes":[],"artist":{"id":"$who","name":"$name"}}"""
    private fun rec(n: Int, title: String, artist: String, vararg on: String) =
        """{"id":"${id(n)}","score":100,"title":"$title","length":200000,"artist-credit":[{"name":"$artist","artist":{"id":"${id(800)}","name":"$artist"}}],"relations":[${on.joinToString(",")}]}"""

    @Before fun start() {
        MusicBrainz.base = "http://127.0.0.1:${brainz.address.port}"; MusicBrainz.pace = Pacer(0); MusicBrainz.reset()
        installServerConnectors()
        Providers.install(emptyList(), singletons = listOf(mem)); Providers.testDoubles = listOf(mem)
        data = tmp.newFolder("data")
        val env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("mem")) }
        server = Web(env, Runner(env), Auth(env), null, "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        val road = listOf(Track("a", "Paper Boats", listOf("The Tall Grass"), durationMs = 200_000, isrc = "XXABC2600001"), Track("b", "Hello <You>", listOf("Mira Holt"), isrc = "XXABC2600002"), Track("c", "Hello", listOf("Another Hello"), isrc = "XXABC2600003"))
        mem.lists["road"] = road; mem.lists["unread"] = listOf(Track("z", "Never Read", listOf("Somebody"), isrc = "XXABC2600001"))
        SongFinder.note(env, "mem", "road", "road", road, own = true)
        answers["isrc/XXABC2600001"] = """{"recordings":[${rec(1, "Paper Boats", "The Tall Grass", by("producer", ben, "Ben <Marlow>"), """{"type":"performance","target-type":"work","work":{"id":"${id(50)}","title":"Paper Boats","relations":[${by("writer", ada, "Ada Quill")}]}}""")}]}"""
        answers["isrc/XXABC2600003"] = """{"recordings":[${rec(3, "Hello", "Another Hello", by("mix", ben, "Ben <Marlow>"))}]}"""
        answers["artist/$ben"] = """{"id":"$ben","name":"Ben <Marlow>","relations":[{"type":"producer","target-type":"recording","recording":{"id":"${id(1)}","title":"Paper Boats"}},{"type":"mix","target-type":"recording","recording":{"id":"${id(3)}","title":"Hello"}}]}"""
    }

    @After fun stop() {
        server.stop(0); brainz.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList(); installServerConnectors()
        MusicBrainz.base = "https://musicbrainz.org/ws/2"; MusicBrainz.pace = Pacer(1100); MusicBrainz.reset()
    }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, code: Int = 200): JsonObject {
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).jsonObject
    }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content
    private fun JsonObject.l(k: String) = this[k]!!.jsonArray.map { it.jsonObject }
    private fun done(task: String) { repeat(200) { if (api("GET", "tasks/$task").s("done") == "true") return; Thread.sleep(50) }; error("the task did not end") }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    @Test fun fromTheSearchToASongToAPerson() {
        val search = page("/tools/credits?q=paper").body()
        assertTrue(search, "Paper Boats" in search && "The Tall Grass · in 1 of 1 playlist" in search)
        assertEquals("typing words asks nobody", 0, asked.size)
        val song = Regex("""href="(/tools/credits\?service=[^"]*)"""").find(search)!!.groupValues[1].replace("&amp;", "&")
        val html = page(song).body()
        assertTrue(html, "Ada Quill" in html && "Songwriting" in html && "Ben &lt;Marlow&gt;" in html && "Production" in html)
        assertTrue("Found by its ISRC" in html); assertFalse("Ben <Marlow>" in html)
        val person = Regex("""href="(/tools/credits\?person=$ben[^"]*)"""").find(html)!!.groupValues[1].replace("&amp;", "&")
        val his = page(person).body()
        assertTrue(his, "Paper Boats" in his && "Check 1 song" in his)
        assertTrue("Back leads to the song", "/tools/credits?service=mem" in his.replace("&amp;", "&"))
        val run = page("/tools/credits", mapOf("do" to "check", "person" to ben))
        assertEquals(303, run.statusCode())
        done(run.headers().firstValue("Location").get().substringAfterLast('/'))
        assertTrue("Mixing" in page(person).body())
        assertEquals("no playlist was read for all this", 0, mem.reads)
    }

    @Test fun aSongWhosePlaylistWasNeverReadIsTakenFromItsPage() {
        val list = page("/playlists/mem/unread").body()
        val mark = Regex("""class="cr-m" href="([^"]*)"""").find(list)!!.groupValues[1].replace("&amp;", "&")
        assertTrue("Never Read" in page(mark).body())
    }

    @Test fun nothingFoundAndNoAnswerAreToldApart() {
        val b = page("/tools/credits?service=mem&playlist=road&track=b&position=2").body()
        assertTrue(b, "MusicBrainz has no song that is surely this one" in b && "https://musicbrainz.org/recording/create" in b && "Hello &lt;You&gt;" in b)
        busy = true
        val c = page("/tools/credits?service=mem&playlist=road&track=c&position=3").body()
        assertTrue(c, "MusicBrainz did not answer" in c && "Try again" in c); assertFalse("has no song" in c)
        assertEquals(502, client.send(HttpRequest.newBuilder(URI("$base/api/v1/credits?isrc=XXABC2600003")).header("Authorization", "Bearer $token").GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode())
    }

    @Test fun aSongFoundByNameIsSaidNotCertainAndTheRightOneIsPicked() {
        mem.lists["named"] = listOf(Track("n", "Kites", listOf("Nobody Else"), durationMs = 200_000))
        answers["recording"] = """{"recordings":[${rec(7, "Kites", "Nobody Else")},${rec(8, "Kites", "Nobody Else")}]}"""
        answers["recording/${id(7)}"] = rec(7, "Kites", "Nobody Else"); answers["recording/${id(8)}"] = rec(8, "Kites", "Nobody Else", by("composer", ada, "Ada Quill"))
        val at = mapOf("service" to "mem", "playlist" to "named", "track" to "n", "position" to "1")
        val html = page("/tools/credits?" + at.entries.joinToString("&") { "${it.key}=${it.value}" }).body()
        assertTrue(html, "Not certain: found by title and artist" in html && "Other recordings it could be" in html && "Ada Quill" in html)
        val r = page("/tools/credits", at + mapOf("do" to "pick", "pick" to id(7)))
        assertEquals(303, r.statusCode())
        val picked = page(r.headers().firstValue("Location").get()).body()
        assertTrue(picked, "The recording you chose" in picked && "nobody has added who wrote" in picked)
    }

    @Test fun theApiSaysTheSame() {
        val r = api("GET", "credits?q=paper%20boats")
        assertEquals("true", r.s("sure")); assertEquals("code", r.s("by")); assertEquals(id(1), r["song"]!!.jsonObject.s("id"))
        assertEquals(listOf("Ada Quill", "Ben <Marlow>"), r.l("people").map { it.s("name") })
        assertEquals("producer", r.l("people")[1].l("roles")[0].s("role"))
        val p = api("GET", "credits/people/$ben")
        assertEquals(listOf("Paper Boats"), p.l("songs").map { it.s("title") }); assertEquals("1", p.s("toCheck"))
        done(api("POST", "credits/people/$ben/check", 202).s("task"))
        assertEquals(listOf("Another Hello", "The Tall Grass"), api("GET", "credits/people/$ben").l("songs").map { it.s("artist") })
        api("GET", "credits", 400); api("GET", "credits/people/${id(999)}", 404); api("GET", "credits/other", 404)
        answers["recording"] = """{"recordings":[${rec(9, "Far Away", "Someone")}]}"""
        val none = api("GET", "credits?q=far%20away")
        assertFalse("song" in none); assertEquals(listOf("Far Away"), none.l("others").map { it.s("title") })
    }

    @Test fun theCommandLineAndTheAssistantsSayTheSame() {
        val (code, out) = cli("credits", "paper", "boats")
        assertEquals(out, 0, code)
        assertTrue(out, "Ada Quill: writer  [$ada]" in out && "Ben <Marlow>: producer" in out)
        creditsPollMs = 20
        val (_, his) = cli("credits", "person", ben, "--check")
        assertTrue(his, "The Tall Grass - Paper Boats: producer, in 1 of 1 playlists" in his && "Another Hello - Hello: mixer" in his)
        assertEquals(2, cli("credits").first)
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/mcp")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"who_made_song","arguments":{"song":"paper boats"}}}""")).build(), HttpResponse.BodyHandlers.ofString(),
        )
        assertTrue(r.body(), "Ada Quill" in r.body())
    }
}
