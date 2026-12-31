package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.PlayHistory
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/** The monthly copies of a personal server's play counts on Desktop and Docker: the daily look, the page, the API, the command line. */
class PlayHistoryServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val home = object : SubsonicProvider() {
        var asked = 0
        var plays = 5
        override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted {
            asked++
            return Listening.Counted(listOf(Listening.Play(Track("a", "Very private song", listOf("Band")), plays)), all = true)
        }
    }

    @Before fun start() {
        Log.reset()
        Features.v2 = true
        data = tmp.newFolder("data")
        Providers.install(emptyList(), singletons = listOf(home))
        env = ServerEnv(data, Strings.load(null), "https://songport.example.org")
        env.store.updateSettings { it.copy(connectors = listOf(home.id), connectorsInit = true) }
        Providers.configure(emptyMap(), emptyMap(), listOf(home.id))
        env.tokens.set(home.id, Tokens(accessToken = "t", userName = "anna", extra = mapOf("url" to "https://music.example.org")))
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
    }

    @After fun stop() {
        server.stop(0)
        runner.stop()
        LocalKey.reset()
        Features.v2 = Features.START
        Providers.configure(emptyMap(), emptyMap(), emptyList())
        installServerConnectors()
    }

    private fun tick(day: String, hour: Int = 9) = runBlocking {
        runner.tick(LocalDate.parse(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), begin = {})
        runner.playHistory?.join()
    }
    private fun days() = PlayHistory.copies(env, home).map { it.day }

    private fun request(method: String, path: String, body: String?, type: String, authorization: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", authorization).header("Content-Type", type).header("Origin", base)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun page(path: String) = request("GET", path, null, "text/html", auth).body()
    private fun post(form: String) = request("POST", "/settings", form, "application/x-www-form-urlencoded", auth).statusCode()
    private fun api(method: String, path: String, body: String? = null) = Json.parseToJsonElement(request(method, "/api/v1/$path", body, "application/json", "Bearer $token").body()).jsonObject
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return code to (out.toString("UTF-8") + err.toString("UTF-8"))
    }

    @Test fun theDailyLookTakesACopyOnceAMonth() {
        tick("2027-01-01")
        assertEquals(listOf("2027-01-01"), days())
        tick("2027-01-01", 10); tick("2027-01-02"); tick("2027-01-31")
        assertEquals("not twice in the month", 1, home.asked)
        tick("2027-02-01")
        assertEquals(listOf("2027-01-01", "2027-02-01"), days())
        env.store.updateSettings { it.copy(playHistory = false) }
        tick("2027-03-01")
        assertEquals("off: nothing is read", 2, home.asked)
        assertEquals("and the copies stay", 2, days().size)
    }

    @Test fun thePageHasTheSwitchAndDeletesTheCopies() {
        val before = page("/settings")
        assertTrue(before, before.contains("""name="playHistory" checked"""))
        assertFalse("nothing to delete yet", before.contains("play-history-delete"))
        tick("2027-01-01")
        val with = page("/settings")
        assertTrue(with, with.contains("""name="action" value="play-history-delete""""))
        assertTrue(with, Regex("""onsubmit="return confirm\([^"]*made again""").containsMatchIn(with))
        assertTrue(page("/tools/hopback").contains("Counts kept since Jan 1, 2027"))
        assertEquals(303, post("action=play-history"))
        assertFalse(env.store.data.settings.playHistory)
        assertEquals(303, post("action=play-history-delete"))
        assertEquals(0, PlayHistory.count(env))
        assertFalse(page("/tools/hopback").contains("Counts kept since"))
        assertEquals(303, post("action=play-history&playHistory=on"))
        assertTrue(env.store.data.settings.playHistory)
    }

    @Test fun theApiAndTheCommandLine() {
        tick("2027-01-01")
        val s = api("GET", "settings")
        assertEquals("true", s["playHistory"]!!.jsonPrimitive.content)
        assertEquals("1", s["playHistoryCopies"]!!.jsonPrimitive.content)
        assertEquals("false", api("PATCH", "settings", """{"playHistory":false}""")["playHistory"]!!.jsonPrimitive.content)
        api("PATCH", "settings", """{"theme":"dark"}""")
        assertFalse(env.store.data.settings.playHistory)
        cli("play-counts", "on").let { (code, text) -> assertEquals(text, 0, code); assertTrue(text, "on. Copies kept: 1" in text) }
        assertTrue(env.store.data.settings.playHistory)
        cli("play-counts", "delete").let { (code, text) -> assertEquals(text, 2, code) }
        assertEquals(1, PlayHistory.count(env))
        cli("play-counts", "delete", "--yes").let { (code, text) -> assertEquals(text, 0, code) }
        assertEquals("0", api("DELETE", "settings/playHistory/copies")["deleted"]!!.jsonPrimitive.content)
    }

    /** A copy of six weeks ago: the last month and the longer periods are offered, and count what was played since it. */
    @Test fun hopbackTellsThePeriodOnceACopyIsOldEnough() {
        ServerWrapped.details = { null }
        fun periods() = api("GET", "hopback")["sources"]!!.jsonArray.map { it.jsonObject }.single { it["source"]!!.jsonPrimitive.content == "subsonic" }["periods"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("all"), periods())
        page("/tools/hopback").let {
            assertFalse("no period to choose where all time is all there is", it.contains("""name="period""""))
            assertTrue(it, it.contains("""data-periods="all" data-first="All time""""))
        }
        val then = LocalDate.now().minusDays(42)
        assertEquals("before there were copies nothing is taken", 0, runBlocking { PlayHistory.look(env, LocalDate.of(2026, 11, 30)) })
        val stored = PlayHistory.Copy(then.toString(), "subsonic", PlayHistory.account(env, home)!!, true, listOf(PlayHistory.Song("a", 3, listOf("Band"), "Very private song")))
        val file = File(File(data, PlayHistory.DIR), "${then}_subsonic_${stored.account}.json.gz").apply { parentFile.mkdirs() }
        java.util.zip.GZIPOutputStream(file.outputStream()).use { it.write(Json.encodeToString(PlayHistory.Copy.serializer(), stored).toByteArray()) }
        assertEquals(listOf("all", "month", "half_year", "year"), periods())
        page("/tools/hopback").let {
            for (k in listOf("month", "half_year", "year", "all")) assertTrue(k, it.contains("""name="period" value="$k""""))
            assertTrue(it.contains("""data-periods="all month half_year year""""))
        }
        val month = api("POST", "hopback", """{"source":"subsonic","period":"month"}""")
        assertEquals(month.toString(), then.toString(), month["since"]!!.jsonPrimitive.content)
        assertEquals("2", month["plays"]!!.jsonPrimitive.content)
        assertTrue(month["from"]!!.jsonPrimitive.content, " · since " in month["from"]!!.jsonPrimitive.content)
        val all = api("POST", "hopback", """{"source":"subsonic"}""")
        assertEquals(listOf("5", "all", ""), listOf("plays", "period", "since").map { all[it]!!.jsonPrimitive.content })
    }

    @Test fun theSongsAreInNoLogAndNoReport() {
        tick("2027-01-01")
        val report = request("GET", "/api/v1/diagnostics?names=true", null, "application/json", "Bearer $token")
        assertEquals(200, report.statusCode())
        assertTrue(report.body(), "a copy of the plays of 1 songs" in report.body())
        assertFalse("Very private" in report.body())
        assertTrue(File(data, "songport.log").takeIf { it.isFile }?.readText().orEmpty().let { "Very private" !in it && "anna" !in it })
    }
}
