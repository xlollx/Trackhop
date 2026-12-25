package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.diy.DiyService.State
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.DiySwitch
import com.xlollx.songport.diy.HttpRecipeTransport
import com.xlollx.songport.diy.RecipeAnswer
import com.xlollx.songport.diy.RecipeCall
import com.xlollx.songport.diy.RecipeSession
import com.xlollx.songport.diy.RecipeTransport
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.PrintStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Shown or hidden for a test: only tests can, by reflection. */
internal fun showDiy(on: Boolean?) = DiySwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

/** A service made from a HAR file on Desktop and Docker: a site that does not exist, files built here, the pages, the API and the command line. */
class DiyWebTest {
    /** A music site made up for these tests. Its answers are what the browser recorded and what the recipe reads later. */
    private class Site(private val env: ServerEnv) : RecipeTransport {
        class Song(val id: String, val title: String, val artist: String, val album: String, val ms: Int)
        class Playlist(val id: String, val name: String, val songs: List<Song>)

        private val syllables = listOf("ba", "lu", "mir", "to", "ven", "ka", "sol", "ri", "dan", "pe")
        private fun word(n: Int) = (syllables[n % 10] + syllables[n / 10 % 10] + syllables[(n * 7 + 3) % 10]).replaceFirstChar { it.uppercase() }
        private fun songs(from: Int, n: Int) = (from until from + n).map { Song("tr-${90_000 + it * 37}", "${word(it)} ${word(it * 3 + 1)}", word(500 + it % 9), "${word(700 + it % 12)} ${word(it % 12)}", 150_000 + it * 1_317 % 200_000) }

        val playlists = listOf(Playlist("pl-7a31f0", "Summer walk", songs(1, 72)), Playlist("pl-88c2d4", "Kitchen", songs(100, 14)), Playlist("pl-15e9b7", "Night drive", songs(200, 31)), Playlist("pl-c40a66", "Old tapes", songs(300, 9)))
        var cookie = "sid=good-one"
        var bearer = "Bearer key-4711"
        /** Added to what the site says a playlist has. */
        var says = 0
        var down = false
        var changed = false
        val calls = java.util.Collections.synchronizedList(ArrayList<RecipeCall>())

        private val kept = HttpRecipeTransport(env.tokens)
        override fun signedIn(service: String) = kept.signedIn(service)
        override fun move(from: String, to: String) = kept.move(from, to)
        override fun forget(service: String) = kept.forget(service)

        override suspend fun send(call: RecipeCall): RecipeAnswer {
            calls += call
            if (down) throw java.net.ConnectException("Failed to connect")
            val s = RecipeSession.of(env.tokens.get(call.service)!!)
            if (s.cookies[API] != cookie || s.headers[API]?.get("authorization") != bearer) return RecipeAnswer(401, """{"error": "Unauthorized"}""", call.url)
            return RecipeAnswer(200, answer(call.url), call.url)
        }

        fun answer(url: String): String {
            if (changed) return """{"v3": {"nothing": "here"}}"""
            val u = url.toHttpUrl()
            val from = u.queryParameter("offset")!!.toInt()
            val p = u.pathSegments
            if (p.last() == "playlists") return """{"items": [${playlists.drop(from).take(50).joinToString(",") { """{"id": "${it.id}", "title": "${it.name}", "trackCount": ${it.songs.size + says}}""" }}], "total": ${playlists.size}}"""
            val l = playlists.first { it.id == p[p.size - 2] }
            return """{"items": [${l.songs.drop(from).take(50).joinToString(",") { """{"id": "${it.id}", "title": "${it.title}", "artist": {"name": "${it.artist}"}, "album": {"title": "${it.album}"}, "duration": ${it.ms}}""" }}], "total": ${l.songs.size + says}}"""
        }

        companion object { const val API = "api.musicablu.example"; const val WEB = "www.musicablu.example" }
    }

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var site: Site
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val guide = "/connectors/missing"

    private fun dns(address: String) = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByAddress(hostname, InetAddress.getByName(address).address)) }
    private fun services(address: String = "93.184.216.34") = DiyServices(File(env.dataDir, "diy"), site, env.keyValues("diy_state"), log = { env.log("diy", it) }, pause = {}, dns = dns(address))

    @Before fun start() {
        showDiy(true)
        Log.reset()
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        site = Site(env)
        ServerDiy.testServices = { services() }
        ServerDiy.install(env, officialOnly = false)
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        CliCommunity.terminal = { null }
    }

    @After fun stop() {
        server.stop(0)
        ServerDiy.forget()
        showDiy(null)
        Providers.diyServices = null
        Providers.configure(emptyMap(), emptyMap(), emptyList())
        CliCommunity.terminal = { null }
    }

    // ------------------------------------------------------------------ the files

    private fun pair(n: String, v: String) = buildJsonObject { put("name", n); put("value", v) }

    private fun entry(url: String, answer: String, type: String = "application/json", kind: String = "fetch", cookie: String? = site.cookie, bearer: String? = site.bearer, method: String = "GET", body: String? = null, status: Int = 200): JsonObject = buildJsonObject {
        put("_resourceType", kind)
        put("_initiator", buildJsonObject { put("stack", buildJsonArray { add(JsonArray(listOf(JsonPrimitive(1), JsonPrimitive("a \"quoted\" \\ one")))) }) })
        put("request", buildJsonObject {
            put("method", method); put("url", url)
            put("headers", JsonArray(listOfNotNull(pair("User-Agent", "Mozilla/5.0 Test"), pair("Accept", "*/*"), pair("Referer", "https://${Site.WEB}/library"), cookie?.let { pair("Cookie", it) }, bearer?.let { pair("Authorization", it) })))
            body?.let { put("postData", buildJsonObject { put("mimeType", "application/json"); put("text", it) }) }
        })
        put("response", buildJsonObject { put("status", status); put("headers", JsonArray(emptyList())); put("content", buildJsonObject { put("size", answer.length); put("mimeType", type); put("text", answer) }) })
        put("time", 12.5)
    }

    private fun call(path: String, cookie: String? = site.cookie, bearer: String? = site.bearer) = "https://${Site.API}$path".let { entry(it, site.answer(it), cookie = cookie, bearer = bearer) }

    /** What a browser records: the page, the user's playlists, one of them to its end, and other sites' calls between them. */
    private fun entries(cookie: String? = site.cookie, bearer: String? = site.bearer): List<JsonObject> = listOf(
        entry("https://${Site.WEB}/library", "<html><body>Musica</body></html>", "text/html", "document", cookie = cookie, bearer = null),
        entry("https://${Site.API}/v2/session", """{"error": "expired"}""", cookie = "sid=older", bearer = "Bearer older", status = 401),
        entry("https://count.elsewhere.example/hit", """{"ok": true}""", cookie = "other-secret=77", bearer = "Bearer other-secret"),
        call("/v2/users/u-4711/playlists?limit=50&offset=0", cookie, bearer),
        entry("https://img.elsewhere.example/a.png", "iVBORw0KGgo", "image/png", "image", cookie = "other-secret=78", bearer = null),
        call("/v2/playlists/pl-7a31f0/tracks?limit=50&offset=0", cookie, bearer),
        call("/v2/playlists/pl-7a31f0/tracks?limit=50&offset=50", cookie, bearer),
    )

    private fun har(entries: List<JsonObject> = entries()) = buildJsonObject {
        put("log", buildJsonObject { put("version", "1.2"); put("creator", buildJsonObject { put("name", "Test") }); put("pages", JsonArray(emptyList())); put("entries", JsonArray(entries)) })
    }.toString()

    // ------------------------------------------------------------------ the ways in

    private fun request(path: String) = HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Origin", base)
    private fun send(r: HttpRequest.Builder) = client.send(r.build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String) = send(request(path)).body()
    private fun HttpResponse<String>.to() = headers().firstValue("Location").orElse("status ${statusCode()}: ${body().take(300)}")
    private fun post(path: String, vararg form: Pair<String, String>) = send(request(path).header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }))).to()

    private val head = "--b0undary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"site.har\"\r\nContent-Type: application/json\r\n\r\n"
    private fun upload(path: String, body: () -> InputStream) = send(request(path).header("Content-Type", "multipart/form-data; boundary=b0undary")
        .POST(HttpRequest.BodyPublishers.ofInputStream { SequenceInputStream(SequenceInputStream(head.byteInputStream(), body()), "\r\n--b0undary--\r\n".byteInputStream()) })).to()
    private fun upload(text: String, path: String = "$guide/file") = upload(path) { text.byteInputStream() }

    /** The guide's page once the playlist was read. */
    private fun read(): String {
        repeat(200) { get(guide).let { if ("Reading the playlist" !in it) return it }; Thread.sleep(25) }
        throw AssertionError("still reading")
    }

    private fun api(method: String, path: String, body: String? = null, with: String = token): Pair<Int, JsonElement> {
        val r = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $with").method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to Json.parseToJsonElement(r.body())
    }
    private fun JsonElement.s(k: String) = (jsonObject[k] as? JsonPrimitive)?.content

    private fun cli(vararg args: String): Triple<Int, String, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(listOf("--url", base, "--token", token) + args, emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { tmp.root }
        return Triple(code, out.toString("UTF-8"), err.toString("UTF-8"))
    }

    private fun has(page: String, vararg texts: String) = texts.forEach { assertTrue("lacks \"$it\": ${page.substringAfter("<main").take(5000)}", it in page) }

    private fun add(name: String = "Musica Blu"): DiyServices {
        assertEquals(guide, upload(har()))
        has(read(), "Are these your songs?")
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep", "name" to name))
        return ServerDiy.services!!
    }

    /** Nothing of the file, nor the service's name, id or address, is in the log or in the report for asking for help. */
    private fun nothingTold() {
        val told = Log.recent().joinToString("\n") + Diagnostics.report(env, "Trackhop server", "test", 0, names = true)
        for (w in listOf("musica", "blu", "good-one", "key-4711", "u-4711", "pl-7a31f0", "other-secret", "elsewhere")) assertFalse("\"$w\" in: $told", w in told.lowercase())
        for (f in env.dataDir.walk().filter { it.isFile }) f.readText().let { t -> assertFalse("${f.name} holds another site's sign-in", "other-secret" in t || "elsewhere" in t) }
    }

    // ------------------------------------------------------------------ the tests

    @Test fun fromAFileToASourceOnThePages() {
        has(get("/connectors"), "Can&#39;t find your service? Add it yourself", "href=\"$guide\"")
        has(get("/connectors/add"), "href=\"$guide\"")
        has(get("/settings"), "href=\"$guide\"")
        has(get(guide), "On a computer it takes one more step", "send it to nobody", "Press F12", "multipart/form-data")

        assertEquals(guide, upload(har()))
        val songs = read()
        has(songs, "Are these your songs?", "72 songs in “Summer walk”. The site says there are 72.", "Yes, these are mine", site.playlists[0].songs[0].title, site.playlists[0].songs[4].artist, "value=\"Musicablu\"")
        assertFalse("five songs", site.playlists[0].songs[5].title in songs)

        // A column with the wrong name, and back.
        post(guide, "action" to "swap", "a" to "title", "b" to "artists")
        val swapped = get(guide).substringAfter("<tbody>").substringBefore("</tr>")
        assertTrue(swapped, swapped.indexOf(site.playlists[0].songs[0].artist) < swapped.indexOf(site.playlists[0].songs[0].title))
        post(guide, "action" to "swap", "a" to "title", "b" to "artists")

        assertEquals("$guide?name=1", post(guide, "action" to "keep", "name" to "  "))
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep", "name" to "Musica Blu"))
        has(get("/connectors/custom.1"), "<h1>Musica Blu</h1>", "made by you · experimental", "ready", "href=\"/syncs/new?src=custom.1\"")
        has(get("/connectors"), "Made by you", "/connectors/custom.1")
        has(get(guide), "Press F12")

        // A source, never a target.
        val form = get("/syncs/new")
        has(form.substringAfter("name=\"src\"").substringBefore("</select>"), "value=\"custom.1\"")
        assertFalse("custom.1" in form.substringAfter("name=\"dst\"").substringBefore("</select>"))
        has(get("/syncs/new?src=custom.1&dst=csv"), "Summer walk (72)", "Old tapes (9)")
        val p = Providers.byId("custom.1")!!
        assertEquals(site.playlists[0].songs.map { it.title }, runBlocking { p.tracks(env, "pl-7a31f0") }.map { it.title })
        assertFalse(p.canWrite)

        // Its own hosts' sign-in alone, under the service; the trial's is gone.
        assertNull(env.tokens.get(DiyServices.TRIAL))
        val s = RecipeSession.of(env.tokens.get("custom.1")!!)
        assertEquals(mapOf(Site.WEB to "sid=good-one", Site.API to "sid=good-one"), s.cookies)
        assertEquals(mapOf(Site.API to mapOf("authorization" to "Bearer key-4711")), s.headers)
        assertTrue(site.calls.all { it.hosts == setOf(Site.WEB, Site.API) && it.url.startsWith("https://${Site.API}/") })
        nothingTold()

        assertEquals("/connectors", post("/connectors/custom.1", "action" to "remove"))
        assertNull(env.tokens.get("custom.1"))
        nothingTold()
    }

    /** What every other list of the file is, the guide says; nothing is kept of a guide that was left. */
    @Test fun anotherListAndStartingOver() {
        upload(har()); read()
        post(guide, "action" to "another")
        has(get(guide), "There is no other list in this file")
        post(guide, "action" to "over")
        has(get(guide), "Press F12")
        assertNull(env.tokens.get(DiyServices.TRIAL))
        assertEquals("/connectors/missing", post(guide, "action" to "keep", "name" to "X"))
        assertTrue(ServerDiy.services!!.all().isEmpty())
    }

    @Test fun aCountThatDoesNotMatchIsSaidAndHeld() {
        site.says = 30
        upload(har())
        // Fewer rows than the site counts: asked before anything is read again.
        has(read(), "Is this the playlist you opened?", "<h3>72 songs</h3>")
        assertTrue(site.calls.isEmpty())
        post(guide, "action" to "choose", "list" to "0")
        has(read(), "I read 72 songs, the site says there are 102.", "It&#39;s fine like this", "Try again")
        post(guide, "action" to "keep", "name" to "Musica Blu")
        val p = Providers.byId("custom.1")!!
        runBlocking { p.tracks(env, "pl-7a31f0") }
        assertEquals("the engine holds removals back", 30, p.leftOut("pl-7a31f0"))
        assertTrue(p.removalsAsk)
    }

    /** Whatever the search is sure of, a service is made by the user's yes alone: at every step before it there is none. */
    @Test fun nothingIsSavedBeforeTheYes() {
        fun none() = assertTrue(ServerDiy.services!!.all().isEmpty() && !File(env.dataDir, "diy/recipes.json").exists())
        for (says in listOf(30, 0)) {
            site.says = says
            upload(har()); none()
            assertEquals(guide, post(guide, "action" to "choose", "list" to "0"))
            read(); none()
            assertEquals("a yes to another question is none", guide, post(guide, "action" to "again")); read(); none()
            post(guide, "action" to "over"); none()
        }
        assertNull(env.tokens.get(DiyServices.TRIAL))
    }

    /** The text on a page, as it is read. */
    private fun shown(page: String) = page.substringAfter("<pre id=\"text\">").substringBefore("</pre>").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    private fun form(path: String, body: String) = send(request(path).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)))

    /** Nothing of the user's, of the file or of the sign-in. */
    private fun nothingOfTheirs(text: String) {
        val own = site.playlists.flatMap { p -> listOf(p.id, p.name) + p.songs.flatMap { listOf(it.id, it.title, it.artist, it.album) } } + listOf("Musica Blu", "u-4711", "4711", "good-one", "key-4711", "Bearer", "older", "expired", "other-secret", "elsewhere")
        for (w in own) assertFalse("\"$w\" in $text", text.contains(w, ignoreCase = true))
    }

    /** Asked once, after the first sync that worked; the whole text is shown before anything; a no is a no. */
    @Test fun howItIsMadeIsShownThenSavedOrPosted() {
        add()
        val page = "/connectors/custom.1"
        assertFalse("not before a sync worked", "become a real Trackhop service" in get(page))
        env.store.update { d ->
            d.copy(jobs = listOf(SyncJob("j1", "J", PlaylistRef("custom.1", "pl-7a31f0", "Summer walk"), PlaylistRef("csv", "x", "X"))), reports = listOf(SyncReport("r1", "j1", "J", 1, 1)))
        }
        val before = site.calls.size
        has(get(page), "Would you like Musica Blu to become a real Trackhop service?", "href=\"$page/send\"", "No, thanks")
        val sent = get("$page/send")
        has(sent, "What would be sent", "Nothing has been sent", "If the site is your own", "Save as a file", "Open a GitHub issue with this text", "https://github.com/xlollx/Trackhop/issues/new?template=site_report.yml")
        val text = shown(sent)
        nothingOfTheirs(text)
        assertEquals("musicablu.example", Json.parseToJsonElement(text).s("site"))
        has(text, "\"path\": \"/v2/users/{yours}/playlists\"", "\"path\": \"/v2/playlists/{playlist.id}/tracks\"", "\"title\": \"title\"")
        // The link has that text, whole.
        val link = Regex("href=\"(https://github.com/xlollx/Trackhop/issues/new[^\"]*)\"").find(sent)!!.groupValues[1].replace("&amp;", "&")
        assertEquals(text, java.net.URLDecoder.decode(link.substringAfter("&report="), "UTF-8"))
        // So does the file. Another text than the one shown is not given.
        val sha = Regex("name=\"text\" value=\"([0-9a-f]{64})\"").find(sent)!!.groupValues[1]
        assertEquals("$page/send", post("$page/send", "action" to "save", "text" to "0".repeat(64)))
        has(get(page), "No, thanks")
        val file = form("$page/send", "action=save&text=$sha")
        assertEquals(text, file.body())
        assertTrue("trackhop-musicablu.example.txt" in file.headers().firstValue("Content-Disposition").get())
        assertFalse("answered", "No, thanks" in get(page))
        assertEquals("the site was asked nothing", before, site.calls.size)
        nothingTold()
    }

    @Test fun aNoIsNotAskedAgain() {
        add()
        env.store.update { d -> d.copy(jobs = listOf(SyncJob("j1", "J", PlaylistRef("custom.1", "pl-7a31f0", "S"), PlaylistRef("csv", "x", "X"))), reports = listOf(SyncReport("r1", "j1", "J", 1, 1))) }
        has(get("/connectors/custom.1"), "No, thanks")
        post("/connectors/custom.1", "action" to "answered")
        assertFalse("become a real" in get("/connectors/custom.1"))
        ServerDiy.forget(); ServerDiy.testServices = { services() }
        assertFalse("nor after a restart", "become a real" in get("/connectors/custom.1"))
    }

    /** A file nothing was found in: what its site asked, as shapes, and only from the troubles that are the site's. */
    @Test fun howAnUnreadableSiteIsMade() {
        assertEquals("nothing at hand", guide, send(request("$guide/send").GET()).to())
        upload(har(entries().take(3)))
        has(read(), "Send to Trackhop how it is made", "href=\"$guide/send\"")
        upload(har(entries().take(5)))
        has(read(), "I did not recognise the songs of a playlist", "href=\"$guide/send\"")
        val sent = get("$guide/send")
        val text = shown(sent)
        nothingOfTheirs(text)
        val o = Json.parseToJsonElement(text)
        assertEquals("musicablu.example", o.s("site"))
        has(text, "\"path\": \"/v2/users/{code}/playlists\"", "\"trackCount\": \"number\"", "\"callsToOtherSites\": 1")
        assertTrue(o.s("result")!!.endsWith("songs"))
        val sha = Regex("name=\"text\" value=\"([0-9a-f]{64})\"").find(sent)!!.groupValues[1]
        assertEquals(text, form("$guide/send", "action=save&text=$sha").body())
        assertTrue(site.calls.isEmpty())
        // The playlist of somebody else is not the site's fault.
        upload(har()); read()
        assertEquals("nor is a site that was read", guide, send(request("$guide/send").GET()).to())
        nothingTold()
    }

    @Test fun filesThatAreNoHelp() {
        assertEquals("$guide?why=not-har", upload("hello"))
        assertEquals("$guide?why=not-har", upload("{\"log\": {\"version\": \"1.2\"}}"))
        assertEquals("$guide?why=not-har", upload(har().dropLast(400)))
        has(get("$guide?why=not-har"), "This is not a HAR file")
        assertEquals("nobody's words from an address", get(guide), get("$guide?why=call+this+number"))
        assertEquals("$guide?why=no-file", send(request("$guide/file").header("Content-Type", "multipart/form-data; boundary=b0undary").POST(HttpRequest.BodyPublishers.ofString("--b0undary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"\"\r\n\r\n\r\n--b0undary--\r\n"))).to())
        // The connection ends inside the file.
        assertEquals("$guide?why=cut", send(request("$guide/file").header("Content-Type", "multipart/form-data; boundary=b0undary").POST(HttpRequest.BodyPublishers.ofString(head + har().take(900)))).to())
        // Nothing like a list, then playlists without a playlist opened.
        upload(har(entries().take(3))); has(read(), "I did not recognise a list of playlists in this file", "I looked at 3 requests of the site. Nothing was added, and the file was not kept.", "Record it once more", "href=\"/connectors/csv\"")
        assertEquals("the way out is there", 200, send(request("/connectors/csv")).statusCode())
        assertEquals("nothing to keep", guide + "?name=1", post(guide, "action" to "keep", "name" to "Musica Blu"))
        upload(har(entries().take(5))); has(read(), "I did not recognise the songs of a playlist", "and found 4 playlists.")
        assertTrue(site.calls.isEmpty())
        // The site does not give the songs a second time, or not at all.
        site.changed = true
        upload(har(listOf(false, true).let { site.changed = false; entries().also { site.changed = true } })); has(read(), "did not give them to me a second time", "Try again")
        site.changed = false; site.down = true
        post(guide, "action" to "again"); has(read(), "The site did not answer")
        site.down = false
        post(guide, "action" to "again"); has(read(), "Are these your songs?")
        nothingTold()
    }

    /** Chrome's own file leaves the cookies and the sign-in out. */
    @Test fun aFileWithoutTheSignIn() {
        upload(har(entries(cookie = null, bearer = null).filter { it.toString().let { t -> "/session" !in t } }))
        has(read(), "This file does not hold your sign-in", "Allow to generate HAR with sensitive data", "Paste the cookies")
        assertTrue("nothing was asked without it", site.calls.isEmpty())
        assertEquals("$guide?why=no-cookies", post(guide, "action" to "cookies", "cookies" to "hello"))
        post(guide, "action" to "cookies", "cookies" to "Cookie: sid=wrong")
        has(read(), "The site did not accept this sign-in")
    }

    @Test fun aSiteTrackhopHasAlready() {
        val text = har().replace("api.musicablu.example", "api.deezer.com").replace("www.musicablu.example", "www.deezer.com")
        upload(text)
        has(read(), "Trackhop already has Deezer: connect it from here.", "/connectors/add?service=deezer")
        // One of a module of its own, found on the class path: the server does not name it.
        for (end in listOf("ru", "com")) {
            upload(har().replace("api.musicablu.example", "api.music.yandex.$end").replace("www.musicablu.example", "music.yandex.$end"))
            has(read(), "Trackhop already has Yandex Music", "/connectors/add?service=yandex_music")
        }
        assertTrue(site.calls.isEmpty())
    }

    @Test fun anAddressAtHomeIsNeverCalled() {
        ServerDiy.forget(); ServerDiy.testServices = { services("192.168.1.20") }
        upload(har())
        has(read(), "did not give them to me a second time")
        assertTrue("a name that leads home", site.calls.isEmpty())
        // The server's own transport, with nothing of these tests between: no address, no name of a home network.
        for (host in listOf("192.168.1.20", "nas.local")) {
            upload(har().replace("api.musicablu.example", host).replace("www.musicablu.example", host))
            assertFalse(host, "Are these your songs?" in read())
        }
        assertTrue(site.calls.isEmpty())
        val real = HttpRecipeTransport(env.tokens)
        env.tokens.set("custom.9", RecipeSession(mapOf("localhost" to "sid=1", "127.0.0.1" to "sid=1")).toTokens())
        for (host in listOf("localhost", "127.0.0.1")) assertTrue(runCatching { runBlocking { real.send(RecipeCall("custom.9", setOf(host), "GET", "https://$host:${server.address.port}/health")) } }.isFailure)
        env.tokens.clear("custom.9")
    }

    @Test fun aNewSignInWhenTheOldOneExpired() {
        val s = add()
        site.cookie = "sid=next"; site.bearer = "Bearer next"
        assertTrue(runCatching { runBlocking { Providers.byId("custom.1")!!.playlists(env) } }.isFailure)
        assertEquals(State.SIGN_IN, s.get(1)!!.state)
        has(get("/connectors/custom.1"), "Musica Blu needs you to sign in again. Its syncs are stopped, nothing was removed.", "Upload a new file", "Paste the cookies", "This site also uses a sign-in that is not a cookie")
        // An old file is refused, and what was there stays.
        val before = env.tokens.get("custom.1")
        assertEquals("/connectors/custom.1?why=sign-in", upload(har(entries("sid=good-one", "Bearer key-4711")), "/connectors/custom.1/file"))
        assertEquals(before, env.tokens.get("custom.1"))
        assertEquals("/connectors/custom.1?why=no-sign-in", upload(har(entries().filter { Site.API !in it.toString() && Site.WEB !in it["request"]!!.jsonObject["url"].toString() }), "/connectors/custom.1/file"))
        assertEquals("/connectors/custom.1", upload(har(), "/connectors/custom.1/file"))
        assertEquals(State.READY, s.get(1)!!.state)
        assertEquals(setOf(Site.WEB, Site.API), RecipeSession.of(env.tokens.get("custom.1")!!).cookies.keys)
        // The cookie alone changed: pasted, for the service's own site.
        site.cookie = "sid=third"
        assertEquals("/connectors/custom.1?why=sign-in", post("/connectors/custom.1", "action" to "cookies", "cookies" to "sid=wrong"))
        assertEquals("/connectors/custom.1", post("/connectors/custom.1", "action" to "cookies", "cookies" to "elsewhere.example\tTRUE\t/\tTRUE\t0\tx\t1\n.musicablu.example\tTRUE\t/\tTRUE\t0\tsid\tthird"))
        assertEquals(State.READY, s.get(1)!!.state)
        post("/connectors/custom.1", "action" to "signout")
        assertEquals(State.SIGN_IN, s.get(1)!!.state)
        nothingTold()
    }

    @Test fun aSiteThatChangedIsTaughtAgain() {
        val s = add()
        site.changed = true
        assertTrue(runCatching { runBlocking { Providers.byId("custom.1")!!.playlists(env) } }.isFailure)
        assertEquals(State.CHANGED, s.get(1)!!.state)
        has(get("/connectors/custom.1"), "Musica Blu has changed its site: I can no longer read it.", "Teach it again (2 minutes)")
        site.changed = false
        assertEquals(guide, upload(har(), "/connectors/custom.1/teach"))
        has(read(), "Are these your songs?")
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep"))
        assertEquals(listOf("Musica Blu" to State.READY), s.all().map { it.name to it.state })
    }

    /** One that came with a backup: its hosts and every call are shown, and nothing goes to them before the user's yes. */
    @Test fun aReceivedServiceSendsNothingBeforeAllow() {
        val saved = add().saved()!!
        ServerDiy.services!!.remove(1)
        site.calls.clear()
        ServerDiy.services!!.restore(saved)
        val s = ServerDiy.services!!.all().single()
        assertEquals(State.RECEIVED, s.state)
        env.tokens.set(s.id, Tokens("", extra = mapOf("cookie ${Site.API}" to "sid=good-one", "header ${Site.API} authorization" to "Bearer key-4711")))
        val page = get("/connectors/${s.id}")
        has(page, "came with a file. Nothing is sent until you allow it", "<li>${Site.API}</li>", "<li>${Site.WEB}</li>", "the list of your playlists", "the songs of a playlist", "GET https://${Site.API}/v2/playlists/{playlist.id}/tracks?limit=50&amp;offset={offset}", "cookie, authorization", ">Allow<")
        assertFalse("no sign-in before", "/${s.id}/file\"" in page)
        assertEquals("/connectors/${s.id}?why=received", upload(har(), "/connectors/${s.id}/file"))
        assertEquals("/connectors/${s.id}?why=received", post("/connectors/${s.id}", "action" to "cookies", "cookies" to "sid=good-one"))
        assertFalse("not among the sources", s.id in get("/syncs/new"))
        api("GET", "services/${s.id}/playlists"); api("GET", "diy"); get("/connectors")
        assertTrue(runCatching { runBlocking { Providers.byId(s.id)!!.tracks(env, "pl-7a31f0") } }.isFailure)
        assertEquals("nothing was sent", 0, site.calls.size)
        assertEquals("/connectors/${s.id}", post("/connectors/${s.id}", "action" to "allow"))
        assertEquals(4, runBlocking { Providers.byId(s.id)!!.playlists(env) }.size)
        assertEquals("what came with a file is not offered to be sent, allowed or not", "/connectors/${s.id}", send(request("/connectors/${s.id}/send").GET()).to())
    }

    // ------------------------------------------------------------------ a long file

    /** A recording of [mb] MB: a video of the site in one answer, between the calls that matter. [at] is told how far the reading is. */
    private inner class Long(mb: Int, private val at: (kotlin.Long) -> Unit = {}) : InputStream() {
        private val text = har()
        private val cut = text.lastIndexOf("{\"_resourceType\"")
        private val before = (text.substring(0, cut) + """{"request": {"method": "GET", "url": "https://img.elsewhere.example/v.mp4"}, "response": {"status": 200, "content": {"mimeType": "video/mp4", "encoding": "base64", "text": """").toByteArray()
        private val after = ("\"}}}," + text.substring(cut)).toByteArray()
        private val middle = mb * 1024L * 1024 - before.size - after.size
        private var n = 0L

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val size = before.size + middle + after.size
            if (n >= size) return -1
            val c = minOf(len.toLong(), size - n, 64 * 1024).toInt()
            for (i in 0 until c) { val p = n + i; b[off + i] = if (p < before.size) before[p.toInt()] else if (p < before.size + middle) 'A'.code.toByte() else after[(p - before.size - middle).toInt()] }
            n += c
            at(n)
            return c
        }
    }

    @Test fun fiftyMegabytesAreNeverHeldInMemory() {
        fun used(): kotlin.Long { repeat(3) { System.gc() }; return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } }
        val start = used()
        var most = 0L; var next = 5L * 1024 * 1024
        val file = HarFile.read(Long(50) { if (it >= next) { next += 8L * 1024 * 1024; most = maxOf(most, used() - start) } }, com.xlollx.songport.diy.GuideCapture())
        assertTrue("looked near the end", next > 45L * 1024 * 1024)
        assertTrue("$most bytes held", most < 12L * 1024 * 1024)
        assertEquals("sid=good-one", file.signIns.of(listOf(Site.API), emptyList()).cookies[Site.API])
    }

    @Test fun aLongFileGoesThroughAndALongerOneIsRefused() {
        assertEquals(guide, upload("$guide/file") { Long(49) })
        has(read(), "72 songs in “Summer walk”. The site says there are 72.")
        assertEquals("$guide?why=too-large", upload("$guide/file") { Long(52) })
        has(get("$guide?why=too-large"), "This file is larger than 50 MB")
        assertTrue("nothing on the disk", env.dataDir.walk().filter { it.isFile }.all { it.length() < 100_000 })
        val huge = Long(52).readAllBytes()
        assertEquals(413, client.send(HttpRequest.newBuilder(URI("$base/api/v1/diy/draft")).header("Authorization", "Bearer $token").PUT(HttpRequest.BodyPublishers.ofByteArray(huge)).build(), HttpResponse.BodyHandlers.ofString()).statusCode())
    }

    // ------------------------------------------------------------------ the API and the command line

    private fun step(): JsonElement { repeat(200) { api("GET", "diy/draft").second.let { if (it.s("step") != "reading") return it }; Thread.sleep(25) }; throw AssertionError("still reading") }

    @Test fun theSameOverTheApi() {
        assertEquals(200 to JsonArray(emptyList()), api("GET", "diy"))
        assertEquals(404, api("GET", "diy/draft").first)
        assertEquals(400, api("PUT", "diy/draft", "nothing").first)
        assertEquals(202, api("PUT", "diy/draft", har()).first)
        val d = step()
        assertEquals(listOf("songs", "Summer walk", "72", "72", "true"), listOf("step", "playlist", "read", "siteCounts", "countMatches").map { d.s(it) })
        assertEquals(5, d.jsonObject["songs"]!!.jsonArray.size)
        assertEquals(400, api("POST", "diy/draft", """{"swap": ["title", "id"]}""").first)
        assertEquals(400, api("POST", "diy/draft", """{"keep": true, "name": "a  b"}""").first)
        val (code, made) = api("POST", "diy/draft", """{"keep": true, "name": "Musica Blu"}""")
        assertEquals(201, code)
        assertEquals(listOf("custom.1", "Musica Blu", "ready", "false"), listOf("id", "name", "state", "canWrite").map { made.s(it) })
        assertEquals(listOf("playlists", "songs"), made.jsonObject["asks"]!!.jsonArray.map { it.s("what") })
        assertFalse("no sign-in in an answer", "good-one" in made.toString() || "key-4711" in made.toString())
        assertEquals(4, api("GET", "services/custom.1/playlists").second.jsonArray.size)
        assertEquals(400, api("POST", "syncs", """{"source": {"service": "csv", "playlist": "x"}, "target": {"service": "custom.1", "playlist": "pl-7a31f0"}}""").first)

        assertEquals("sign_in", api("DELETE", "diy/custom.1/sign-in").second.s("state"))
        assertEquals("ready", api("PUT", "diy/custom.1/sign-in", har()).second.s("state"))
        assertEquals(400, api("PUT", "diy/custom.1/sign-in?from=cookies", "sid=wrong").first)
        assertEquals("ready", api("PUT", "diy/custom.1/sign-in?from=cookies", "sid=good-one").second.s("state"))
        assertEquals(404, api("GET", "diy/custom.7").first)

        // A token that may only read sees the list and changes nothing.
        val reads = Api.newToken(env, setOf(Scopes.READ, Scopes.SYNCS_RUN, Scopes.SETTINGS))
        assertEquals(200, api("GET", "diy", with = reads).first)
        for ((m, p) in listOf("PUT" to "diy/draft", "POST" to "diy/draft", "POST" to "diy/custom.1/allow", "PUT" to "diy/custom.1/sign-in", "DELETE" to "diy/custom.1/sign-in", "DELETE" to "diy/custom.1")) assertEquals("$m $p", 403, api(m, p, "{}", reads).first)
        token = Api.newToken(env)
        assertEquals(200, api("DELETE", "diy/custom.1").first)
        assertEquals(200 to JsonArray(emptyList()), api("GET", "diy"))

        for (c in ApiDocs.CALLS.filter { it.path.startsWith("/diy") && it.method != "GET" }) assertEquals(c.path, Scopes.FULL, Scopes.ROUTES[c.method + " " + c.path.replace(Regex("\\{\\w+}"), "{}")])
        assertEquals(10, ApiDocs.CALLS.count { it.path.startsWith("/diy") })
        assertEquals(listOf("list_own_services"), Mcp.toolNames.filter { "own" in it })
        assertEquals(Scopes.READ, Scopes.TOOLS["list_own_services"])
        nothingTold()
    }

    @Test fun theSameOnTheCommandLine() {
        val file = tmp.newFile("site.har").apply { writeText(har()) }.path
        assertTrue(cli("diy").second, "No service made by you" in cli("diy").second)
        assertEquals("a script says it", 2, cli("diy", "add", file).first)
        assertEquals("and leaves nothing", 404, api("GET", "diy/draft").first)
        val none = cli("diy", "add", tmp.newFile("none.har").apply { writeText(har(entries().take(3))) }.path, "--yes")
        assertEquals(1, none.first); has(none.third, "I did not recognise a list of playlists", "I looked at 3 requests of the site.")
        CliCommunity.terminal = { { "n" } }
        assertEquals(1, cli("diy", "add", file).first)
        CliCommunity.terminal = { { "y" } }
        val (code, out, err) = cli("diy", "add", file, "--name", "Musica Blu")
        assertEquals(err, 0, code)
        has(out, "${site.playlists[0].songs[0].title} - ${site.playlists[0].songs[0].artist}", "72 songs in “Summer walk”. The site says there are 72.", "Musica Blu: added as custom.1 (ready)")
        has(cli("diy").second, "Musica Blu  (custom.1)  ready, read only")
        has(cli("playlists", "custom.1").second, "Summer walk")
        has(cli("diy", "signout", "Musica Blu").second, "needs you to sign in")
        has(cli("diy", "signin", "custom.1", file).second, "signed in (ready)")
        CliCommunity.terminal = { null }
        has(cli("diy", "teach", "1", file, "--yes").second, "taught again (ready)")
        // --yes is no yes to a count that does not match.
        site.says = 30
        CliCommunity.terminal = { { "1" } }
        val wrong = cli("diy", "add", tmp.newFile("b.har").apply { writeText(har()) }.path, "--yes")
        assertEquals(1, wrong.first); has(wrong.third, "the site says there are 102")
        site.says = 0
        CliCommunity.terminal = { null }
        // One that came with a backup.
        val saved = ServerDiy.services!!.saved()!!
        assertEquals(0, cli("diy", "rm", "custom.1").first)
        ServerDiy.services!!.restore(saved)
        val id = ServerDiy.services!!.all().single().id
        site.calls.clear()
        val asked = cli("diy", "allow", id)
        assertEquals(2, asked.first); has(asked.second, "goes to: ", "GET https://${Site.API}/v2/playlists/{playlist.id}/tracks")
        assertEquals(0, cli("diy", "allow", id, "--yes").first)
        assertEquals(State.SIGN_IN, ServerDiy.services!!.all().single().state)
        assertTrue(site.calls.isEmpty())
        assertEquals(2, cli("diy", "what").first)
        assertNotNull(Cli.COMMANDS.single { it.name == "diy" })
    }

    // ------------------------------------------------------------------ not there

    @Test fun nothingOfItWhileItIsOff() {
        add()
        showDiy(null)
        assertFalse("the code ships it off", DiySwitch.shown)
        for (p in listOf("/connectors", "/connectors/add", "/settings", "/syncs/new")) get(p).let { assertFalse(p, "missing" in it.substringAfter("<main").lowercase() && guide in it || "custom.1" in it || "made by you" in it) }
        val unknown = get("/connectors/nothing-here")
        assertEquals(unknown, get(guide)); assertEquals(unknown, get("/connectors/custom.1"))
        assertEquals(api("GET", "nothing-here").second.toString().replace("nothing-here", "diy"), api("GET", "diy").second.toString())
        assertTrue(ApiDocs.CALLS.none { it.path.startsWith("/diy") } && Cli.COMMANDS.none { it.name == "diy" } && "list_own_services" !in Mcp.toolNames)
        assertEquals(2, cli("diy").first)
        // The Microsoft Store's package never has it.
        showDiy(true)
        ServerDiy.install(env, officialOnly = true)
        assertNull(ServerDiy.services)
        assertEquals(unknown, get(guide))
    }

    /** The words of the app's own guide, in the server's language, where the app has them. */
    @Test fun theWordsAreTheApps() {
        assertEquals("Can't find your service? Add it yourself", Strings.load(null).text("diy_cant_find"))
        assertTrue(Strings.load("it").text("diy_cant_find").let { it != "diy_cant_find" && "Can't" !in it })
        assertFalse("only these of that build", Strings.load(null).has("plugins24_note_badge"))
        // The English kept here is the app's, word for word.
        val app = Strings.load(null)
        val web = Web(env, Runner(env), Auth(env), null, "test")
        val names = File("src/main/kotlin/com/xlollx/songport/server/DiyTexts.kt").readText().let { t -> Regex("\"(diy_(?!server_)\\w+)\" to \"").findAll(t).map { it.groupValues[1] }.toList() }
        assertTrue(names.size > 60)
        for (n in names) assertEquals(n, app.text(n), web.diyText(n))
    }
}
