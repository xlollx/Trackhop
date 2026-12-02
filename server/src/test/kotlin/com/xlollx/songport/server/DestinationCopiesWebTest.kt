package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DestinationCopies
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Copies before big syncs on Desktop and Docker: listed on the page and the API, compared, restored by additions only. */
class DestinationCopiesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Mem(override val serviceId: String = "mem", override val displayName: String = "Mem") : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        /** What a search finds (by the exact title); thrown by [playlists] when set: a copy that cannot be made. */
        val catalogue = ArrayList<Track>()
        @Volatile var listFailure: Exception? = null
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
        override suspend fun playlists(ctx: Env) = listFailure?.let { throw it } ?: synchronized(lists) { lists.map { (id, t) -> Playlist(id, id, t.size) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { it.title == track.title }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
    }

    private val mem = Mem()
    private val src = Mem("memsrc", "Source")

    @Before fun start() {
        installServerConnectors()
        Providers.testDoubles = listOf(mem, src)
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        mem.lists["Road"] = (1..4).map { Track("r$it", "Song $it", listOf("Band")) }.toMutableList()
    }

    @After fun stop() { server.stop(0); Providers.testDoubles = emptyList() }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun api(method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test fun aCopyIsListedComparedAndRestoredThroughTheApi() {
        val copy = runBlocking { DestinationCopies.take(env, mem, "Big one") }
        // Since then the playlist lost a song and gained one.
        mem.lists["Road"] = mutableListOf(Track("r1", "Song 1", listOf("Band")), Track("r3", "Song 3", listOf("Band")), Track("x", "New", listOf("Band")))

        val list = obj(api("GET", "copies").body())
        assertEquals(DestinationCopies.DEFAULT_KEEP, list["keep"]!!.jsonPrimitive.content.toInt())
        assertEquals(copy.id, list["copies"]!!.jsonArray.single().jsonObject["id"]!!.jsonPrimitive.content)

        val preview = obj(api("GET", "copies/${copy.id}").body())
        val road = preview["lists"]!!.jsonArray.single().jsonObject
        assertEquals("copy", road["action"]!!.jsonPrimitive.content)

        val started = api("POST", "copies/${copy.id}/restore", "{}")
        assertEquals(started.body(), 202, started.statusCode())
        val task = obj(started.body())["task"]!!.jsonPrimitive.content
        val deadline = System.currentTimeMillis() + 20_000
        while (obj(api("GET", "tasks/$task").body())["done"]?.jsonPrimitive?.content != "true" && System.currentTimeMillis() < deadline) Thread.sleep(100)
        val made = DestinationCopies.copyName("Road", copy.takenAt)
        assertEquals(listOf("r1", "r2", "r3", "r4"), mem.lists[made]!!.map { it.id })
        // Nothing removed from the playlist as it is now.
        assertEquals(listOf("r1", "r3", "x"), mem.lists["Road"]!!.map { it.id })

        assertEquals(400, api("PATCH", "copies", """{"keep": 7}""").statusCode())
        assertEquals(0, obj(api("PATCH", "copies", """{"keep": 0}""").body())["keep"]!!.jsonPrimitive.content.toInt())
        assertEquals(200, api("DELETE", "copies/${copy.id}").statusCode())
        assertEquals(404, api("DELETE", "copies/${copy.id}").statusCode())
    }

    @Test fun thePageListsTheCopiesAndShowsWhatARestoreWouldDo() {
        val copy = runBlocking { DestinationCopies.take(env, mem, "Big one") }
        mem.lists.remove("Road")
        val page = get("/tools/copies")
        assertEquals(200, page.statusCode())
        assertTrue(page.body(), page.body().contains("/tools/copies/${copy.id}"))
        val one = get("/tools/copies/${copy.id}")
        assertEquals(200, one.statusCode())
        // Strings are the texts' names here (no strings.xml): the playlist gone is made again.
        assertTrue(one.body(), one.body().contains("dest_restore_recreate") || one.body().contains("Road"))
        assertTrue(get("/tools/backup").body().contains("/tools/copies"))
    }

    /**
     * The copy cannot be made (the service will not list the playlists): a run started by hand stops
     * before writing and waits for "go ahead"; a scheduled one goes ahead, and says so in its result,
     * on the Notifications page and in the webhook's run.
     */
    @Test fun aScheduledRunGoesAheadWithoutTheCopyAndSaysSoAManualOneStops() {
        val songs = (1..DestinationCopies.BIG_CHANGES + 5).map { Track("s$it", "Tune $it", listOf("Band"), album = "Album", durationMs = 200_000L + it) }
        src.lists["Mix"] = songs.toMutableList()
        mem.catalogue += songs.map { it.copy(id = "m" + it.id) }
        mem.lists["Out"] = ArrayList()
        mem.listFailure = IllegalStateException("mem: 503")
        val job = SyncJob("big", "Big one", PlaylistRef("memsrc", "Mix", "Mix"), PlaylistRef("mem", "Out", "Out"))
        env.store.upsertJob(job)
        val runner = Runner(env)
        fun ran(after: String?): SyncReport {
            val until = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < until) {
                val j = env.store.job("big")!!
                if (!runner.isRunning("big") && j.lastReportId != null && j.lastReportId != after) return env.store.report(j.lastReportId!!)!!
                Thread.sleep(100)
            }
            error("the run did not end")
        }
        // By hand: stopped before writing, as ever.
        runner.start(job)
        val manual = ran(null)
        assertTrue(manual.toString(), manual.copyFailed)
        assertNull(manual.copyWarning)
        assertTrue(mem.lists["Out"]!!.isEmpty())
        // By its schedule: it goes ahead, and the person is told.
        runner.start(env.store.job("big")!!, scheduled = true)
        val scheduled = ran(manual.id)
        assertNull(scheduled.error)
        assertFalse(scheduled.copyFailed)
        assertEquals(songs.size, mem.lists["Out"]!!.size)
        val line = scheduled.copyWarning!!
        assertTrue(line, line.startsWith("note_destination_copy_missed"))
        assertTrue(scheduled.notes.toString(), line in scheduled.notes)
        assertEquals(line, Api.run(scheduled)["copyWarning"]!!.jsonPrimitive.content)
        val history = NotifyHistory.of(env)
        val until = System.currentTimeMillis() + 5_000
        while (history.entries.value.none { it.text == line } && System.currentTimeMillis() < until) { history.settle(); Thread.sleep(50) }
        val entry = history.entries.value.first { it.text == line }
        assertEquals("notice", entry.kind)
        assertTrue(entry.title, "Big one" in entry.title)
        assertTrue(DestinationCopies.list(env).isEmpty())
    }
}
