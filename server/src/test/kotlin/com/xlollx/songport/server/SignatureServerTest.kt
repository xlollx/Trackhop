package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Synced with Trackhop" in the descriptions (SignatureWeb.kt): the card on Settings, the API's key, the
 * removal as a task from the page, the API and the command line, and "Check now" through the API.
 */
class SignatureServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** A service that lets Trackhop read and change the description of a playlist, in memory. */
    private class Described : MusicProvider {
        val descriptions = LinkedHashMap<String, String>()
        /** A read waits for this while it is set: a removal that is still running. */
        @Volatile var hold: CountDownLatch? = null
        /** Counted down by the first read. */
        val reading = CountDownLatch(1)
        override val serviceId = "described"
        override val displayName = "Described"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val searchParallelism = 1
        override val canSetDescription: Boolean get() = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(descriptions) { descriptions.keys.map { Playlist(it, it, 0) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = emptyList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
            synchronized(descriptions) { descriptions[name] = description }
            return Playlist(name, name, 0)
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {}
        override suspend fun playlistDescription(ctx: Env, playlistId: String): String? {
            reading.countDown()
            hold?.await(20, TimeUnit.SECONDS)
            return synchronized(descriptions) { descriptions[playlistId] }
        }
        override suspend fun setDescription(ctx: Env, playlistId: String, description: String) {
            synchronized(descriptions) { descriptions[playlistId] = description }
        }
        fun of(id: String): String? = synchronized(descriptions) { descriptions[id] }
    }

    private val described = Described()

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        Providers.testDoubles = listOf(described)
        env = ServerEnv(data, Strings.load(null), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
        Providers.testDoubles = emptyList()
        Updates.reset()
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, form: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun JsonObject.text(k: String): String? = this[k]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content

    private fun waitFor(task: String) {
        val deadline = System.currentTimeMillis() + 30_000
        while (obj(api("GET", "tasks/$task").body()).text("done") != "true" && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertEquals("true", obj(api("GET", "tasks/$task").body()).text("done"))
    }

    private fun job(id: String, playlist: String) =
        SyncJob("job-$id", "Sync $id", PlaylistRef("csv", "In", "In"), PlaylistRef(described.id, playlist, playlist))

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return code to (out.toString("UTF-8") + err.toString("UTF-8")).replace("\r\n", "\n")
    }

    // ---- The setting -----------------------------------------------------------------------------

    @Test fun theCardIsOnByDefaultAndItsSwitchSavesTheSetting() {
        val page = get("/settings").body()
        assertTrue(page, page.contains("""id="signature""""))
        assertTrue(page, page.contains("""<input type="checkbox" name="signature" checked>"""))
        // The app's own words: the name of the setting, its one line, the removal.
        assertTrue(page, page.contains("Add &#39;Synced with Trackhop&#39; to playlist descriptions"))
        assertTrue(page, page.contains("A last line on the playlists Trackhop writes to"))
        assertTrue(page, page.contains("Remove the sentence from my playlists"))
        // The removal asks first: one click is not enough to change playlists on a service.
        assertTrue(page, page.contains("""name="action" value="signature-remove""""))
        assertTrue(page, Regex("""<form method="post" action="/settings" class="inline" onsubmit="return confirm\([^"]*Synced with Trackhop[^"]*stops adding it""").containsMatchIn(page))

        assertEquals(303, post("/settings", "action=signature").statusCode())
        assertFalse(env.store.data.settings.descriptionSignature)
        assertFalse(get("/settings").body().contains("""name="signature" checked"""))
        assertEquals(303, post("/settings", "action=signature&signature=on").statusCode())
        assertTrue(env.store.data.settings.descriptionSignature)
        assertTrue(get("/settings").body().contains("""<input type="checkbox" name="signature" checked>"""))
    }

    @Test fun theApiShowsAndChangesTheSettingAndOtherChangesLeaveItAlone() {
        assertEquals("true", obj(api("GET", "settings").body()).text("descriptionSignature"))
        val off = api("PATCH", "settings", """{"descriptionSignature":false}""")
        assertEquals(off.body(), 200, off.statusCode())
        assertEquals("false", obj(off.body()).text("descriptionSignature"))
        assertFalse(env.store.data.settings.descriptionSignature)
        assertEquals(200, api("PATCH", "settings", """{"theme":"dark"}""").statusCode())
        assertFalse(env.store.data.settings.descriptionSignature)
        assertEquals(200, api("PATCH", "settings", """{"descriptionSignature":true}""").statusCode())
        assertTrue(env.store.data.settings.descriptionSignature)
        // The calls are in the description of the API (and, by ApiCallsTest, in the guide), with the key named.
        val calls = ApiDocs.CALLS
        assertTrue(calls.single { it.method == "POST" && it.path == "/settings/descriptionSignature/remove" }.summary.contains("descriptionSignature in PATCH /settings"))
        assertTrue(calls.any { it.method == "POST" && it.path == "/updates/check" })
    }

    // ---- Taking the sentence off -------------------------------------------------------------------

    @Test fun theRemovalTakesOnlyTheLastLineOffAndTurnsTheSettingOff() {
        described.descriptions["A"] = "Road trip songs\n\nSynced with Trackhop"
        described.descriptions["B"] = "Synced with Trackhop"
        described.descriptions["C"] = "Written by hand"
        described.descriptions["D"] = "Synced with Trackhop, I call this my sentence.\nMore text."
        for (id in listOf("A", "B", "C", "D")) env.store.upsertJob(job(id, id))
        val started = api("POST", "settings/descriptionSignature/remove")
        assertEquals(started.body(), 202, started.statusCode())
        val task = obj(started.body()).text("task")!!
        waitFor(task)
        assertNull(obj(api("GET", "tasks/$task").body()).text("error"))
        // Only the line at the end is gone; a description that was only the line is emptied; the others are as they were.
        assertEquals("Road trip songs", described.of("A"))
        assertEquals("", described.of("B"))
        assertEquals("Written by hand", described.of("C"))
        assertEquals("Synced with Trackhop, I call this my sentence.\nMore text.", described.of("D"))
        // And it stops adding the sentence.
        assertFalse(env.store.data.settings.descriptionSignature)
        // The task's page says what it came to.
        val page = get("/tools/task/$task").body()
        assertTrue(page, page.contains("Removed from 2 playlists"))
    }

    @Test fun aSecondRemovalWhileOneRunsIsRefusedBothOnThePageAndInTheApi() {
        described.descriptions["A"] = "Mine\n\nSynced with Trackhop"
        env.store.upsertJob(job("A", "A"))
        val gate = CountDownLatch(1)
        described.hold = gate
        try {
            val first = api("POST", "settings/descriptionSignature/remove")
            assertEquals(first.body(), 202, first.statusCode())
            assertTrue("the removal began", described.reading.await(10, TimeUnit.SECONDS))
            val second = api("POST", "settings/descriptionSignature/remove")
            assertEquals(second.body(), 409, second.statusCode())
            val page = post("/settings", "action=signature-remove")
            assertEquals(303, page.statusCode())
            assertTrue(page.headers().firstValue("Location").get(), page.headers().firstValue("Location").get().startsWith("/settings?err="))
            gate.countDown()
            waitFor(obj(first.body()).text("task")!!)
        } finally {
            gate.countDown()
        }
        assertEquals("Mine", described.of("A"))
    }

    @Test fun theRemovalFromThePageStartsATaskAndTheCommandLineTurnsItOnAndOffAndFollowsIt() {
        described.descriptions["A"] = "Mine\n\nSynced with Trackhop"
        env.store.upsertJob(job("A", "A"))
        val page = post("/settings", "action=signature-remove")
        assertEquals(303, page.statusCode())
        val where = page.headers().firstValue("Location").get()
        assertTrue(where, where.startsWith("/tools/task/"))
        waitFor(where.substringAfterLast('/'))
        assertEquals("Mine", described.of("A"))

        // The command line: say it is off (the removal turned it off), turn it on, off and on again.
        val (stateCode, state) = cli("signature")
        assertEquals(state, 0, stateCode)
        assertTrue(state, state.contains(": off."))
        assertEquals(0, cli("signature", "on").first)
        assertTrue(env.store.data.settings.descriptionSignature)
        assertTrue(cli("signature").second, cli("signature").second.contains(": on."))
        assertEquals(0, cli("signature", "off").first)
        assertFalse(env.store.data.settings.descriptionSignature)
        assertEquals(0, cli("settings", "set", "descriptionSignature", "true").first)
        assertTrue(env.store.data.settings.descriptionSignature)
        assertEquals(2, cli("signature", "sideways").first)

        // And take the line off once more, waiting for the end.
        described.descriptions["A"] = "Mine\n\nSynced with Trackhop"
        val (code, text) = cli("signature", "remove", "--wait")
        assertEquals(text, 0, code)
        assertTrue(text, text.contains("Done."))
        assertEquals("Mine", described.of("A"))
        assertFalse(env.store.data.settings.descriptionSignature)
        // Without --wait it only says it started.
        described.descriptions["A"] = "Mine\n\nSynced with Trackhop"
        val (startedCode, started) = cli("signature", "remove")
        assertEquals(started, 0, startedCode)
        assertTrue(started, started.contains("started (trackhop task "))
        val deadline = System.currentTimeMillis() + 20_000
        while (described.of("A") != "Mine" && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertEquals("Mine", described.of("A"))
    }

    // ---- Check now -------------------------------------------------------------------------------

    @Test fun checkNowAsksGitHubAtOnceAndSaysWhatItFound() {
        val status = java.util.concurrent.atomic.AtomicInteger(200)
        val github = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val releases = """[{"tag_name":"server-v0.7.1","draft":false,"prerelease":true,"html_url":"https://github.com/xlollx/Trackhop/releases/tag/server-v0.7.1"}]"""
        github.createContext("/") { ex ->
            val bytes = if (status.get() == 200) releases.toByteArray() else ByteArray(0)
            ex.sendResponseHeaders(status.get(), if (bytes.isEmpty()) -1 else bytes.size.toLong())
            ex.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
        github.start()
        try {
            // Where nothing checks for updates (not the admin's engine), the call is refused.
            Updates.reset()
            assertEquals(403, api("POST", "updates/check").statusCode())

            Updates.configure(env.dataDir, "0.7.0", Html.Edition.SERVER, emptyMap())
            Updates.api = "http://127.0.0.1:${github.address.port}/releases"
            val found = api("POST", "updates/check")
            assertEquals(found.body(), 200, found.statusCode())
            val j = obj(found.body())
            assertEquals("true", j.text("answered"))
            assertEquals("0.7.0", j.text("version"))
            assertEquals("0.7.1", j.text("latest"))
            assertEquals("https://github.com/xlollx/Trackhop/releases/tag/server-v0.7.1", j.text("url"))
            assertTrue(j.text("checkedAt")!!.toLong() > 0)

            // GitHub that does not answer: said so, nothing changes.
            status.set(403)
            assertEquals("false", obj(api("POST", "updates/check").body()).text("answered"))

            // The check turned off: it is not made, and the answer says how to turn it on.
            Updates.setEnabled(false)
            val off = api("POST", "updates/check")
            assertEquals(off.body(), 409, off.statusCode())
            assertTrue(off.body(), off.body().contains("updatesCheck"))
        } finally {
            github.stop(0)
        }
    }
}
