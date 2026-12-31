package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.RuleList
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

/** Likes by the day they were liked, on the server: what a sync's form says of the service, and a playlist of all the likes in one press, one call and one command. */
class LikesByDateWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var server: HttpServer
    private lateinit var data: java.io.File
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Likes(override val serviceId: String, override val displayName: String) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        var step = 0L
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val searchParallelism = 1
        override val supportsLikedSongs = true
        override val supportsLikedTarget = true
        override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
        override fun likeDateStep(ctx: Env) = step
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.filterKeys { it != MusicProvider.LIKED_ID }.map { (id, t) -> Playlist(id, id, t.size) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = listOf(track.copy(id = serviceId + track.title.substringAfter(' '), addedAt = 0))
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
    }

    private val one = Likes("one", "One")
    private val two = Likes("two", "Two")
    private val liked = MusicProvider.LIKED_ID
    private fun song(on: String, n: Int) = Track("$on$n", "Song $n", listOf("Band $n"), durationMs = 200_000, addedAt = 1_767_000_000_000 + n * 86_400_000L)

    @Before fun start() {
        // The pages and the playlist go by the connectors added, not by doubles: these two in their place.
        Providers.install(listOf(one, two).map { p -> Providers.Factory(p.serviceId) { p } })
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("one", "two"), connectorsInit = true) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        one.lists[liked] = mutableListOf(song("one", 3), song("one", 1))
        two.lists[liked] = mutableListOf(song("two", 4), song("two", 2))
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); installServerConnectors() }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonObject {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer ${Api.newToken(env)}").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).let { it as? JsonObject ?: JsonObject(mapOf("list" to it)) }
    }

    /** The songs of the playlist made, once its first run ended. It cannot be put in order there: the latest like comes last. */
    private fun made(on: Likes, name: String): List<Int> {
        repeat(400) { if (env.store.data.reports.isNotEmpty()) return synchronized(on.lists) { on.lists[name].orEmpty().map { it.title.substringAfter(' ').toInt() } }; Thread.sleep(50) }
        error("no run ended")
    }

    @Test fun theFormSaysWhatTheServiceTakesAndMakesThePlaylist() {
        val form = mapOf("src" to "one", "dst" to "two", "srcPlaylist" to liked, "dstPlaylist" to liked)
        fun ask(f: Map<String, String>) = page("/syncs/new?" + f.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }).body()
        val seen = ask(form)
        assertTrue(seen, "Two does not let apps say when a song was liked" in seen && "All my likes in a playlist, by date" in seen)
        two.step = 1_000
        assertTrue("Two takes the day of a like" in ask(form))
        val to = page("/syncs/likes-by-date", form + ("likesOn" to "two")).headers().firstValue("Location").get()
        val job = env.store.data.jobs.single()
        assertTrue(to, to.startsWith("/syncs/${job.id}?ok="))
        assertTrue(page(to).body().contains("Trackhop is making “My likes by date” from the Liked songs of your services (2) and will keep it up to date"))
        assertEquals(listOf(1, 2, 3, 4), made(two, "My likes by date"))
        assertEquals("the likes are only read", listOf("two4", "two2"), two.lists[liked]!!.map { it.id })
        // The sync's own form says it too, for a sync of likes and for no other.
        val likes = com.xlollx.songport.model.SyncJob(id = "l", name = "l", source = com.xlollx.songport.model.PlaylistRef("one", liked, "Liked"), target = com.xlollx.songport.model.PlaylistRef("two", liked, "Liked"))
        env.store.upsertJob(likes); env.store.upsertJob(likes.copy(id = "p", target = com.xlollx.songport.model.PlaylistRef("two", "My likes by date", "x")))
        assertTrue("likes-by-date" in page("/syncs/l/edit").body())
        assertFalse("/syncs/likes-by-date" in page("/syncs/p/edit").body())
    }

    @Test fun oneCallMakesTheRulesAndTheSync() {
        api("POST", "rules/likes", """{"service":"nope"}""", 404)
        api("POST", "rules/likes", """{"service":"two","schedule":"manual"}""", 400)
        assertTrue("nothing left behind", env.store.data.jobs.isEmpty() && RulesProvider.lists(env).isEmpty())
        val r = api("POST", "rules/likes", """{"service":"two","name":"Likes"}""", 201)
        assertEquals(listOf("one", "two"), r["rules"]!!.jsonObject["from"]!!.jsonArray.map { it.jsonObject["service"]!!.jsonPrimitive.content })
        assertEquals(RuleList.Order.ADDED_OLD, RulesProvider.lists(env).single().order)
        assertEquals("Likes", env.store.data.jobs.single().name)
        assertTrue("its first run is asked for as any other", env.store.data.reports.isEmpty())
        assertEquals(Scopes.SYNCS_MANAGE, Scopes.forRoute("POST", listOf("rules", "likes")))
        api("GET", "rules/likes", code = 405)
        assertTrue("all_likes" in api("GET", "rules/recipes")["list"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }

    @Test fun oneCommandToo() {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(listOf("rules", "likes", "two", "--name", "Likes"), emptyMap(), it, it) { data } }
        assertEquals(out.toString("UTF-8"), 0, code)
        assertEquals(listOf(1, 2, 3, 4), made(two, "Likes"))
    }
}
