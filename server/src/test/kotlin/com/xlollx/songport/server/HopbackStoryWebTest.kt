package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/**
 * Hopback as a story on the page (HopbackStory): the page of one Hopback carries the story's model and
 * scripts and, for a browser without scripts, the plain list; its files are served, its covers go through
 * the server (only the Hopback's own, by number), and it can be deleted from the page and the API.
 */
class HopbackStoryWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val fetched = Collections.synchronizedList(ArrayList<String>())

    @Before fun start() {
        Features.v2 = true
        val data = tmp.newFolder("data")
        installServerConnectors()
        BuildDefaults.values = emptyMap()
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        ServerWrapped.details = { null }
        HopbackStory.fetch = { url -> fetched += url; HopbackStory.Picture(byteArrayOf(1, 2, 3, url.length.toByte()), "image/jpeg") }
    }

    @After fun stop() {
        server.stop(0)
        ServerWrapped.fake = null
        HopbackStory.fetch = { null }
        Features.v2 = Features.START
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
    private fun page(path: String) = String(get(path).body(), Charsets.UTF_8)
    private fun post(path: String, form: Map<String, String> = emptyMap()) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { "${URLEncoder.encode(it.key, Charsets.UTF_8)}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" })).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun api(method: String, path: String, body: String? = null): Pair<Int, String> {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return r.statusCode() to r.body()
    }

    private fun play(title: String, artist: String, plays: Int, year: Int = 2001) =
        Listening.Play(Track("$title|$artist", title, listOf(artist), year = year), plays, "https://img.example/$title.jpg")

    private fun lastFm(plays: List<Listening.Play>) {
        ServerWrapped.fake = ServerWrapped.Fake(listOf(Listening.Source.LASTFM to LastFmProvider())) { _, _ ->
            Listening.fromCounts(plays).copy(totalPlays = plays.sumOf { it.plays })
        }
    }

    private fun make(): String {
        val (code, text) = api("POST", "hopback", """{"source":"lastfm","period":"year"}""")
        assertEquals(text, 200, code)
        return Json.parseToJsonElement(text).jsonObject["id"]!!.jsonPrimitive.content
    }

    private fun model(html: String): JsonObject {
        val json = Regex("""<script type="application/json" id="hb-model">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)!!.groupValues[1]
        return Json.parseToJsonElement(json).jsonObject
    }

    @Test fun aHopbackPageCarriesTheStoryAndThePlainListWithoutScripts() {
        lastFm((1..8).map { play("Song $it", if (it % 2 == 0) "Band A" else "Band B", 100 - it, 1990 + it) })
        val id = make()
        val html = page("/tools/hopback/$id")
        // The story: its style, its script, its model, the place it goes.
        assertTrue(html.contains("""<link rel="stylesheet" href="/hopback/hopback-story.css">"""))
        assertTrue(html.contains("""<script type="module" src="/hopback/hopback-server.js"></script>"""))
        assertTrue(html.contains("""<div id="hb-story""""))
        assertTrue(html.contains("""<a id="hb-base" href="/tools/hopback/$id/" hidden></a>"""))
        // Without scripts: the plain list, with the figures and the drawn card.
        val list = html.substringAfter("""<div id="hb-list">""").substringBefore("""<script""")
        assertTrue(list, list.contains("Band B") && list.contains("TOP SONGS") && list.contains("card.png"))
        // "Make a new one" pinned at the top, Delete below.
        assertTrue(html.indexOf("Make a new one") < html.indexOf("""<div id="hb-story"""))
        assertTrue(html.contains("""action="/tools/hopback/$id/delete""""))
        // The model: listening, plays per artist, the songs, the covers as this server's own addresses.
        val m = model(html)
        assertEquals("true", m["listening"]!!.jsonPrimitive.content)
        assertEquals("The last 12 months of your plays on Last.fm", m["what"]!!.jsonPrimitive.content)
        assertEquals("Last.fm · last 12 months", m["periodLine"]!!.jsonPrimitive.content)
        // The plays are the top songs' added up, not every play of the year: no plays a day, no share of them.
        assertEquals(0, m["days"]!!.jsonPrimitive.int)
        assertNull(m["share"])
        val top = m["topArtists"]!!.jsonArray[0].jsonObject
        assertEquals("Band B", top["name"]!!.jsonPrimitive.content)
        assertEquals("plays", top["unit"]!!.jsonPrimitive.content)
        assertEquals(99 + 97 + 95 + 93, top["count"]!!.jsonPrimitive.int)
        // The artist's picture is their most played song's.
        val songs = m["topSongs"]!!.jsonArray.map { it.jsonObject }
        assertEquals(songs.first { it["artist"]!!.jsonPrimitive.content == "Band B" }["cover"], top["cover"])
        assertTrue(top["cover"]!!.jsonPrimitive.content.matches(Regex("cover/\\d+")))
        assertEquals(env.text("hopback_subtitle"), m["strings"]!!.jsonObject["subtitle"]!!.jsonPrimitive.content)
    }

    @Test fun exactPlaysTellTheShareAndTheDayAndTheDiscoveriesAreKept() {
        val plays = (1..8).map { play("Song $it", "Band ${"ABCDEFGH"[it - 1]}", 100 - it, 1990 + it) }
        ServerWrapped.fake = ServerWrapped.Fake(listOf(Listening.Source.LASTFM to LastFmProvider())) { _, _ ->
            // Last.fm's own count of every play, and the artists of the year before: A and B were heard then.
            Listening.fromCounts(plays).copy(totalPlays = 3_650, before = setOf(Matcher.normalizeArtist("Band A"), Matcher.normalizeArtist("Band B")), playsExact = true)
        }
        val id = make()
        val m = model(page("/tools/hopback/$id"))
        assertEquals(365, m["days"]!!.jsonPrimitive.int)
        // The needle's picks in the deck's order, No. 1 never first, as the app shows them.
        val w = ServerWrapped.find(env, id)!!
        val needle = m["needle"]!!.jsonArray.map { it.jsonPrimitive.int }
        assertEquals(HopbackDeck.needlePicks(w).map { p -> w.topArtists.indexOf(p) }, needle)
        assertEquals(listOf(0, 1, 2), needle.sorted())
        assertTrue(needle.toString(), needle[0] != 0)
        assertEquals(id, m["id"]!!.jsonPrimitive.content)
        // Band A's 99 plays out of 3,650: about 1 in every 37.
        assertEquals(37, Math.round(1 / m["share"]!!.jsonPrimitive.double).toInt())
        assertEquals(listOf("Band C", "Band D", "Band E"), m["discoveries"]!!.jsonArray.map { it.jsonPrimitive.content })
        // Each artist has a cover of their own song (Wrapped.Artist.cover), through this server.
        val covers = m["topArtists"]!!.jsonArray.map { it.jsonObject["cover"]!!.jsonPrimitive.content }
        assertTrue(covers.toString(), covers.all { it.matches(Regex("cover/\\d+")) } && covers.distinct().size == covers.size)
    }

    @Test fun theStorysFilesAreServedAndTheyAreTheSitesOwn() {
        val js = get("/hopback/hopback-story.js")
        assertEquals(200, js.statusCode())
        assertTrue(js.headers().firstValue("Content-Type").get().startsWith("text/javascript"))
        assertTrue(String(js.body()).contains("export function mount"))
        assertEquals("font/woff2", get("/hopback/hopback-outfit.woff2").headers().firstValue("Content-Type").get())
        assertEquals("font/woff2", get("/hopback/hopback-caveat.woff2").headers().firstValue("Content-Type").get())
        assertEquals(200, get("/hopback/hopback-caveat-OFL.txt").statusCode())
        assertEquals(200, get("/hopback/hopback-server.js").statusCode())
        assertTrue(String(get("/hopback/hopback-story.css").body()).contains("@font-face"))
        for (bad in listOf("/hopback/nope.js", "/hopback/..%2FWeb.kt", "/hopback/")) assertEquals(bad, 404, get(bad).statusCode())
        // The same bytes as the site's (docs/assets/tools/): one story, two places. Run from server/.
        val site = File("../docs/assets/tools")
        assumeTrue(site.isDirectory)
        for (name in HopbackStory.ASSETS.keys - setOf("hopback-server.js", "hopback-make.js")) {
            assertArrayEquals("$name differs from docs/assets/tools/$name: copy it over", File(site, name).readBytes(), HopbackStory.asset(name))
        }
    }

    @Test fun coversGoThroughTheServerOnlyTheHopbacksOwn() {
        lastFm(listOf(play("Hit", "Band A", 40), play("Other", "Band B", 20)))
        val id = make()
        val urls = HopbackStory.coverUrls(ServerWrapped.find(env, id)!!)
        assertTrue(urls.toString(), urls.isNotEmpty() && urls.all { it.startsWith("https://img.example/") })
        val r = get("/tools/hopback/$id/cover/0")
        assertEquals(200, r.statusCode())
        assertEquals("image/jpeg", r.headers().firstValue("Content-Type").get())
        assertEquals(listOf(urls[0]), fetched.distinct())
        // Asked again: from memory.
        get("/tools/hopback/$id/cover/0")
        assertEquals(1, fetched.size)
        assertEquals(404, get("/tools/hopback/$id/cover/${urls.size}").statusCode())
        assertEquals(404, get("/tools/hopback/$id/cover/x").statusCode())
        assertEquals(404, get("/tools/hopback/nope/cover/0").statusCode())
    }

    @Test fun aHopbackIsDeletedFromThePageAndTheApi() {
        lastFm(listOf(play("Hit", "Band A", 40)))
        val one = make()
        val two = make()
        assertTrue(page("/tools/hopback").contains("""action="/tools/hopback/$one/delete""""))
        val r = post("/tools/hopback/$one/delete")
        assertEquals(303, r.statusCode())
        assertEquals(listOf(two), env.store.data.wrapped.map { it.id })
        assertEquals(404, get("/tools/hopback/$one").statusCode())
        assertEquals(404, client.send(HttpRequest.newBuilder(URI("$base/tools/hopback/$two/delete")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        assertEquals(200, api("DELETE", "hopback/$two").first)
        assertEquals(404, api("DELETE", "hopback/$two").first)
        assertTrue(env.store.data.wrapped.isEmpty())
    }

    @Test fun aLibraryHopbackCountsSongsAndTheModelCannotCloseItsScript() {
        val kkbox = com.xlollx.songport.providers.KkboxProvider()
        ServerWrapped.fake = ServerWrapped.Fake(
            emptyList(), libraries = listOf(kkbox),
            library = { listOf(Track("a", "One", listOf("</script><b>Band K")), Track("b", "Two", listOf("</script><b>Band K")), Track("c", "Three", listOf("Band L"))) },
        ) { _, _ -> Listening.Report(emptyList()) }
        val (code, text) = api("POST", "hopback", """{"source":"${kkbox.serviceId}"}""")
        assertEquals(text, 200, code)
        val id = Json.parseToJsonElement(text).jsonObject["id"]!!.jsonPrimitive.content
        val html = page("/tools/hopback/$id")
        assertFalse(html, html.contains("</script><b>"))
        assertFalse(html, html.contains("plays<"))
        val m = model(html)
        assertEquals("false", m["listening"]!!.jsonPrimitive.content)
        val top = m["topArtists"]!!.jsonArray[0].jsonObject
        assertEquals("</script><b>Band K", top["name"]!!.jsonPrimitive.content)
        assertEquals("songs", top["unit"]!!.jsonPrimitive.content)
        assertEquals(2, top["count"]!!.jsonPrimitive.int)
        assertTrue(m["what"]!!.jsonPrimitive.content.startsWith("Your playlists and liked songs on "))
    }

    @Test fun makingOneLeadsToItsStory() {
        lastFm(listOf(play("Hit", "Band A", 40)))
        val r = post("/tools/hopback", mapOf("source" to "lastfm", "period" to "year"))
        assertEquals(303, r.statusCode())
        val task = r.headers().firstValue("Location").get()
        var html = ""
        for (i in 0 until 50) { html = page(task); if (html.contains("hb-open")) break; Thread.sleep(100) }
        val id = env.store.data.wrapped.first().id
        assertTrue(html, html.contains("""id="hb-open" href="/tools/hopback/$id""""))
    }

    @Test fun anAllTimeHopbackPrintsAllTimeWhereTheYearGoes() {
        ServerWrapped.fake = ServerWrapped.Fake(listOf(Listening.Source.JELLYFIN to JellyfinProvider())) { _, _ -> Listening.fromCounts(listOf(play("Hit", "Band A", 40))) }
        val (code, text) = api("POST", "hopback", """{"source":"jellyfin"}""")
        assertEquals(text, 200, code)
        val m = model(page("/tools/hopback/latest"))
        assertEquals(env.text("discover_wrapped_period_all"), m["span"]!!.jsonPrimitive.content)
        // A period of its own: the year, as before.
        lastFm(listOf(play("Hit", "Band A", 40)))
        assertNull(model(page("/tools/hopback/${make()}"))["span"])
    }

    /** A Jellyfin server with [played] songs played, read by its real connector. */
    private fun jellyfin(played: Int, use: (Listening.Report, List<Int>) -> Unit) {
        val jf = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        jf.createContext("/") { ex ->
            val q = ex.requestURI.query.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            val from = q["StartIndex"]?.toInt() ?: 0
            val body = if (ex.requestURI.path == "/Users/AuthenticateByName") """{"AccessToken":"tok","User":{"Id":"u1"}}"""
            else (from until minOf(from + (q["Limit"]?.toInt() ?: 0), played)).joinToString(",", """{"Items":[""", "]}") {
                """{"Id":"i$it","Name":"Song $it","Artists":["Artist ${it % 70}"],"UserData":{"PlayCount":2}}"""
            }
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        jf.start()
        try {
            val p = JellyfinProvider()
            val seen = ArrayList<Int>()
            val report = runBlocking {
                p.login(env, "http://127.0.0.1:${jf.address.port}", "admin", "pw")
                ServerListening.read(env, Listening.Source.JELLYFIN, p, Listening.Period.ALL) { seen += it }
            }
            use(report, seen)
        } finally { jf.stop(0) }
    }

    @Test fun aServersReportCountsEverySongPlayedOrSaysNoTotals() {
        jellyfin(620) { r, seen ->
            assertEquals(listOf(620, 70, 1240), listOf(r.totalTracks, r.totalArtists, r.totalPlays))
            assertTrue(r.countsExact)
            assertEquals(listOf(500, 620), seen)
        }
        jellyfin(Listening.MAX_PLAYED + 200) { r, _ ->
            assertFalse(r.countsExact)
            ServerWrapped.fake = ServerWrapped.Fake(listOf(Listening.Source.JELLYFIN to JellyfinProvider())) { _, _ -> r }
            val made = Json.parseToJsonElement(api("POST", "hopback", """{"source":"jellyfin"}""").second).jsonObject
            assertEquals("false", made["countsExact"]!!.jsonPrimitive.content)
            val html = page("/tools/hopback/latest")
            val m = model(html)
            assertEquals(listOf(0, 0, 0), listOf("plays", "songs", "artists").map { m[it]!!.jsonPrimitive.int })
            assertFalse(html, html.contains("different artists"))
        }
    }

    @Test
    fun theModelTellsOnlyRealCountsAndPlainTitles() {
        // A ranking (Spotify's top 50): its length is no count of different songs or artists.
        val ranking = Wrapped.Saved(
            id = "r", madeAt = 1, year = 2026, trackCount = 50, artistCount = 50, period = "year", countsExact = false,
            topArtists = listOf(Wrapped.Artist("Band A", 0)),
            topTracks = listOf(Wrapped.Song("Band A - \"Hit\" (Official Video)", "Band A - Topic")),
        )
        val m = HopbackStory.model(ranking, "Year Rewind")
        assertEquals(0, m["songs"]!!.jsonPrimitive.int)
        assertEquals(0, m["artists"]!!.jsonPrimitive.int)
        val song = m["topSongs"]!!.jsonArray[0].jsonObject
        assertEquals("Hit", song["title"]!!.jsonPrimitive.content)
        assertEquals("Band A", song["artist"]!!.jsonPrimitive.content)
        // Counted by the service: said as they are.
        val counted = HopbackStory.model(ranking.copy(countsExact = true, trackCount = 1906, artistCount = 538), "Year Rewind")
        assertEquals(1906, counted["songs"]!!.jsonPrimitive.int)
        assertEquals(538, counted["artists"]!!.jsonPrimitive.int)
    }
}
