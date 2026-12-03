package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.sync.SyncEngine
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
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/**
 * The blocklist and "Only clean / Only explicit" on Desktop and Docker, as in the app: the page
 * (Settings › Blocklist, a sync's matching), the API and the command line, all on the same list and
 * the same option, and a run that says what it left out.
 */
class BlocklistServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        File(data, "csv").mkdirs()
        File(data, "csv/In.csv").writeText("title,artist\nSong,Band\nOther Song,Other Band\nDuet (feat. Other Band),Band\n")
        File(data, "csv/Out.csv").writeText("title,artist\n")
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
    }

    private class Answer(val code: Int, val text: String) {
        val obj: JsonObject get() = Json.parseToJsonElement(text).jsonObject
    }

    private fun call(method: String, path: String, body: String? = null): Answer {
        val res = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return Answer(res.statusCode(), res.body())
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).GET().build(), HttpResponse.BodyHandlers.ofString())

    private fun post(path: String, vararg fields: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString(fields.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private class Ran(val code: Int, val out: String, val err: String) {
        override fun toString() = "code $code\nout: $out\nerr: $err"
    }

    private fun cli(vararg args: String): Ran {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return Ran(code, out.toString("UTF-8").replace("\r\n", "\n"), err.toString("UTF-8").replace("\r\n", "\n"))
    }

    private fun lines() = env.store.data.settings.blocklist.map { it.toString() }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content

    // ------------------------------------------------------------------ the blocklist

    @Test fun theApiAddsListsAndTakesOff() {
        assertEquals("0", call("GET", "blocklist").obj.s("count"))
        val one = call("POST", "blocklist", """{"artist": "Other Band"}""")
        assertEquals(one.text, 201, one.code)
        assertEquals("1", one.obj.s("added"))
        val more = call("POST", "blocklist", """{"lines": ["other band", "Band - Song", "  "]}""")
        assertEquals("1", more.obj.s("added"))
        assertEquals(listOf("Other Band", "Band - Song"), lines())
        val list = call("GET", "blocklist").obj
        val song = list["entries"]!!.jsonArray[1].jsonObject
        assertEquals("song", song.s("kind"))
        assertEquals("Song", song.s("title"))
        assertEquals("2", song.s("n"))
        assertEquals(400, call("POST", "blocklist", """{"lines": [" "]}""").code)
        // Off by its number, or by its line.
        assertEquals(200, call("DELETE", "blocklist/2").code)
        assertEquals(200, call("DELETE", "blocklist/" + enc("other band").replace("+", "%20")).code)
        assertTrue(lines().isEmpty())
        assertEquals(404, call("DELETE", "blocklist/7").code)
    }

    @Test fun theAiSwitchIsOffUntilTurnedOn() {
        assertFalse(env.store.data.settings.skipAiArtists)
        val off = get("/settings/blocklist").body()
        assertTrue(off.contains("id=\"ai-skip\""))
        assertTrue(off.contains("value=\"1\""))
        assertFalse(off.contains("id=\"notai\""))
        assertEquals(303, post("/settings/blocklist", "action" to "ai", "on" to "1").statusCode())
        assertTrue(env.store.data.settings.skipAiArtists)
        assertTrue(get("/settings/blocklist").body().contains("id=\"notai\""))
        post("/settings/blocklist", "action" to "notai", "artist" to "The Velvet Echoes")
        assertEquals(listOf("velvet echoes"), env.store.data.settings.aiNotAi)
        post("/settings/blocklist", "action" to "notai-rm", "artist" to "velvet echoes")
        assertTrue(env.store.data.settings.aiNotAi.isEmpty())
        post("/settings/blocklist", "action" to "ai", "on" to "0")
        assertFalse(env.store.data.settings.skipAiArtists)
    }

    @Test fun thePageAddsAndRemoves() {
        assertTrue(get("/settings").body().contains("/settings/blocklist"))
        val added = post("/settings/blocklist", "action" to "add", "lines" to "Other Band\nBand - Song\n")
        assertEquals(303, added.statusCode())
        assertEquals(listOf("Other Band", "Band - Song"), lines())
        val page = get("/settings/blocklist").body()
        assertTrue(page.contains("Other Band") && page.contains("blocklist_all_songs"))
        post("/settings/blocklist", "action" to "remove", "entry" to "1")
        assertEquals(listOf("Band - Song"), lines())
        assertTrue(get("/settings").body().contains("blocklist_summary"))
    }

    @Test fun theCommandLineToo() {
        assertTrue(cli("blocklist").out.contains("Nothing blocked"))
        val r = cli("blocklist", "add", "Other", "Band")
        assertEquals(r.toString(), 0, r.code)
        assertTrue(r.out.contains("Blocked: Other Band"))
        assertTrue(cli("blocklist", "add", "Band - Song").out.contains("Blocked"))
        assertTrue(cli("blocklist", "add", "other band").out.contains("Already"))
        val list = cli("blocklist").out
        assertTrue(list, list.contains("1. Other Band  (all their songs)") && list.contains("2. Band - Song"))
        assertTrue(cli("blocklist", "rm", "1").out.contains("Taken off: Other Band"))
        assertEquals(listOf("Band - Song"), lines())
        assertTrue(Cli.COMMANDS.any { it.name == "blocklist" })
    }

    @Test fun aRunLeavesBlockedSongsOutAndSaysHowMany() = runBlocking {
        call("POST", "blocklist", """{"artist": "Other Band"}""")
        val job = SyncJob("b", "Blocked", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Out", "Out")).also { env.store.upsertJob(it) }
        val r = SyncEngine(env).run(job)
        assertEquals(r.error, 1, r.added)
        assertEquals(2, r.blocked)
        val run = Api.run(r)
        assertEquals("2", run.s("blocked"))
        assertTrue(run["notes"]!!.jsonArray.any { it.jsonPrimitive.content.startsWith("note_blocked") })
        assertFalse(File(data, "csv/Out.csv").readText().contains("Other Band"))
    }

    // ------------------------------------------------------------------ only clean / only explicit

    @Test fun onlyThatVersionThroughTheApiThePageAndTheCommandLine() {
        env.store.upsertJob(SyncJob("v", "Kids", PlaylistRef("csv", "In", "In"), PlaylistRef("csv", "Out", "Out")))
        val edited = call("PATCH", "syncs/v", """{"policy": {"explicit": "clean", "explicitOnly": true}}""")
        assertEquals(edited.text, 200, edited.code)
        assertEquals(MatchPolicy(explicit = -1, explicitOnly = true), env.store.job("v")!!.policy)
        assertEquals("true", edited.obj["policy"]!!.jsonObject.s("explicitOnly"))
        assertEquals("true", edited.obj["matching"]!!.jsonObject.s("explicitOnly"))

        // The page's matching: the box, ticked, and taken off.
        assertTrue(get("/syncs/v").body().contains("name=\"explicitOnly\" checked"))
        post("/syncs/v/schedule", "name" to "Kids", "every" to "1440", "at" to "09:00", "changes" to "add", "matching" to "1", "strictness" to "0", "explicit" to "-1")
        assertFalse(env.store.job("v")!!.policy.explicitOnly)
        post("/syncs/v/schedule", "name" to "Kids", "every" to "1440", "at" to "09:00", "changes" to "add", "matching" to "1", "strictness" to "0", "explicit" to "1", "explicitOnly" to "on")
        assertEquals(MatchPolicy(explicit = 1, explicitOnly = true), env.store.job("v")!!.policy)

        val r = cli("edit", "Kids", "--no-explicit-only")
        assertEquals(r.toString(), 0, r.code)
        assertFalse(env.store.job("v")!!.policy.explicitOnly)
        assertEquals(0, cli("edit", "Kids", "--explicit", "clean", "--explicit-only").code)
        assertEquals(MatchPolicy(explicit = -1, explicitOnly = true), env.store.job("v")!!.policy)
        assertEquals(2, cli("edit", "Kids", "--explicit-only", "--no-explicit-only").code)
    }
}
