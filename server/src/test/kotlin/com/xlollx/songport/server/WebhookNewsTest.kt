package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.MusicProvider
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The webhook's signin.expired, removals.held and songs.notfound ([WebhookNews]): off until ticked, once per happening, no secret in them. */
class WebhookNewsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv
    private lateinit var hook: HttpServer
    private val got = LinkedBlockingQueue<String>()
    private val job = SyncJob("j1", "Evening", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fb", "copy", "copy"))
    private val all = setOf(WebhookNews.SIGNIN, WebhookNews.HELD, WebhookNews.NOT_FOUND)
    private var n = 0

    @Before fun start() {
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        env.store.update { it.copy(jobs = listOf(job)) }
        hook = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        hook.createContext("/hook") { ex -> got += String(ex.requestBody.readBytes()); ex.sendResponseHeaders(204, -1); ex.close() }
        hook.start()
        tick(all)
    }

    @After fun stop() = hook.stop(0)

    private fun tick(events: Set<String>?) = Api.setWebhook(env, "http://127.0.0.1:${hook.address.port}/hook", null, events)

    private fun song(id: String) = Track(id, "Song $id", listOf("Artist $id"))

    private fun report(vararg missing: String, held: Int = 0, error: String? = null, cut: Boolean = false, source: Int = 10) = SyncReport(
        "r${++n}", job.id, job.name, 1_000L * n, 5, sourceCount = source, unmatched = missing.toList(), unmatchedTracks = missing.map { song(it) },
        heldBack = held, error = error, searchInterrupted = cut,
    )

    /** A run ended with [r]: in the history, as the engine leaves it, then told. */
    private fun ran(r: SyncReport) {
        env.store.update { it.copy(reports = it.reports + r) }
        WebhookNews.afterRun(env, job, r)
    }

    private fun next(): JsonObject = Json.parseToJsonElement(got.poll(10, TimeUnit.SECONDS) ?: error("nothing came")).jsonObject
    private fun quiet() = assertNull(got.poll(300, TimeUnit.MILLISECONDS))
    private fun JsonObject.s(k: String) = get(k)?.jsonPrimitive?.content
    private fun JsonObject.ids() = getValue("tracks").jsonArray.map { it.jsonObject.s("id") }

    @Test fun offUntilTicked() {
        val fresh = ServerEnv(tmp.newFolder("fresh"), Strings(emptyMap()), "http://127.0.0.1")
        assertEquals(setOf("sync.finished", "backup.finished"), Api.events(fresh))
        tick(setOf("sync.finished", "sync.failed"))
        ran(report("a", held = 4))
        quiet()
    }

    @Test fun onlySongsNotMissedBefore() {
        ran(report("a", "b"))
        next().let { e ->
            assertEquals(WebhookNews.NOT_FOUND, e.s("event"))
            assertEquals("j1", e.getValue("sync").jsonObject.s("id"))
            assertEquals("r1", e.s("run"))
            assertEquals("2", e.s("count"))
            assertEquals(listOf("a", "b"), e.ids())
        }
        ran(report("a", "b"))
        quiet()
        ran(report("a", "b", "c"))
        assertEquals(listOf("c"), next().ids())
        // A run cut short or failed settles nothing: what it did not reach is not new at the next one.
        ran(report("c", cut = true))
        ran(report(error = "down"))
        ran(report(source = 0))
        ran(report("a", "b", "c"))
        quiet()
        // Found, then missed again: a new happening.
        ran(report("b", "c"))
        ran(report("a", "b", "c"))
        assertEquals(listOf("a"), next().ids())
        quiet()
    }

    @Test fun tickedLaterStartsFromTheRunBefore() {
        tick(setOf("sync.finished"))
        ran(report("a", "b", held = 3))
        tick(all)
        ran(report("a", "b", "c", held = 3))
        assertEquals(listOf("c"), next().ids())
        quiet()
        // Turned off, two runs, turned on again: what went missing meanwhile is not told as new.
        tick(setOf("sync.finished"))
        ran(report("a", "b", "c", "d"))
        tick(all)
        ran(report("a", "b", "c", "d"))
        quiet()
    }

    @Test fun heldRemovalsOnceUntilTheyAreSettled() {
        ran(report(held = 5))
        next().let { e -> assertEquals(WebhookNews.HELD, e.s("event")); assertEquals("5", e.s("count")); assertEquals("Evening", e.getValue("sync").jsonObject.s("name")) }
        ran(report(held = 5))
        ran(report(held = 4))
        ran(report(held = 5))
        ran(report(error = "down"))
        ran(report(held = 5))
        quiet()
        ran(report(held = 7))
        assertEquals("7", next().s("count"))
        ran(report())
        ran(report(held = 2))
        assertEquals("2", next().s("count"))
        quiet()
    }

    @Test fun anAddressIsNoId() {
        val r = report().copy(unmatchedTracks = listOf(song("a").copy(id = "https://feed.example.org/ep1?token=s3cret")))
        ran(r)
        val e = next()
        assertEquals(1, e.getValue("tracks").jsonArray.size)
        assertFalse(e.toString(), "s3cret" in e.toString() || "://" in e.toString())
    }

    @Test fun aSyncThatIsGoneIsForgotten() {
        ran(report("a"))
        next()
        env.store.update { it.copy(jobs = emptyList()) }
        ran(report("a"))
        assertEquals(0, env.keyValues("webhooknews").size)
    }

    private class Account(var outcome: KeepAlive) : MusicProvider {
        override val serviceId = "ka"
        override val displayName = "Kayak"
        override val brandColor = 0xFF336699
        override val noteName = ""
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "listener@example.org"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun keepAlive(ctx: Env) = outcome
        override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = emptyList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist(name, name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
    }

    @Test fun aSignInThatEndedOnceUntilItWorksAgain() = runBlocking {
        val p = Account(KeepAlive.EXPIRED)
        suspend fun check() { SessionsKeepAlive.run(env, listOf(p), pause = {}, tell = {}) }
        check(); check()
        next().let { e ->
            assertEquals(WebhookNews.SIGNIN, e.s("event")); assertEquals("ka", e.s("service")); assertEquals("Kayak", e.s("serviceName")); assertEquals("ka", e.s("account"))
            assertFalse(e.toString(), "listener" in e.toString())
        }
        quiet()
        p.outcome = KeepAlive.RENEWED; check()
        p.outcome = KeepAlive.EXPIRED; check()
        assertEquals(WebhookNews.SIGNIN, next().s("event"))
        quiet()
    }
}
