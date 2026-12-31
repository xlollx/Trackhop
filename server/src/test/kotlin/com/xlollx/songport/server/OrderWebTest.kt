package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Reorder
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

/** A playlist put in order on Desktop and Docker: the page, the API, the command line and MCP, against a real server. */
class OrderWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var data: java.io.File
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    /** Moves songs one by one; [moves] false: a service without a way to do it. */
    private class Mem(override val serviceId: String, val moves: Boolean) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        var writes = 0
        override val displayName = serviceId.replaceFirstChar { it.uppercase() }
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val canReorder get() = moves
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, "List $id", t.size) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = throw IllegalStateException()
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
        /** Moves the service still makes before it says no. */
        var left = Int.MAX_VALUE
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) = synchronized(lists) {
            Reorder.moves(current.map { it.id }, ordered.map { it.id }).forEach { (from, to) -> if (left-- <= 0) throw IllegalStateException("no more"); lists[playlistId]!!.let { it.add(to, it.removeAt(from)) } }
        }
    }

    private val mem = Mem("mem", true)
    private val still = Mem("still", false)
    private fun t(id: String, title: String, year: Int = 0) = Track(id, title, listOf("Band"), "Album", 200_000, year = year)

    @Before fun start() {
        // Connectors as any other: the pages list only the ones of Services.
        Providers.install(listOf(mem, still).map { p -> Providers.Factory(p.serviceId) { p } })
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("mem", "still"), connectorsInit = true) }
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        mem.lists["a/b"] = mutableListOf(t("c", "Cinder", 2001), t("a", "Amber"), t("d", "Dune", 1980), t("b", "Birch <1>", 2020))
        still.lists["s"] = mutableListOf(t("b", "B"), t("a", "A"))
    }

    @After fun stop() { server.stop(0); LocalKey.reset(); installServerConnectors() }

    private fun ids() = synchronized(mem.lists) { mem.lists["a/b"]!!.joinToString("") { it.id } }
    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString())
    private fun api(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8")
    }
    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError(what); Thread.sleep(50) }
    }
    private fun ended(task: String): String { until("the task never ended") { "<progress" !in page(task).body() }; return page(task).body() }
    /** The fields of the form with the button that writes. */
    private fun form(html: String) = Regex("""<input type="hidden" name="(\w+)" value="([^"]*)">""").findAll(html.substringAfter("</ol>")).associate { it.groupValues[1] to it.groupValues[2] }

    private val here = "/playlists/mem/a%2Fb/order"

    @Test fun thePageShowsTheOrderThenDoesItThenUndoesIt() {
        assertTrue("$here\"" in page("/playlists/mem/a%2Fb").body())
        val first = page(here).body()
        assertTrue(first, "by=title" in first)
        assertFalse("nothing is chosen for the person", "<ol>" in first)
        assertFalse("no tempo is known here", "by=tempo" in first)
        val shown = page("$here?by=title").body()
        assertTrue(shown, shown.indexOf("Amber") < shown.indexOf("Birch &lt;1&gt;") && shown.indexOf("Birch") < shown.indexOf("Cinder"))
        val round = page("$here?by=title&back=on").body()
        assertTrue("the box as a browser sends it", round.indexOf("Dune") < round.indexOf("Cinder") && "name=\"back\" checked" in round)
        assertEquals("looking changes nothing", "cadb", ids())
        val done = page(here, form(shown))
        assertEquals(303, done.statusCode())
        val said = ended(done.headers().firstValue("Location").get())
        assertTrue(said, env.text("order_done", "List a/b") in said)
        assertEquals("abcd", ids())
        assertTrue(env.text("order_same") in page("$here?by=title").body())
        val undo = page(here, mapOf("action" to "undo"))
        ended(undo.headers().firstValue("Location").get())
        assertEquals("cadb", ids())
        assertFalse("name=\"action\" value=\"undo\"" in page(here).body())
        assertEquals("only moves", 0, mem.writes)
    }

    @Test fun aPlaylistThatChangedMeanwhileIsShownAgain() {
        val shown = form(page("$here?by=title").body())
        synchronized(mem.lists) { mem.lists["a/b"]!! += t("e", "Ember") }
        val r = page(here, shown)
        assertTrue(r.headers().firstValue("Location").get(), "err=" in r.headers().firstValue("Location").get())
        assertEquals("cadbe", ids())
    }

    @Test fun whereSongsCannotBeMovedItIsOffWithTheReason() {
        val html = page("/playlists/still/s/order?by=title").body()
        assertTrue(html, Html.h(env.text("order_off_none", "Still")) in html)
        assertFalse("<ol>" in html); assertFalse("href=\"/playlists/still/s/order?by" in html)
        val (code, o) = api("GET", "services/still/playlists/s/order")
        assertEquals(200, code); assertEquals(env.text("order_off_none", "Still"), o.s("problem"))
        assertTrue(o["orders"]!!.jsonArray.none { it.jsonObject.s("possible") == "true" })
        assertEquals(409, api("POST", "services/still/playlists/s/order", """{"by":"title"}""").first)
        assertEquals(1, cli("order", "still", "s", "title", "--yes").first)
        assertEquals("ba", still.lists["s"]!!.joinToString("") { it.id })
    }

    @Test fun theApiPreviewsDoesAndUndoes() {
        val at = "services/mem/playlists/a%2Fb/order"
        val (_, choices) = api("GET", at)
        assertFalse("by" in choices)
        assertEquals(env.text("order_off_tempo", "Mem"), choices["orders"]!!.jsonArray.map { it.jsonObject }.first { it.s("by") == "tempo" }.s("why"))
        val (_, p) = api("GET", "$at?by=year&backwards=true")
        assertEquals(listOf("b", "c", "d", "a"), p["first"]!!.jsonArray.map { it.jsonObject.s("id") })
        assertEquals("1", p.s("unknown"))
        assertEquals(400, api("GET", "$at?by=length").first); assertEquals(400, api("POST", at, "{}").first)
        assertEquals("another order than the one seen", 409, api("POST", at, """{"by":"title","seen":"${p.s("seen")}"}""").first)
        val (code, task) = api("POST", at, """{"by":"year","backwards":true,"seen":"${p.s("seen")}"}""")
        assertEquals(202, code)
        until("never ended") { api("GET", "tasks/${task.s("task")}").second.s("done") == "true" }
        assertEquals("bcda", ids())
        assertTrue("undo" in api("GET", at).second)
        val back = api("POST", "$at/undo").second.s("task")
        until("never ended") { api("GET", "tasks/$back").second.s("done") == "true" }
        assertEquals("cadb", ids())
        assertEquals(409, api("POST", "$at/undo").first)
        assertEquals(405, api("GET", "$at/undo").first); assertEquals(404, api("GET", "services/mem/playlists/none/order").first)
    }

    @Test fun theCommandLineAndMcpSayItBeforeTheyDoIt() {
        val (_, seen) = cli("order", "mem", "List a/b", "title")
        assertTrue(seen, "  1  Band - Amber" in seen && "--yes" in seen)
        assertEquals("cadb", ids())
        val (_, shuffle) = cli("order", "mem", "a/b", "shuffle")
        val seed = Regex("--seed (\\d+)").find(shuffle)!!.groupValues[1]
        val wanted = Regex("""\d  Band - (\w)""").findAll(shuffle).joinToString("") { it.groupValues[1].lowercase() }
        assertEquals(0, cli("order", "mem", "a/b", "shuffle", "--seed", seed, "--yes", "--wait").first)
        assertEquals("the order it showed", wanted, ids())
        val client = Cli.Client(base, token)
        fun mcp(tool: String, args: String) = Mcp.run(client, Mcp.callFor(tool, Json.parseToJsonElement(args) as JsonObject)).toString()
        assertTrue("Birch" in mcp("preview_playlist_order", """{"service":"mem","playlist":"a/b","by":"title","backwards":"true"}"""))
        mcp("order_playlist", """{"service":"mem","playlist":"a/b","by":"title"}""")
        until("MCP did not put it in order") { ids() == "abcd" }
        assertEquals(2, cli("order", "mem").first)
    }

    /** Stopped half way, the shuffle that goes on is the same one: from the page, the API and the command line, and one Undo is enough. */
    @Test fun aShuffleThatStoppedGoesOnWithItsOwnNumber() {
        mem.lists["a/b"] = (0 until 12).map { t("s$it", "Song $it") }.toMutableList()
        val before = ids()
        mem.left = 2
        val (_, said) = cli("order", "mem", "a/b", "shuffle", "--yes", "--wait")
        val seed = Regex("--seed (\\d+)").find(said)!!.groupValues[1]
        assertTrue(ids() != before)
        assertEquals(seed, api("GET", "services/mem/playlists/a%2Fb/order?by=shuffle").second.s("seed"))
        assertTrue("name=\"seed\" value=\"$seed\"" in page("$here?by=shuffle").body())
        mem.left = Int.MAX_VALUE
        assertTrue("--seed $seed" in cli("order", "mem", "a/b", "shuffle", "--yes", "--wait").second)
        assertEquals("0", api("GET", "services/mem/playlists/a%2Fb/order?by=shuffle&seed=$seed").second.s("moves"))
        assertTrue("done: the next one draws its own", api("GET", "services/mem/playlists/a%2Fb/order?by=shuffle").second.s("seed") != seed)
        assertEquals(0, cli("order", "mem", "a/b", "undo", "--wait").first)
        assertEquals(before, ids())
    }

    @Test fun aSyncThatWouldPutItsOrderBackIsSaidAndTurnedOffWhenAsked() {
        still.lists["src"] = mutableListOf(t("x", "X"))
        env.store.upsertJob(SyncJob("j", "Morning", PlaylistRef("still", "src", "Src"), PlaylistRef("mem", "a/b", "List a/b"), keepOrder = true, everyMinutes = 60))
        val html = page("$here?by=title").body()
        assertTrue(html, "Morning" in html && "name=\"pause\" checked" in html)
        assertEquals("back", api("GET", "services/mem/playlists/a%2Fb/order").second["syncs"]!!.jsonArray.single().jsonObject.s("effect"))
        val (_, said) = cli("order", "mem", "a/b", "title", "--yes", "--pause", "--wait")
        assertTrue(said, "Morning" in said)
        assertEquals("abcd", ids())
        assertFalse(env.store.data.syncs.single().enabled)
    }
}
