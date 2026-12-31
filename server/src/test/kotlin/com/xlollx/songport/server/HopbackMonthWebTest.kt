package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.ListeningExport
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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

/** Under a Hopback: the month before, its songs as a playlist, the way to the lifetime stats and back; the monthly notice. */
class HopbackMonthWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private var before = 1100

    @Before fun start() {
        Features.v2 = true
        data = tmp.newFolder("data")
        installServerConnectors()
        BuildDefaults.values = emptyMap()
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        ServerWrapped.details = { null }
        val plays = (1..12).map { Listening.Play(Track("t$it", "Song <$it>", listOf("Band $it"), year = 2001), 100 - it) }
        ServerWrapped.fake = ServerWrapped.Fake(listOf(Listening.Source.LASTFM to LastFmProvider())) { _, p ->
            Listening.fromCounts(plays).copy(totalPlays = 1234, playsExact = true, playsBefore = if (p == Listening.Period.MONTH) before else 0, topBefore = "Band Z & Co")
        }
    }

    @After fun stop() {
        server.stop(0)
        LocalKey.reset()
        ServerWrapped.fake = null
        Features.v2 = Features.START
    }

    private fun api(method: String, path: String, body: String? = null): Pair<Int, JsonObject> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to Json.parseToJsonElement(r.body()).jsonObject
    }
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private fun page(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    private fun post(path: String, vararg form: Pair<String, String>) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, Charsets.UTF_8)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return code to (out.toString("UTF-8") + err.toString("UTF-8"))
    }
    private fun make(period: String = "month") = api("POST", "hopback", """{"source":"lastfm","period":"$period"}""").second.s("id")!!
    private fun files() = LocalFilesProvider.dir(env).listFiles().orEmpty().map { it.name }.filter { it.endsWith(".csv") }

    @Test fun theMonthStandsNextToTheOneBefore() {
        val id = make()
        val change = api("GET", "hopback/$id").second["change"]!!.jsonObject
        assertEquals(listOf("1234", "1100", "134", "Band Z & Co"), listOf("plays", "playsBefore", "difference", "topArtistBefore").map { change.s(it) })
        val html = page("/tools/hopback/$id")
        assertTrue(html, "Compared with the month before" in html && "(+134)" in html && "Band Z &amp; Co" in html)
        assertTrue(cli("hopback", "show").second, "The month before: 1100 plays (+134), top artist: Band Z & Co" in cli("hopback", "show").second)
        before = 2000
        assertTrue("(−766)" in page("/tools/hopback/${make()}"))
    }

    @Test fun nothingIsComparedWithoutTheMonthBefore() {
        val year = make("year")
        before = 0
        for (id in listOf(year, make())) {
            assertEquals(JsonNull, api("GET", "hopback/$id").second["change"])
            assertFalse("hb-before" in page("/tools/hopback/$id"))
            assertFalse("month before" in cli("hopback", "show", id).second)
        }
    }

    @Test fun itsSongsBecomeAPlaylist() {
        val id = make()
        val html = page("/tools/hopback/$id")
        assertTrue(html, "The 12 songs you played most" in html && """action="/tools/hopback/$id/playlist"""" in html)
        val songs = api("GET", "hopback/$id/songs").second
        assertEquals(12, songs["songs"]!!.jsonArray.size)
        assertTrue(songs.s("name")!!, songs.s("name")!!.startsWith("Hopback · Last month · "))
        // The page's form: a File playlist when it is picked, a refusal for a service that is not there.
        val saved = post("/tools/hopback/$id/playlist", "to" to LocalFilesProvider.id)
        assertEquals(303, saved.statusCode())
        assertTrue(saved.headers().firstValue("Location").get().startsWith("/connectors/csv?ok="))
        assertTrue("err=" in post("/tools/hopback/$id/playlist", "to" to "nowhere").headers().firstValue("Location").get())
        assertEquals(1, files().size)
        assertEquals((1..12).map { "Song <$it>" }, runBlocking { LocalFilesProvider.tracks(env, files().single().removeSuffix(".csv")) }.map { it.title })
        // The API and the command line.
        val (code, r) = api("POST", "hopback/latest/playlist", """{"name":"My month"}""")
        assertEquals(200, code)
        assertEquals("My month", r.s("file")); assertEquals(JsonNull, r["transfer"])
        assertEquals(400, api("POST", "hopback/latest/playlist", """{"to":"nowhere"}""").first)
        val (c, text) = cli("hopback", "playlist", "--name", "From here")
        assertEquals(text, 0, c)
        assertTrue(text, "From here" in text)
        assertTrue(cli("hopback", "songs").second, "  1. Band 1 - Song <1>" in cli("hopback", "songs").second)
        assertTrue("save_hopback_playlist" in Mcp.toolNames)
        val (ok, said) = Mcp.run(Cli.Client(base, token), Mcp.callFor("save_hopback_playlist", buildJsonObject { put("name", "By the assistant") }))
        assertTrue(said, ok && "By the assistant.csv" in files())
        assertEquals(4, files().size)
    }

    @Test fun aHopbackMadeBeforeSaysToMakeANewOneAndADeletedOneTakesItsSongs() {
        val id = make()
        env.keyValues("hopbacksongs").clear()
        val html = page("/tools/hopback/$id")
        assertTrue("Make a new one to save them" in html); assertFalse("id=\"hb-songs\"" in html)
        assertEquals(409, api("POST", "hopback/$id/playlist", "{}").first)
        val other = make()
        assertEquals(12, HopbackMonth.songs(env, other).size)
        api("DELETE", "hopback/$other")
        assertTrue(HopbackMonth.songs(env, other).isEmpty())
    }

    @Test fun aSongOrAnArtistIsLeftOutFromItsRowAndPutBack() {
        val id = make()
        assertTrue("These figures: Last.fm · " in page("/tools/hopback/$id") && " · plays counted" in cli("hopback", "show").second)
        assertTrue(page("/tools/hopback/$id"), "Leave this song out of my Hopback" in page("/tools/hopback/$id"))
        val out = post("/tools/hopback/left-out", "from" to id, "artist" to "Band 1", "title" to "Song <1>")
        assertEquals(303, out.statusCode())
        assertTrue(out.headers().firstValue("Location").get().startsWith("/tools/hopback/$id?ok="))
        // The figures, the songs to save and the ones made later: without it.
        assertEquals("Song <2>", api("GET", "hopback/$id").second["topTracks"]!!.jsonArray[0].jsonObject.s("title"))
        assertEquals("1135", api("GET", "hopback/$id").second.s("plays"))
        assertEquals(11, api("GET", "hopback/$id/songs").second["songs"]!!.jsonArray.size)
        assertEquals("1135", api("GET", "hopback/${make()}").second.s("plays"))
        assertTrue("id=\"hb-left\"" in page("/tools/hopback/$id"))
        // The API, the command line and an assistant.
        assertEquals(400, api("POST", "hopback/left-out", """{"title":"x"}""").first)
        assertEquals(2, api("POST", "hopback/left-out", """{"artist":"Band 2"}""").second["leftOut"]!!.jsonArray.size)
        val list = cli("hopback", "left-out").second
        assertTrue(list, "Band 1 - Song <1>" in list && "Band 2 (every song)" in list)
        val (ok, said) = Mcp.run(Cli.Client(base, token), Mcp.callFor("leave_out_of_hopback", buildJsonObject { put("artist", "Band 3") }))
        assertTrue(said, ok && "Band 3" in said)
        assertTrue(cli("hopback", "put-back", com.xlollx.songport.sync.HopbackLeftOut.Entry("Band 3").id).second.let { "Band 2" in it && "Band 3" !in it })
        assertEquals(404, api("DELETE", "hopback/left-out/nothing").first)
        com.xlollx.songport.sync.HopbackLeftOut.list(env).forEach { post("/tools/hopback/left-out", "from" to "lifetime", "back" to it.id) }
        assertEquals("1234", api("GET", "hopback/$id").second.s("plays"))
        assertFalse("id=\"hb-left\"" in page("/tools/hopback/$id"))
    }

    @Test fun theLifetimeStatsHaveACardAndTheirRowsLeaveOutToo() {
        assertEquals(404, client.send(HttpRequest.newBuilder(URI("$base/tools/lifetime/card.png")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofByteArray()).statusCode())
        val b = ListeningExport.Builder()
        repeat(5) { b.add(ListeningExport.Play(1_700_000_000_000 + it, 60_000, "Rain", "Kids <Band>", source = ListeningExport.Source.SPOTIFY)) }
        b.add(ListeningExport.Play(1_700_000_100_000, 60_000, "Song", "Band A", source = ListeningExport.Source.SPOTIFY))
        ListeningExport.keep(env, b.build())
        val png = client.send(HttpRequest.newBuilder(URI("$base/tools/lifetime/card.png")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(200, png.statusCode())
        assertEquals(1080, javax.imageio.ImageIO.read(png.body().inputStream()).width)
        assertTrue("Kids &lt;Band&gt;" in page("/tools/lifetime"))
        val out = post("/tools/hopback/left-out", "from" to "lifetime", "artist" to "Kids <Band>")
        assertTrue(out.headers().firstValue("Location").get().startsWith("/tools/lifetime?ok="))
        val html = page("/tools/lifetime")
        assertFalse(html, "Rain" in html)
        assertTrue("its totals say that they are the whole file's", "id=\"lt-whole\"" in html)
        assertTrue("the way to put it back", "id=\"hb-left\"" in html && "Kids &lt;Band&gt;" in html)
        assertEquals("the file's sums stay", 6, ListeningExport.kept(env)!!.plays)
    }

    @Test fun theTwoPagesPointAtEachOther() {
        assertTrue("""href="/tools/lifetime"""" in page("/tools/hopback/${make()}"))
        assertTrue("""href="/tools/hopback"""" in page("/tools/lifetime"))
    }

    private fun some(clock: Int = 5): ListeningExport.Stats {
        val b = ListeningExport.Builder(java.time.ZoneOffset.UTC)
        repeat(clock) { b.add(ListeningExport.Play(1_500_000_000_000 + it, 7_200_000, "Rain", "Band A", source = ListeningExport.Source.SPOTIFY)) }
        repeat(2) { b.add(ListeningExport.Play(1_700_000_000_000 + it, 3_600_000, "Sun <3", "Band B", source = ListeningExport.Source.SPOTIFY)) }
        return b.build().also { ListeningExport.keep(env, it) }
    }

    @Test fun theLifetimePageIsTheAppsWithNoFile() {
        val html = page("/tools/lifetime")
        assertTrue(html, "<title>Lifetime stats" in html && "All-time stats" !in html)
        assertTrue("the three steps", """class="lt-note"""" in html && "2. When the mail arrives, download the .zip." in html)
        for (url in listOf(ListeningExport.HOW_SPOTIFY, ListeningExport.HOW_YOUTUBE, ListeningExport.HOW_DEEZER, ListeningExport.HOW_APPLE))
            assertTrue(url, Regex("""<li><a href="${Regex.escape(url)}"[^>]*><span>[^<]+</span><b>How to request it</b>""").containsMatchIn(html))
        assertTrue("Open the .zip file" in html && "It stays on your Trackhop" in html)
        assertFalse("nothing of the figures", "lt-tiles\"" in html || "Forget these statistics" in html)
    }

    @Test fun theLifetimePageIsTheAppsWithFigures() {
        some()
        val html = page("/tools/lifetime")
        // In the app's order: since when, the tiles, the hours of the day, the artists, the songs, the years, what to do.
        val order = listOf("From 2017 to today · Spotify", """class="lt-tiles"""", "When you listen", "Your artists of all time", "Top songs", "Story card", "All-time playlist", "Send to ListenBrainz", "Open another file", "Forget these statistics", "/tools/hopback\"")
        order.map { html.indexOf(it) }.let { at -> assertTrue("$at", at.all { it > 0 } && at == at.sorted()) }
        assertTrue("side by side", """<p><b>12</b><span>hours</span></p><p><b>2</b><span>artists</span></p><p><b>2</b><span>songs</span></p>""" in html)
        assertTrue("the hour nobody listened in keeps a stub", """style="height:3%"""" in html && """style="height:100%"""" in html)
        assertTrue("the newest year first", html.indexOf("<b>2023</b>") in 1 until html.indexOf("<b>2017</b>"))
        assertTrue("Sun &lt;3" in html)
        assertFalse("not asked for", "Niche" in html.substringBefore("How niche"))
        ListeningExport.keep(env, some().copy(obscurity = 63))
        assertTrue("<p><b>63</b><span>niche</span></p>" in page("/tools/lifetime"))
    }

    @Test fun itsPlaylistIsTheSourceOfANewSync() {
        some()
        val to = post("/tools/lifetime", "action" to "playlist").headers().firstValue("Location").get()
        val file = files().single().removeSuffix(".csv")
        assertEquals("/syncs/new?src=csv&srcPlaylist=" + URLEncoder.encode(file, Charsets.UTF_8), to)
        val home = object : com.xlollx.songport.providers.SubsonicProvider() { override fun isConnected(ctx: com.xlollx.songport.platform.Env) = true }
        try {
            com.xlollx.songport.providers.Providers.install(emptyList(), singletons = listOf(home, LocalFilesProvider))
            env.store.updateSettings { it.copy(connectors = listOf(home.id), connectorsInit = true) }
            assertTrue(page(to), file in page(to))
        } finally { installServerConnectors() }
        assertEquals(listOf("Rain", "Sun <3"), runBlocking { LocalFilesProvider.tracks(env, file) }.map { it.title })
        assertTrue(post("/tools/lifetime", "action" to "forget").headers().firstValue("Location").get().startsWith("/tools/lifetime?ok="))
        assertTrue("""class="lt-note"""" in page("/tools/lifetime"))
    }

    @Test fun theServicesAreRoundTiles() {
        val card = page("/tools/hopback/${make()}").substringAfter("id=\"hb-songs\"").substringBefore("</form>")
        assertFalse(card, "<select" in card)
        assertTrue("one only is picked already, as in the app", Regex("""<label class="tile-s"><input class="sr" type="radio" name="to" value="csv" required checked>""").containsMatchIn(card))
    }

    // ------------------------------------------------------------------ the monthly notice

    private fun at(month: Int, day: Int, hour: Int = 11) =
        java.time.LocalDateTime.of(2027, month, day, hour, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun theMonthlyNoticeIsOffUntilTurnedOnEverywhereTheSame() {
        fun on() = env.store.data.settings.hopbackNotice
        assertFalse(on())
        assertTrue(page("/tools/hopback"), Regex("""<input type="checkbox" name="notice" onchange""").containsMatchIn(page("/tools/hopback")))
        assertTrue(post("/tools/hopback/notice", "notice" to "on").headers().firstValue("Location").get().let { it.startsWith("/tools/hopback?ok=") && it.endsWith("#hb-notice") })
        assertTrue(on() && """name="notice" checked""" in page("/tools/hopback"))
        post("/tools/hopback/notice"); assertFalse(on())
        assertEquals("true", api("PATCH", "settings", """{"hopbackNotice":true}""").second.s("hopbackNotice")); assertTrue(on())
        assertTrue(cli("hopback", "notice", "off").second, "off." in cli("hopback", "notice").second); assertFalse(on())
        val (ok, said) = Mcp.run(Cli.Client(base, token), Mcp.callFor("change_setting", buildJsonObject { put("key", "hopbackNotice"); put("value", "true") }))
        assertTrue(said, ok && on())
        assertEquals(2, cli("hopback", "notice", "maybe").first)
    }

    @Test fun theMonthlyNoticeIsToldOnceAndLeadsToHopback() {
        val runner = Runner(env)
        fun told() = com.xlollx.songport.notify.NotifyHistory.of(env).entries.value.filter { it.kind == "hopback" }
        fun tick(t: Long) = runBlocking { runner.tick(t, beginGroup = {}, begin = {}) }
        try {
            tick(at(2, 1)); Thread.sleep(200)
            assertEquals("off", 0, told().size)
            com.xlollx.songport.sync.HopbackNotice.turn(env, true, java.time.LocalDateTime.of(2027, 1, 20, 9, 0))
            tick(at(2, 1, hour = 8)); tick(at(2, 1)); tick(at(2, 1)); tick(at(2, 2))
            val end = System.currentTimeMillis() + 10_000
            while (told().isEmpty() && System.currentTimeMillis() < end) Thread.sleep(20)
            Thread.sleep(200)
            val e = told().single()
            assertEquals("Hopback · January", e.title)
            assertEquals("/tools/hopback", NotifyPages.url(e.target))
        } finally { runner.stop() }
    }
}
