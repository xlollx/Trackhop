package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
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
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Tools › Statistics on a real server: the API's token, a real run kept with the numbers of /metrics, the page, the command line, an assistant. */
class StatisticsWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Before fun start() {
        data = tmp.newFolder("data")
        installServerConnectors()
        // The English texts, as a server shows them.
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        LocalKey.write(data, server.address.port)
        File(data, "csv").mkdirs()
        File(data, "csv/Road trip.csv").writeText("title,artist\nSong One,Band A\nSong Two,Band B\n")
        env.store.upsertJob(SyncJob("j1", "Road trip", PlaylistRef(LocalFilesProvider.id, "Road trip", "Road trip"), PlaylistRef(LocalFilesProvider.id, null, "Road trip copy")))
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
    }

    private fun api(path: String, auth: String? = null, method: String = "GET") = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).apply { auth?.let { header("Authorization", it) } }
            .method(method, HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun page(path: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return code to out.toString("UTF-8") + err.toString("UTF-8")
    }

    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun JsonObject.n(k: String) = this[k]!!.jsonPrimitive.int

    @Test fun theCallsWantTheTokenAsEveryOther() {
        // No token made yet: the API is off.
        assertEquals(403, api("statistics").statusCode())
        val token = Api.newToken(env)
        assertEquals(401, api("statistics").statusCode())
        assertEquals(401, api("statistics", "Bearer nope").statusCode())
        assertEquals(401, api("statistics/runs", "Bearer nope").statusCode())
        val ok = api("statistics", "Bearer $token")
        assertEquals(ok.body(), 200, ok.statusCode())
        val o = obj(ok.body())
        assertEquals(30, o["buckets"]!!.jsonArray.size)
        assertEquals("day", o["step"]!!.jsonPrimitive.content)
        assertEquals(RunHistory.KEEP_DAYS, o["kept"]!!.jsonObject.n("days"))
        assertEquals(200, api("statistics/runs", "Bearer $token").statusCode())
        // Wrong asks.
        assertEquals(400, api("statistics?days=0", "Bearer $token").statusCode())
        assertEquals(400, api("statistics?days=many", "Bearer $token").statusCode())
        assertEquals(404, api("statistics?sync=nope", "Bearer $token").statusCode())
        assertEquals(400, api("statistics/runs?since=someday", "Bearer $token").statusCode())
        assertEquals(405, api("statistics", "Bearer $token", "POST").statusCode())
        assertTrue(api("statistics/other", "Bearer $token").body().contains("Unknown call"))
    }

    @Test fun aRealRunIsKeptWithTheNumbersOfTheMetrics() {
        val token = Api.newToken(env)
        val (code, text) = cli("run", "Road trip", "--wait")
        assertEquals(text, 0, code)
        val e = RunHistory.of(env).entries().single()
        assertTrue(e.ok)
        assertEquals(2, e.added)
        assertEquals(2, e.sourceTracks)
        // The same numbers as the metrics' for the sync's last run.
        val metrics = api("metrics", "Bearer $token").body()
        for ((name, value) in listOf("last_ok" to 1, "last_added" to e.added, "last_removed" to e.removed, "last_not_found" to e.notFound, "source_tracks" to e.sourceTracks)) {
            assertTrue("$name: $metrics", metrics.contains("trackhop_sync_$name{id=\"j1\",name=\"Road trip\"} $value\n"))
        }
        val s = obj(api("statistics?days=7&sync=j1", "Bearer $token").body())
        val totals = s["totals"]!!.jsonObject
        assertEquals(listOf(1, 1, 0, 2, 0, 2), listOf("runs", "ok", "failed", "added", "notFound", "sourceTracks").map { totals.n(it) })
        assertEquals("Road trip", s["syncs"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        val runs = obj(api("statistics/runs?sync=j1&since=1d", "Bearer $token").body())
        assertEquals(1, runs.n("total"))
        val run = runs["runs"]!!.jsonArray.single().jsonObject
        assertEquals(e.id, run["id"]!!.jsonPrimitive.content)
        assertEquals(2, run.n("added"))
        assertTrue(run["ok"]!!.jsonPrimitive.boolean)
        // A second run: two runs, whatever it found to do.
        assertEquals(0, cli("run", "Road trip", "--wait").first)
        assertEquals(2, RunHistory.of(env).entries().sumOf { it.runs })
    }

    @Test fun thePageDrawsTheChartsWithTheirNumbers() {
        val empty = page("/tools/statistics")
        assertEquals(200, empty.statusCode())
        assertTrue(empty.body(), empty.body().contains("No sync has run yet"))
        assertTrue(page("/tools").body().contains("href=\"/tools/statistics\""))
        val now = System.currentTimeMillis()
        val h = RunHistory.of(env)
        h.record(SyncReport("r1", "j1", "Road trip", now - 2 * day, 5_000, sourceCount = 20, added = 3, unmatched = listOf("Band - Lost")), now)
        h.record(SyncReport("r2", "j1", "Road trip", now - day, 5_000, error = "Spotify refused the request"), now)
        // A sync deleted since: it counts up to its last run (a moment ago, so today whatever the hour).
        h.record(SyncReport("r3", "gone", "Old mix", now - 1_000, 500, sourceCount = 10, removed = 2), now)
        val body = page("/tools/statistics").body()
        assertEquals(3, Regex("<svg class=\"viz\"").findAll(body).count())
        // A column per day of the 30, in each chart, with its text.
        assertEquals(90, Regex("<g class=\"col\">").findAll(body).count())
        assertTrue(body, body.contains("3 added, 0 removed"))
        assertTrue(body, body.contains("Fail most often") && body.contains("1 of 2 runs failed (50%)") && body.contains("Last error: Spotify refused the request"))
        assertTrue(body, body.contains("href=\"/syncs/j1\"") && body.contains("Old mix <span class=\"muted\">(deleted)</span>"))
        assertTrue(body, body.contains("The numbers as a table"))
        // Not found now: Road trip's 1 of 20 and Old mix's 0 of 10.
        assertTrue(body, body.contains("1 of 30 tracks"))
        // A year: week by week; one sync only.
        val year = page("/tools/statistics?days=365&sync=j1").body()
        assertTrue(year.contains("One bar per 7 days."))
        assertEquals(52 * 3, Regex("<g class=\"col\">").findAll(year).count())
        assertFalse(year.contains("Old mix"))
        // A period that is not offered is the default one.
        assertTrue(page("/tools/statistics?days=12").body().contains("aria-current=\"true\">30 days"))
    }

    @Test fun theCommandLineAndAnAssistantReadTheSame() {
        val now = System.currentTimeMillis()
        val h = RunHistory.of(env)
        h.record(SyncReport("r1", "j1", "Road trip", now - day, 5_000, sourceCount = 20, added = 3, unmatched = listOf("Band - Lost")), now)
        h.record(SyncReport("r2", "j1", "Road trip", now - hour, 5_000, error = "Spotify refused the request"), now)
        val (code, text) = cli("statistics", "--days", "7")
        assertEquals(text, 0, code)
        assertTrue(text, text.contains("2 runs, 1 failed") && text.contains("+3 -0 tracks"))
        assertTrue(text, text.contains("Not found now: 1 of 20 tracks (5.0%)"))
        assertTrue(text, text.contains("Fail most often:") && text.contains("Road trip: 1 of 2 runs failed, the last 1 in a row") && text.contains("last error: Spotify refused the request"))
        val json = obj(cli("--json", "statistics", "--sync", "Road trip").second)
        assertEquals("j1", json["sync"]!!.jsonPrimitive.content)
        assertEquals(30, json["buckets"]!!.jsonArray.size)
        val (c2, runs) = cli("statistics", "runs", "Road trip", "--limit", "1")
        assertEquals(runs, 0, c2)
        assertTrue(runs, runs.contains("FAILED: Spotify refused the request") && runs.contains("(2 in all: --offset 1 for the next)"))
        assertTrue(cli("help", "statistics").second.contains("statistics runs"))

        val out = ByteArrayOutputStream()
        val (url, key) = LocalKey.read(data)!!
        val call = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"get_sync_statistics","arguments":{"days":7,"sync":"road trip"}}}"""
        Mcp.serveStdio(call.byteInputStream().bufferedReader(), PrintStream(out, true, "UTF-8"), "test") { Cli.Client(url, key) }
        val result = obj(out.toString("UTF-8").lines().first { it.isNotBlank() })["result"]!!.jsonObject
        assertFalse(result.toString(), result["isError"]!!.jsonPrimitive.boolean)
        val answer = obj(result["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(listOf("j1"), answer["failing"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(7, answer["buckets"]!!.jsonArray.size)
    }

    @Test fun withoutTheApiAllowedThereIsNoHistoryToRead() {
        // A person of a shared server whose admin did not allow the API.
        server.stop(0)
        val limited = ServerEnv(tmp.newFolder("limited"), Strings(emptyMap()), "http://127.0.0.1", permissions = emptySet())
        server = Web(limited, Runner(limited), Auth(limited), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        val token = Api.newToken(limited)
        assertEquals(403, api("statistics", "Bearer $token").statusCode())
        assertEquals(403, api("statistics/runs", "Bearer $token").statusCode())
    }
}
