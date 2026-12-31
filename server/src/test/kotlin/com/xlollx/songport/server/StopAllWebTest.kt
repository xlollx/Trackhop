package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import kotlinx.serialization.json.Json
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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Stop all" on Desktop and Docker: the page, the API and the command line. Two syncs run at once and the
 * others wait for their place: a stop reaches them too, and they never start. Before 2.5.0 there was only a
 * Stop for each sync, and one stopped while it waited still took its place, to end there as failed.
 */
class StopAllWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var hook: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private lateinit var token: String
    private val events = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Fake(override val serviceId: String) : MusicProvider {
        val catalogue = (1..5).map { Track("$serviceId$it", "Song $it", listOf("Band"), "Album", 200_000) }
        val lists = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()
        /** While set, a playlist is listed only once it is open: a slow service. */
        @Volatile var gate: CountDownLatch? = null
        val reading = java.util.concurrent.atomic.AtomicInteger()
        override val displayName = serviceId.uppercase()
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
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, id, t.size) }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            gate?.let { reading.incrementAndGet(); try { it.await(60, TimeUnit.SECONDS) } finally { reading.decrementAndGet() } }
            return lists[playlistId] ?: throw IllegalStateException("no playlist $playlistId")
        }
        override suspend fun search(ctx: Env, track: Track): List<Track> = catalogue.filter { Matcher.normalizeTitle(it.title) == Matcher.normalizeTitle(track.title) }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { lists[name] = emptyList(); return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.merge(playlistId, tracks) { a, b -> a + b } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { lists.computeIfPresent(playlistId) { _, l -> l.filter { t -> tracks.none { it.id == t.id } } } }
    }

    private val fa = Fake("fa")
    private val fb = Fake("fb")
    private val fc = Fake("fc")
    private val all = (1..5).map { "p$it" }

    @Before fun start() {
        Features.v2 = true
        installServerConnectors()
        Providers.testDoubles = listOf(fa, fb, fc)
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        hook = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        hook.createContext("/hook") { ex -> events += String(ex.requestBody.readBytes()); ex.sendResponseHeaders(204, -1); ex.close() }
        hook.start()
        Api.setWebhook(env, "http://127.0.0.1:${hook.address.port}/hook", null, setOf("sync.started", "sync.finished", "sync.failed"))
        fa.lists["mix"] = fa.catalogue
        env.store.update { d -> d.copy(jobs = (1..5).map { i -> fb.lists["copy$i"] = emptyList(); SyncJob("p$i", "Plain $i", PlaylistRef("fa", "mix", "mix"), PlaylistRef("fb", "copy$i", "copy$i")) }) }
    }

    @After fun stop() {
        fa.gate?.countDown()
        runCatching { waitUntil("the runs over") { SyncState.running.value.isEmpty() } }
        server.stop(0)
        hook.stop(0)
        runner.stop()
        SyncState.batches.value.keys.forEach { SyncState.batchEnd(it) }
        Providers.testDoubles = emptyList()
        Features.v2 = Features.START
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun api(method: String, path: String) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").method(method, HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun cli(vararg args: String): Triple<Int, String, String> {
        val out = java.io.ByteArrayOutputStream()
        val err = java.io.ByteArrayOutputStream()
        val code = Cli.run(args.toList() + listOf("--url", base, "--token", token), emptyMap(), java.io.PrintStream(out, true, "UTF-8"), java.io.PrintStream(err, true, "UTF-8"))
        return Triple(code, out.toString("UTF-8"), err.toString("UTF-8"))
    }

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!cond()) { assertTrue("waited for: $what (running ${SyncState.running.value.keys}, stopping ${SyncState.stopping.value})", System.currentTimeMillis() < until); Thread.sleep(20) }
    }

    /** The two at work, reading; the others wait for their place. */
    private fun atWork(): List<String> {
        waitUntil("two at work") { fa.reading.get() == 2 }
        return runner.runBegan.keys.toList().also { assertEquals(2, it.size) }
    }

    private fun last(id: String) = env.store.data.reports.firstOrNull { it.jobId == id }
    private fun idle() = waitUntil("nothing at work") { SyncState.running.value.isEmpty() }
    /** The syncs the webhook heard [event] of. The posts go out on their own: those of the ones that ran are waited for by the caller. */
    private fun heard(event: String) = events.map { Json.parseToJsonElement(it).jsonObject }.filter { it["event"]!!.jsonPrimitive.content == event }
        .map { (it["sync"]?.jsonObject?.get("id") ?: it["syncId"] ?: it["run"]!!.jsonObject["syncId"])!!.jsonPrimitive.content }.toSet()

    /** The waiting ones ([ids]): never started, in the history as stopped, nobody told of a failure, nothing written. */
    private fun neverStarted(ids: Collection<String>) {
        for (id in ids) {
            val r = last(id)
            assertTrue("$id: $r", r != null && r.stopped && r.ok)
            assertEquals("one line in its history", 1, env.store.data.reports.count { it.jobId == id })
            assertTrue("$id was written", fb.lists["copy${id.drop(1)}"]!!.isEmpty())
            assertFalse("$id was said to start", id in heard("sync.started"))
            assertFalse("$id was said to fail", id in heard("sync.failed"))
            assertTrue("$id is still on", env.store.job(id)!!.enabled)
            assertTrue(get("/syncs/$id").body().contains("Stopped before it started"))
        }
        // Written down as at work while they last (RunMarks): not after.
        assertTrue(env.marks.afterRestart().isEmpty())
    }

    @Test fun theHomePageStopsWhatRunsAndWhatWaits() {
        assertFalse("nothing to stop", get("/").body().contains("/syncs/stop-all"))
        val gate = CountDownLatch(1)
        fa.gate = gate
        assertEquals(303, post("/syncs/all").statusCode())
        val running = atWork()
        val home = get("/").body()
        assertTrue(home, home.contains("action=\"/syncs/stop-all\"") && home.contains(">Stop all</button>"))
        assertEquals("a link does not stop anything", 303, get("/syncs/stop-all").statusCode())
        assertTrue(SyncState.stopping.value.isEmpty())
        assertEquals(303, post("/syncs/stop-all").statusCode())
        assertTrue(SyncState.stopping.value.containsAll(running))
        // Pressed again while they stop.
        assertEquals(303, post("/syncs/stop-all").statusCode())
        gate.countDown()
        idle()
        waitUntil("the webhook heard of the two") { heard("sync.failed") == running.toSet() }
        for (id in running) assertTrue("as Stop on its own page: ${last(id)}", last(id)!!.error != null && !last(id)!!.stopped)
        neverStarted(all - running.toSet())
        assertFalse(get("/").body().contains("/syncs/stop-all"))
        // The next one is whole.
        fa.gate = null
        post("/syncs/all")
        waitUntil("all copied") { (1..5).all { fb.lists["copy$it"]!!.size == 5 } }
        idle()
    }

    /** Pause all: the ones at work wait at their next step, the ones that wait for their place start paused, nothing is written until Resume all. */
    @Test fun theHomePagePausesWhatRunsAndWhatWaits() {
        assertFalse("nothing to pause", get("/").body().contains("/syncs/pause-all"))
        val gate = CountDownLatch(1)
        fa.gate = gate
        assertEquals(303, post("/syncs/all").statusCode())
        atWork()
        get("/").body().let { assertTrue(it, ">Pause all</button>" in it && "/syncs/resume-all" !in it) }
        assertEquals("a link pauses nothing", 303, get("/syncs/pause-all").statusCode())
        assertTrue(SyncState.paused.value.isEmpty())
        assertEquals(303, post("/syncs/pause-all").statusCode())
        assertEquals(all.toSet(), SyncState.paused.value)
        get("/").body().let { assertTrue(it, ">Resume all</button>" in it && "/syncs/pause-all" !in it && ">Stop all</button>" in it) }
        gate.countDown()
        waitUntil("the two at work held") { SyncState.parked.value.size == 2 }
        Thread.sleep(300)
        assertTrue("nothing is written while they wait", (1..5).all { fb.lists["copy$it"]!!.isEmpty() })
        // One goes on by itself: both choices are there for the others.
        assertEquals(200, api("POST", "syncs/${SyncState.parked.value.first()}/resume").statusCode())
        waitUntil("that one through") { (1..5).count { fb.lists["copy$it"]!!.size == 5 } == 1 }
        assertEquals(303, post("/syncs/resume-all").statusCode())
        waitUntil("all copied") { (1..5).all { fb.lists["copy$it"]!!.size == 5 } }
        idle()
        assertTrue(all.all { last(it)!!.ok && !last(it)!!.stopped })
    }

    /** A stop reaches the ones that a pause holds, and the next run is not paused. */
    @Test fun pausedOnesAreStoppedToo() {
        val gate = CountDownLatch(1)
        fa.gate = gate
        cli("pause", "--all").let { (code, out, err) -> assertTrue(out + err, code == 0 && "Nothing is running." in out) }
        cli("resume", "--all").let { (code, out, err) -> assertTrue(out + err, code == 0 && "Nothing is paused." in out) }
        cli("pause").let { (code, _, err) -> assertTrue(err, code == 2 && "--all" in err) }
        assertEquals(202, api("POST", "syncs/run-all").statusCode())
        val running = atWork()
        cli("pause", "--all").let { (code, out, err) -> assertTrue(out + err, code == 0 && "5 syncs" in out) }
        gate.countDown()
        waitUntil("the two at work held") { SyncState.parked.value.size == 2 }
        cli("stop", "--all").let { (code, out, err) -> assertTrue(out + err, code == 0 && "5 syncs" in out) }
        idle()
        neverStarted(all - running.toSet())
        fa.gate = null
        assertEquals(202, api("POST", "syncs/run-all").statusCode())
        waitUntil("all copied") { (1..5).all { fb.lists["copy$it"]!!.size == 5 } }
        idle()
    }

    /** Stop on the page of one that waits: that one never starts, the others go on. The same by its schedule, which does not bring it back a minute later. */
    @Test fun oneStoppedWhileItWaitsNeverStarts() {
        env.store.update { d -> d.copy(jobs = d.jobs.map { Timing.apply(it, 60, null, emptyList()) }) }
        val gate = CountDownLatch(1)
        fa.gate = gate
        kotlinx.coroutines.runBlocking { runner.tick(System.currentTimeMillis()) }
        val running = atWork()
        val waiting = all - running.toSet()
        assertEquals(303, post("/syncs/${waiting[0]}/stop").statusCode())
        gate.countDown()
        idle()
        neverStarted(waiting.take(1))
        for (id in all - waiting[0]) assertTrue("$id: ${last(id)}", last(id)!!.ok && fb.lists["copy${id.drop(1)}"]!!.size == 5)
        kotlinx.coroutines.runBlocking { runner.tick(System.currentTimeMillis()) }
        assertTrue("not again at the next minute", SyncState.running.value.isEmpty())
    }

    /** A multi sync that waits for its place too, in the same press. */
    @Test fun aMultiSyncThatWaitsIsStoppedWithThem() {
        for (s in listOf(fa, fb, fc)) s.lists["m"] = if (s === fa) fa.catalogue else emptyList()
        val group = Nway.create(env, "Multi", listOf(fa, fb, fc).mapIndexed { i, s -> PlaylistRef(s.serviceId, "m", "m") to (i == 0) })
        val gate = CountDownLatch(1)
        fa.gate = gate
        post("/syncs/all")
        val running = atWork()
        assertTrue(runner.isGroupRunning(group.id))
        val members = Nway.jobsOf(env.store.data, group.id).map { it.id }
        assertEquals(200, api("POST", "syncs/stop-all").statusCode())
        gate.countDown()
        idle()
        waitUntil("the multi sync over") { !runner.isGroupRunning(group.id) }
        Thread.sleep(300)
        neverStarted(all - running.toSet())
        for (id in members) assertTrue("${last(id)}", last(id)!!.stopped)
        assertTrue(fb.lists["m"]!!.isEmpty() && fc.lists["m"]!!.isEmpty())
    }

    @Test fun theApiAndTheCommandLine() {
        // Nothing runs: nothing to stop, which is no error for a script.
        val idle = api("POST", "syncs/stop-all")
        assertEquals(idle.body(), 200, idle.statusCode())
        assertEquals("0", Json.parseToJsonElement(idle.body()).jsonObject["stopped"]!!.jsonPrimitive.content)
        cli("stop", "--all").let { (code, out, err) -> assertTrue(out + err, code == 0 && "Nothing is running." in out) }
        cli("stop").let { (code, _, err) -> assertTrue(err, code == 2 && "--all" in err) }
        cli("stop", "Plain 1", "--all").let { (code, _, err) -> assertTrue(err, code == 2) }
        val gate = CountDownLatch(1)
        fa.gate = gate
        assertEquals(202, api("POST", "syncs/run-all").statusCode())
        val running = atWork()
        val (code, out, err) = cli("stop", "--all")
        assertTrue(out + err, code == 0 && "5 syncs" in out)
        gate.countDown()
        idle()
        neverStarted(all - running.toSet())
        // Said by the API as it is of a multi sync's.
        val run = Json.parseToJsonElement(api("GET", "syncs/${(all - running.toSet())[0]}/runs").body()).jsonObject["runs"]!!.jsonArray.first().jsonObject
        assertEquals("true true", run["stopped"]!!.jsonPrimitive.content + " " + run["ok"]!!.jsonPrimitive.content)
        // Not the name of a sync to change or delete.
        assertTrue(api("DELETE", "syncs/stop-all").statusCode() in 400..499)
    }

    /** "run --all --wait" while someone presses Stop all: it ends, and says so. It waited six hours for the ones that never started. */
    @Test fun aCommandThatWaitsForTheRunEndsWithTheStop() {
        val gate = CountDownLatch(1)
        fa.gate = gate
        var end: Triple<Int, String, String>? = null
        val waiting = Thread { end = cli("run", "--all", "--wait") }.apply { isDaemon = true; start() }
        val running = atWork()
        assertEquals(303, post("/syncs/stop-all").statusCode())
        gate.countDown()
        idle()
        waiting.join(15_000)
        val (code, out, err) = end ?: throw AssertionError("still waiting")
        assertEquals(out + err, 1, code)
        assertEquals(out, 3, Regex("stopped before it started").findAll(out).count())
        assertEquals(2, running.size)
        // One by its name, stopped while it waits: the same.
        val again = CountDownLatch(1)
        fa.gate = again
        env.store.data.jobs.take(2).forEach { runner.start(it) }
        atWork()
        end = null
        val one = Thread { end = cli("run", "p5", "--wait") }.apply { isDaemon = true; start() }
        waitUntil("p5 waits") { runner.isRunning("p5") }
        assertEquals(200, api("POST", "syncs/p5/stop").statusCode())
        again.countDown()
        one.join(15_000)
        assertEquals("${end?.second}${end?.third}", 1, (end ?: throw AssertionError("still waiting")).first)
    }
}
