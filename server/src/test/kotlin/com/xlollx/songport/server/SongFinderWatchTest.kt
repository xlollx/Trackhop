package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongFinder
import com.xlollx.songport.sync.WatchedPlaylists
import kotlinx.coroutines.runBlocking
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
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Where is this song?, the playlists kept an eye on and the ready-made rules on Desktop and Docker: pages, API and command line, against a real server. */
class SongFinderWatchTest {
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
        val others = HashSet<String>()
        var reads = 0
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, "List $id", t.size, ownedByMe = id !in others) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { reads++; lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = listOf(track.copy(id = "${serviceId}-" + track.title.filter { it.isDigit() }))
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
    }

    private val mem = Mem("mem", "Mem")
    private val two = Mem("two", "Two")
    private fun t(n: Int, by: String = "mem") = Track("$by-$n", "Song $n", listOf("Band $n"), durationMs = 200_000)

    @Before fun start() {
        installServerConnectors()
        Providers.install(emptyList(), singletons = listOf(mem, two, LocalFilesProvider))
        Providers.testDoubles = listOf(mem, two)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("mem", "two")) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        mem.lists["road"] = (1..5).map { t(it) }.toMutableList()
        mem.lists["friend"] = (3..8).map { t(it) }.toMutableList(); mem.others += "friend"
        two.lists["road"] = (2..5).map { t(it, "two") }.toMutableList()
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList(); installServerConnectors() }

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
    private fun JsonObject.l(k: String) = this[k]!!.jsonArray.map { it.jsonObject }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    private fun waitTask(id: String) {
        repeat(200) { if (api("GET", "tasks/$id").s("done") == "true") return; Thread.sleep(50) }
        error("the task did not end")
    }

    private fun read() = waitTask(api("POST", "where/refresh", "{}", 202).s("task"))
    private fun titles(p: Mem, id: String) = p.lists.getValue(id).map { it.title }

    @Test fun aSongIsFoundAddedAndTakenOutThroughTheApi() {
        assertEquals("0", api("GET", "where?q=song").s("playlists"))
        read()
        val reads = mem.reads
        val a = api("GET", "where?q=band%201%20song%201")
        assertEquals("the two of the user, not the friend's; and nothing is asked", "2" to 0, a.s("playlists") to mem.reads - reads)
        val song = a.l("songs").first()
        assertEquals(listOf("road" to "1"), song.l("places").map { it.s("playlist") to it.s("position") })
        assertEquals("the same playlist on the other service", listOf("two"), song.l("missing").map { it.s("service") })

        // Said first, done only with confirm.
        val add = """{"service": "two", "playlist": "road", "from": {"service": "mem", "playlist": "road", "track": "mem-1"}}"""
        assertEquals("false", api("POST", "where/add", add).s("done"))
        assertEquals(4, two.lists.getValue("road").size)
        assertEquals("true", api("POST", "where/add", add.dropLast(1) + """, "confirm": true}""").s("done"))
        assertEquals("Song 1", titles(two, "road").last())
        assertTrue(api("POST", "where/add", add, 409).toString().contains("already"))

        env.store.upsertJob(SyncJob("j", "Copy", PlaylistRef("two", "road", "List road"), PlaylistRef("mem", "road", "List road")))
        val gone = """{"service": "mem", "playlist": "road", "track": "mem-3", "position": 3}"""
        val asked = api("POST", "where/remove", gone)
        assertEquals("false" to "Copy", asked.s("done") to asked["putBackBy"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("true", api("POST", "where/remove", gone.dropLast(1) + """, "confirm": true}""").s("done"))
        assertEquals(listOf("Song 1", "Song 2", "Song 4", "Song 5"), titles(mem, "road"))
        api("POST", "where/remove", gone, 400)
        api("GET", "where", code = 400)
        api("POST", "where/refresh", """{"service": "none"}""", 404)
    }

    @Test fun thePageAsksBeforeItChangesAnything() {
        read()
        val p = page("/tools/where?q=song+2").body()
        assertTrue(p, "Band 2 – Song 2" in p && "List road" in p)
        val fields = mapOf("do" to "remove", "q" to "song 2", "service" to "mem", "playlist" to "road", "track" to "mem-2", "position" to "2")
        val q = page("/tools/where", fields)
        assertEquals(200, q.statusCode())
        assertTrue(q.body(), "Take “" in q.body() && "name=\"yes\"" in q.body())
        assertEquals("only asked", 5, mem.lists.getValue("road").size)
        val done = page("/tools/where", fields + mapOf("yes" to "1", "name" to "List road"))
        assertEquals(303, done.statusCode())
        assertTrue(done.headers().firstValue("Location").get(), "ok=" in done.headers().firstValue("Location").get())
        assertEquals(listOf("Song 1", "Song 3", "Song 4", "Song 5"), titles(mem, "road"))
        // Asked again for a song that has gone: said, nothing changed.
        assertTrue("err=" in page("/tools/where", fields).headers().firstValue("Location").get())
        assertEquals(4, mem.lists.getValue("road").size)
    }

    @Test fun theCommandLineSaysWhereASongIs() {
        assertTrue(cli("where", "song", "2").second.contains("No playlist has been read yet"))
        assertEquals(0, cli("where", "--read-again", "--wait").first)
        val (code, out) = cli("where", "Song", "1")
        assertEquals(0 to true, code to ("Band 1 - Song 1  (in 1 of 2 playlists)" in out && "not in List road [two]" in out))
        assertTrue(cli("where", "Song", "1", "--take-from", "mem:List road").second.contains("--yes"))
        assertEquals(5, mem.lists.getValue("road").size)
        assertEquals(0, cli("where", "Song", "1", "--take-from", "mem:List road", "--yes").first)
        assertEquals(4, mem.lists.getValue("road").size)
        assertEquals(0, cli("where", "Song", "3", "--take-from", "two:List road", "--yes").first)
        assertEquals(0, cli("where", "Song", "3", "--add-to", "two:List road", "--yes").first)
        assertEquals("Song 3", titles(two, "road").last())
    }

    @Test fun aPlaylistKeptAnEyeOnIsNewsOnceADay() {
        val w = api("POST", "watched", """{"service": "mem", "playlist": "friend"}""", 201)
        assertEquals("List friend", w.s("name"))
        assertTrue(api("POST", "watched", """{"service": "mem", "playlist": "friend"}""", 409).toString().contains("List friend"))
        api("POST", "watched", """{"link": "not a link"}""", 400)
        mem.lists.getValue("friend").removeAt(0); mem.lists.getValue("friend") += listOf(t(20), t(21))
        waitTask(api("POST", "watched/look", "{}", 202).s("task"))
        val n = api("GET", "playlist-notices").l("notices").single()
        assertEquals("watched" to listOf("Song 20", "Song 21"), n.s("kind") to n.l("came").map { it.s("title") })
        val p = page("/playlists/news").body()
        assertTrue(p, "Song 20" in p && "/tools/addlink?song=Band+20+-+Song+20" in p && "You keep an eye on 1 of 20" in p)
        // The day's look is the same one, before the message.
        mem.lists.getValue("friend") += t(22)
        val tomorrow = System.currentTimeMillis() + 25 * 60 * 60_000L
        runBlocking { PlaylistNews.run(env, tomorrow) }
        assertEquals("seen on the page meanwhile: only what is new since", 1, PlaylistNotices.entries(env, tomorrow).first().counts.came)
        assertTrue(cli("watch").second.contains("List friend [mem], last look"))
        assertEquals(0, cli("watch", "rm", "List friend").first)
        assertTrue(WatchedPlaylists.list(env).isEmpty() && PlaylistNotices.entries(env).isEmpty())
        api("DELETE", "watched/mem/friend", code = 404)
    }

    @Test fun aPlaylistsPageWatchesItAndSendsIt() {
        val p = page("/playlists/mem/friend").body()
        assertTrue(p, "Keep an eye on it" in p && "Send it to someone on another service" in p)
        val r = page("/playlists/news", mapOf("action" to "watch", "service" to "mem", "playlist" to "friend", "back" to "/playlists/mem/friend"))
        assertTrue(r.headers().firstValue("Location").get(), r.headers().firstValue("Location").get().startsWith("/playlists/mem/friend?ok="))
        assertTrue("Stop keeping an eye on it" in page("/playlists/mem/friend").body())
        // An address of another site is never gone back to.
        val away = page("/playlists/news", mapOf("action" to "unwatch", "service" to "mem", "playlist" to "friend", "back" to "https://elsewhere.example/"))
        assertTrue(away.headers().firstValue("Location").get().startsWith("/playlists/news?"))
        assertTrue(WatchedPlaylists.list(env).isEmpty())
    }

    @Test fun aReadyMadeListIsChosenLookedAtAndSaved() {
        assertTrue("together" in api("GET", "rules/recipes")["list"]!!.jsonArray.map { it.jsonObject.s("id") })
        val rules = page("/tools/rules").body()
        assertTrue(rules, "/tools/rules/recipe/together" in rules && "Several playlists in one, always up to date" in rules)
        // One service's playlists ticked, then the other's: both stay.
        val first = page("/tools/rules/recipe/together", mapOf("do" to "service", "shown" to "mem", "p" to "road", "chosen" to "[]", "service" to "two")).body()
        assertTrue(first, "Chosen: 1" in first)
        val chosen = """[{"provider":"mem","playlistId":"road","name":"List road"}]"""
        val out = page("/tools/rules/recipe/together", mapOf("do" to "show", "shown" to "two", "p" to "road", "chosen" to chosen, "service" to "two")).body()
        assertTrue(out, "All in one" in out && "action=\"/tools/rules/new\"" in out && "Band 1 – Song 1" in out)
        assertTrue("nothing is saved until the user does", RulesProvider.lists(env).isEmpty())
        // Too few: said, with what was chosen still there.
        assertTrue("Choose two playlists or more." in page("/tools/rules/recipe/together", mapOf("do" to "show", "shown" to "mem", "p" to "road", "chosen" to "[]", "service" to "mem")).body())
        val (code, made) = cli("rules", "make", "together", "mem:List road", "two:List road", "--name", "Both")
        assertEquals(made, 0, code)
        assertEquals("Both" to listOf("mem", "two"), RulesProvider.lists(env).single().let { l -> l.name to l.from.map { it.provider } })
        api("POST", "rules", """{"recipe": "together", "lists": [{"service": "mem", "playlist": "road"}]}""", 400)
        assertFalse(SongFinder.lists(env).any { it.provider == RulesProvider.SERVICE })
    }
}
