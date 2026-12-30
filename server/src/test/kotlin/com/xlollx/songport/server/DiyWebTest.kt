package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.diy.Captured
import com.xlollx.songport.diy.DiyService.State
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.DiySwitch
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.RecipeAnswer
import com.xlollx.songport.diy.RecipeCall
import com.xlollx.songport.diy.RecipeTransport
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.io.PrintStream
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Shown or hidden for a test: only tests can, by reflection. */
internal fun showDiy(on: Boolean?) = DiySwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

/** A service made from its site on Desktop and Docker: a site that does not exist, its windows without a browser ([Window]), the pages, the API and the command line. The browser itself is in BrowserRealTest. */
class DiyWebTest {
    /** A music site made up for these tests. Its answers are what its own pages get and what the recipe reads later. A sign-in is the profile it was made in. */
    private class Site(private val env: ServerEnv) : RecipeTransport {
        class Song(val id: String, val title: String, val artist: String, val album: String, val ms: Int)
        class Playlist(val id: String, val name: String, val songs: List<Song>)

        private val syllables = listOf("ba", "lu", "mir", "to", "ven", "ka", "sol", "ri", "dan", "pe")
        private fun word(n: Int) = (syllables[n % 10] + syllables[n / 10 % 10] + syllables[(n * 7 + 3) % 10]).replaceFirstChar { it.uppercase() }
        private fun songs(from: Int, n: Int) = (from until from + n).map { Song("tr-${90_000 + it * 37}", "${word(it)} ${word(it * 3 + 1)}", word(500 + it % 9), "${word(700 + it % 12)} ${word(it % 12)}", 150_000 + it * 1_317 % 200_000) }

        val playlists = listOf(Playlist("pl-7a31f0", "Summer walk", songs(1, 72)), Playlist("pl-88c2d4", "Kitchen", songs(100, 14)), Playlist("pl-15e9b7", "Night drive", songs(200, 31)), Playlist("pl-c40a66", "Old tapes", songs(300, 9)))
        /** The profiles its user signed in in. */
        val signedIn: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        /** Added to what the site says a playlist has. */
        var says = 0
        var down = false
        var changed = false
        val calls = java.util.Collections.synchronizedList(ArrayList<RecipeCall>())

        fun profile(service: String) = env.tokens.get(service)?.let { BrowserRecipeTransport.nameOf(it) }
        override fun signedIn(service: String) = profile(service) != null
        override fun move(from: String, to: String) { env.tokens.get(from)?.let { env.tokens.set(to, it); env.tokens.clear(from) } }
        override fun forget(service: String) = env.tokens.clear(service)

        override suspend fun send(call: RecipeCall): RecipeAnswer {
            calls += call
            if (down) throw java.net.ConnectException("Failed to connect")
            if (profile(call.service) !in signedIn) return RecipeAnswer(401, """{"error": "Unauthorized"}""", call.url)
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

    /** The site's windows without a browser: the test is the user in front of them. */
    private inner class Window(val a: ServerDiy.Asked) : GuideWindow() {
        val name = a.existing ?: BrowserRecipeTransport.newProfile()
        @Volatile override var step = Step.SIGN_IN
        @Volatile override var problem: String? = null
        @Volatile override var again = 0
        override val display: Rfb? = null
        var asked = GuideStep.PLAYLISTS
        var kept: Boolean? = null

        override fun signedIn() {
            site.signedIn += name
            val visit = a.visit ?: run { step = Step.WATCHING; return }
            a.env.tokens.set(visit.first, tokens()); visit.second(); step = Step.OVER
        }
        override fun show(what: GuideStep) { asked = what }
        override fun finish(kept: Boolean) { this.kept = kept; if (running) { if (kept) a.env.tokens.set(DiyServices.TRIAL, tokens()); step = Step.OVER } }
        private fun tokens() = BrowserRecipeTransport.tokens(name, a.start, BrowserIdentity("Test/1"))

        /** The page's own calls. */
        fun sees(vararg paths: String, host: String = Site.API, page: String = "https://${Site.WEB}/library", answer: (String) -> String = site::answer) = paths.forEach { p ->
            a.on(asked, Captured("GET", "https://$host$p", setOf("cookie", "authorization"), null, 200, "application/json", answer("https://$host$p"), page))
        }
        fun playlists() = sees(LISTS)
        fun songs() = sees("$SONGS&offset=0", "$SONGS&offset=50", page = "https://${Site.WEB}/playlist/pl-7a31f0")
        /** Its user closes it. */
        fun closed() { a.env.tokens.set(DiyServices.TRIAL, tokens()); step = Step.OVER }
        /** The site asks for the password in the middle. */
        fun asksAgain() { again++; step = Step.SIGN_IN }
    }

    private companion object { const val LISTS = "/v2/users/u-4711/playlists?limit=50&offset=0"; const val SONGS = "/v2/playlists/pl-7a31f0/tracks?limit=50" }

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var site: Site
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val basic = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val guide = "/connectors/missing"
    private val address = "https://www.musicablu.example/library"
    private val windows = java.util.Collections.synchronizedList(ArrayList<Window>())
    private val window get() = windows.last()

    private fun dns(address: String) = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByAddress(hostname, InetAddress.getByName(address).address)) }
    private fun services(address: String = "93.184.216.34") = DiyServices(File(env.dataDir, "diy"), site, env.keyValues("diy_state"), log = { env.log("diy", it) }, pause = {}, dns = dns(address))

    private fun pretend(address: String = "93.184.216.34") { ServerDiy.testServices = { services(address) }; ServerDiy.testWindow = { Window(it).also { w -> windows += w } } }

    @Before fun start() {
        showDiy(true)
        DiyDraft.STILL_MS = 7_000
        Log.reset()
        installServerConnectors()
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "https://songport.example.org")
        site = Site(env)
        pretend()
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
        BrowserEngine.place = null
        Providers.diyServices = null
        Providers.configure(emptyMap(), emptyMap(), emptyList())
        CliCommunity.terminal = { null }
    }

    // ------------------------------------------------------------------ the ways in

    private fun request(path: String) = HttpRequest.newBuilder(URI("$base$path")).header("Authorization", basic).header("Origin", base)
    private fun send(r: HttpRequest.Builder) = client.send(r.build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String) = send(request(path)).body()
    private fun HttpResponse<String>.to() = headers().firstValue("Location").orElse("status ${statusCode()}: ${body().take(300)}")
    private fun post(path: String, vararg form: Pair<String, String>) = send(request(path).header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }))).to()

    /** From the address to the songs of an opened playlist, as its user goes. */
    private fun shows(to: String = guide, vararg form: Pair<String, String> = arrayOf("action" to "begin", "address" to address)): String {
        assertEquals(guide, post(to, *form))
        post(guide, "action" to "signedin")
        window.playlists(); post(guide, "action" to "next")
        window.songs(); post(guide, "action" to "next")
        return read()
    }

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
        has(shows(), "Are these your songs?")
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep", "name" to name))
        return ServerDiy.services!!
    }

    /** Nothing of the site, nor the service's name, id or address, is in the log or in the report for asking for help. */
    private fun nothingTold() {
        val told = Log.recent().joinToString("\n") + Diagnostics.report(env, "Trackhop server", "test", 0, names = true)
        for (w in listOf("musica", "blu", "u-4711", "pl-7a31f0", "elsewhere")) assertFalse("\"$w\" in: $told", w in told.lowercase())
        for (f in env.dataDir.walk().filter { it.isFile }) f.readText().let { t -> assertFalse("${f.name} holds another site's calls", "elsewhere" in t) }
    }

    // ------------------------------------------------------------------ the tests

    @Test fun fromASiteToASourceOnThePages() {
        has(get("/connectors"), "Can&#39;t find your service? Add it yourself", "href=\"$guide\"")
        has(get("/connectors/add"), "href=\"$guide\"")
        has(get("/settings"), "href=\"$guide\"")
        has(get(guide), "Type the address of the website", "name=\"address\"", "Experimental. It works with many sites, not with all of them.")

        assertEquals(guide, post(guide, "action" to "begin", "address" to "www.musicablu.example"))
        assertEquals("https://www.musicablu.example/", window.a.start)
        has(get(guide), "www.musicablu.example is open in a browser window on this computer", "1 · Sign in as you usually do.", "While you sign in, Trackhop does not look at the page.", "I&#39;ve signed in")
        post(guide, "action" to "next")
        assertEquals("nothing but the sign-in ends that step", GuideWindow.Step.SIGN_IN, window.step)

        post(guide, "action" to "signedin")
        has(get(guide), "2 · Open the page with your playlists.", "Trackhop is looking for a list")
        window.playlists()
        has(get("$guide/band"), "2 · Open the page with your playlists.", "✓ Found 4 playlists")
        assertFalse("the band is no page", "<html" in get("$guide/band"))
        post(guide, "action" to "next")
        assertEquals(GuideStep.PLAYLIST, window.asked)
        window.songs()
        has(get(guide), "3 · Open a playlist and scroll to the end.", "✓ Found 72 songs")
        assertEquals("Trackhop asked nothing by itself", 0, site.calls.size)

        post(guide, "action" to "next")
        val songs = read()
        has(songs, "Are these your songs?", "72 songs in “Summer walk”. The site says there are 72.", "Yes, these are mine", site.playlists[0].songs[0].title, site.playlists[0].songs[4].artist, "value=\"Musicablu\"")
        assertFalse("five songs", site.playlists[0].songs[5].title in songs)
        assertEquals("the window makes room for the reading", true to false, window.kept to window.running)

        // A column with the wrong name, and back.
        post(guide, "action" to "swap", "a" to "title", "b" to "artists")
        val swapped = get(guide).substringAfter("<tbody>").substringBefore("</tr>")
        assertTrue(swapped, swapped.indexOf(site.playlists[0].songs[0].artist) < swapped.indexOf(site.playlists[0].songs[0].title))
        post(guide, "action" to "swap", "a" to "title", "b" to "artists")

        assertEquals("$guide?name=1", post(guide, "action" to "keep", "name" to "  "))
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep", "name" to "Musica Blu"))
        has(get("/connectors/custom.1"), "<h1>Musica Blu</h1>", "made by you · experimental", "ready", "href=\"/syncs/new?src=custom.1\"", "<li>${Site.API}</li>", "GET https://${Site.API}/v2/playlists/{playlist.id}/tracks?limit=50&amp;offset={offset}")
        has(get("/connectors"), "Made by you", "/connectors/custom.1")
        has(get(guide), "name=\"address\"")

        // A source, never a target.
        val form = get("/syncs/new")
        has(form.substringAfter("name=\"src\"").substringBefore("</select>"), "value=\"custom.1\"")
        assertFalse("custom.1" in form.substringAfter("name=\"dst\"").substringBefore("</select>"))
        has(get("/syncs/new?src=custom.1&dst=csv"), "Summer walk (72)", "Old tapes (9)")
        val p = Providers.byId("custom.1")!!
        assertEquals(site.playlists[0].songs.map { it.title }, runBlocking { p.tracks(env, "pl-7a31f0") }.map { it.title })
        assertFalse(p.canWrite)

        // The sign-in is the service's; the trial's is gone. Its hidden page opens where the site asked for the playlists.
        assertNull(env.tokens.get(DiyServices.TRIAL))
        assertEquals(window.name, site.profile("custom.1"))
        assertTrue(site.calls.all { it.hosts == setOf(Site.WEB, Site.API) && it.url.startsWith("https://${Site.API}/") && it.method == "GET" })
        nothingTold()

        assertEquals("/connectors", post("/connectors/custom.1", "action" to "remove"))
        assertNull(env.tokens.get("custom.1"))
        nothingTold()
    }

    /** "No, show another list" goes back to the site, still signed in; nothing is kept of a guide that was left. */
    @Test fun anotherListAndLeaving() {
        shows()
        val first = window.name
        post(guide, "action" to "another")
        assertEquals("another window, the same sign-in", 2 to first, windows.size to window.name)
        post(guide, "action" to "signedin")
        has(get(guide), "3 · Open a playlist and scroll to the end.")
        window.songs(); post(guide, "action" to "next")
        has(read(), "Are these your songs?")
        post(guide, "action" to "over")
        has(get(guide), "name=\"address\"")
        assertNull(env.tokens.get(DiyServices.TRIAL))
        assertEquals(guide, post(guide, "action" to "keep", "name" to "X"))
        assertTrue(ServerDiy.services!!.all().isEmpty())
        // Left while its window is open: that closes too.
        post(guide, "action" to "begin", "address" to address); val w = window
        post(guide, "action" to "over")
        assertEquals(false to false, w.kept to w.running)
    }

    @Test fun aCountThatDoesNotMatchIsSaidAndHeld() {
        site.says = 30
        // Fewer rows than the site counts: asked before anything is read again.
        has(shows(), "Is this the playlist you opened?", "<h3>72 songs</h3>")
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
            shows(); none()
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

    /** Nothing of the user's, of what the site showed or of the sign-in. */
    private fun nothingOfTheirs(text: String) {
        val own = site.playlists.flatMap { p -> listOf(p.id, p.name) + p.songs.flatMap { listOf(it.id, it.title, it.artist, it.album) } } + listOf("Musica Blu", "u-4711", "4711", "elsewhere") + windows.map { it.name }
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
        ServerDiy.forget(); pretend()
        assertFalse("nor after a restart", "become a real" in get("/connectors/custom.1"))
    }

    /** A site nothing was found on: what its page asked, as shapes, and only while it is the site that is not read. */
    @Test fun howAnUnreadableSiteIsMade() {
        DiyDraft.STILL_MS = 0
        assertEquals("nothing at hand", guide, send(request("$guide/send").GET()).to())
        post(guide, "action" to "begin", "address" to address)
        assertEquals("nor while the user signs in", guide, send(request("$guide/send").GET()).to())
        post(guide, "action" to "signedin")
        has(get(guide), "I did not recognise a list on this page.", "Skip: open a playlist directly", "href=\"$guide/send\"")
        window.playlists(); post(guide, "action" to "next")
        window.sees("/v2/me/devices") { """{"devices": [{"kind": "phone"}]}""" }
        has(get(guide), "I did not recognise a list on this page.", "I looked at 2 requests of the site. Nothing was added.")
        val sent = get("$guide/send")
        val text = shown(sent)
        nothingOfTheirs(text)
        val o = Json.parseToJsonElement(text)
        assertEquals("musicablu.example", o.s("site"))
        has(text, "\"path\": \"/v2/users/{code}/playlists\"", "\"trackCount\": \"number\"")
        assertTrue(o.s("result")!!, o.s("result")!!.endsWith("songs"))
        // The page goes on meanwhile: what is saved is what was shown.
        window.sees("/v2/me/friends") { """{"friends": []}""" }
        val sha = Regex("name=\"text\" value=\"([0-9a-f]{64})\"").find(sent)!!.groupValues[1]
        assertEquals(text, form("$guide/send", "action=save&text=$sha").body())
        assertTrue(site.calls.isEmpty())
        window.songs(); post(guide, "action" to "next"); read()
        assertEquals("nor is a site that was read", guide, send(request("$guide/send").GET()).to())
        nothingTold()
    }

    /** A list Trackhop does not repeat is said, and never asked for. */
    @Test fun aListThatIsNotRepeated() {
        DiyDraft.STILL_MS = 0
        post(guide, "action" to "begin", "address" to address); post(guide, "action" to "signedin")
        window.sees(LISTS, host = "api.elsewhere.example") { site.answer("https://${Site.API}$LISTS") }
        has(get(guide), "This site asks for its lists in a way Trackhop does not repeat, to keep your account safe.")
        post(guide, "action" to "next")
        has(get(guide), "2 · Open the page with your playlists.")
        assertTrue(site.calls.isEmpty())
    }

    @Test fun whatGoesWrongOnTheWay() {
        // The playlist first: the list of all of them is looked for on that page too.
        post(guide, "action" to "begin", "address" to address); post(guide, "action" to "signedin")
        post(guide, "action" to "skip"); window.songs(); post(guide, "action" to "next")
        has(get(guide), "I found the songs, but not the list of your playlists", "href=\"/connectors/csv\"", "Open the site")
        assertEquals("the way out is there", 200, send(request("/connectors/csv")).statusCode())
        assertEquals("nothing to keep", "$guide?name=1", post(guide, "action" to "keep", "name" to "Musica Blu"))
        post(guide, "action" to "back")
        assertEquals("the same window, it is still open", 1, windows.size)
        window.playlists(); post(guide, "action" to "next")
        // The site asks for the password in the middle: what was seen goes, and the user begins again signed in.
        window.asksAgain()
        has(get(guide), "The site asked you to sign in, so Trackhop stopped looking at the page.", "1 · Sign in as you usually do.")
        post(guide, "action" to "signedin")
        has(get(guide), "2 · Open the page with your playlists.", "Trackhop is looking for a list")
        // Its user closes it too early, then after the list came.
        window.closed()
        has(get(guide), "The site&#39;s window was closed before Trackhop found your lists.")
        post(guide, "action" to "back"); post(guide, "action" to "signedin"); window.playlists(); window.closed()
        has(get(guide), "✓ Found 4 playlists")
        // The browser cannot do it.
        post(guide, "action" to "over"); post(guide, "action" to "begin", "address" to address)
        window.problem = "browser_error_not_signed_in"; window.step = GuideWindow.Step.FAILED
        get(guide).let { has(it, "Open the site"); assertFalse("no other way is offered", "paste" in it.substringAfter("<main").lowercase()) }
        // The site does not give the songs a second time, or not at all.
        post(guide, "action" to "back"); post(guide, "action" to "signedin"); window.playlists(); post(guide, "action" to "next"); window.songs()
        site.changed = true; post(guide, "action" to "next"); has(read(), "did not give them to me a second time", "Try again")
        site.changed = false; site.down = true
        post(guide, "action" to "again"); has(read(), "The site did not answer")
        site.down = false; site.signedIn.clear()
        post(guide, "action" to "again"); has(read(), "The site did not accept the sign-in. Sign in again, then go on.")
        post(guide, "action" to "back"); post(guide, "action" to "signedin"); window.songs(); post(guide, "action" to "next")
        has(read(), "Are these your songs?")
        nothingTold()
    }

    @Test fun aSiteTrackhopHasAlreadyAndWhatIsNoSite() {
        fun begin(a: String) = post(guide, "action" to "begin", "address" to a)
        assertEquals("$guide?has=deezer", begin("www.deezer.com/en/profile"))
        has(get("$guide?has=deezer"), "Trackhop already has Deezer: connect it from here.", "/connectors/add?service=deezer")
        // One of a module of its own, found on the class path: the server does not name it.
        for (end in listOf("ru", "com")) assertEquals("$guide?has=yandex_music", begin("https://music.yandex.$end/"))
        // Nothing at home, no number, no other port.
        for (a in listOf("", "hello", "192.168.1.20", "https://nas.local/", "localhost:8080", "https://www.musicablu.example:8443/", "http://127.0.0.1/")) assertEquals(a, "$guide?why=address", begin(a))
        has(get("$guide?why=address"), "This is not the address of a website.")
        assertEquals("nobody's words from an address", get(guide), get("$guide?why=call+this+number&has=nobody"))
        assertTrue(windows.isEmpty())
    }

    @Test fun anAddressAtHomeIsNeverCalled() {
        ServerDiy.forget(); pretend("192.168.1.20")
        has(shows(), "did not give them to me a second time")
        assertTrue("a name that leads home", site.calls.isEmpty())
    }

    /** A window opens for whoever has the password, and where there is a browser for it; there is no other way in. */
    @Test fun whoMayOpenAWindow() {
        val begin = arrayOf("action" to "begin", "address" to address)
        ServerDiy.testWindow = null
        assertEquals("$guide?why=browser", post(guide, *begin))
        get(guide).let { assertFalse(it, "name=\"address\"" in it || "type=\"file\"" in it || "cookie" in it.substringAfter("<main").lowercase()) }
        pretend()
        val open = Web(env, Runner(env), Auth(env), null, "test").start(0)
        val before = base
        try {
            base = "http://127.0.0.1:${open.address.port}"
            assertEquals("$guide?why=password", post(guide, *begin))
            assertFalse("name=\"address\"" in get(guide))
        } finally { open.stop(0); base = before }
        assertTrue(windows.isEmpty())
        // The old ways in are no ways any more.
        for (p in listOf("$guide/file", "$guide/teach")) assertTrue(p, post(p, "x" to "y").startsWith("status 404"))
        assertEquals(guide, post(guide, "action" to "cookies", "cookies" to "sid=1"))
        assertTrue(ServerDiy.services!!.all().isEmpty() && windows.isEmpty())
    }

    /** Where the browser is a container's its window is in Trackhop's page, for that page alone. */
    @Test fun theContainersWindowIsInThePage() {
        BrowserEngine.place = object : BrowserPlace {
            override val name = "pretend"; override val shown = true; override fun version() = "1"
            override fun window(profile: String, start: WindowStart): PlainWindow = throw BrowserException("browser_error_start", "pretend")
            override fun read(profile: String): BrowserSession = throw BrowserException("browser_error_start", "pretend")
            override fun driven(profile: String, start: WindowStart): BrowserSession = throw BrowserException("browser_error_start", "pretend")
            override fun forget(profile: String) = Unit
            override fun startPage(next: String?) = StartPage(next)
        }
        assertEquals("$guide", send(request("$guide/browser").GET()).to())
        post(guide, "action" to "begin", "address" to address, "width" to "9000", "height" to "10", "scale" to "2", "language" to "it-IT", "timeZone" to "Europe/Rome")
        assertEquals(listOf(1280, 420, 2, "it-IT", "Europe/Rome"), window.a.look.let { listOf(it.width, it.height, it.scale, it.language, it.timeZone) })
        assertEquals("$guide/browser", send(request(guide).GET()).to())
        has(get("$guide/browser"), "<canvas", "1 · Sign in as you usually do.", "id=\"diy-band\"")
        fun code(path: String, ticket: String?, method: String = "GET") = send(request("$guide/browser/$path").apply { ticket?.let { header(TICKET, it) } }.method(method, HttpRequest.BodyPublishers.noBody())).statusCode()
        val first = send(request("$guide/browser/take").POST(HttpRequest.BodyPublishers.noBody())).body()
        assertEquals(listOf(403, 403, 204), listOf(code("input", null, "POST"), code("input", "wrong", "POST"), code("input", first, "POST")))
        val second = send(request("$guide/browser/take").POST(HttpRequest.BodyPublishers.noBody())).body()
        assertEquals("one page at a time", listOf(403, 204), listOf(code("input", first, "POST"), code("input", second, "POST")))
        post(guide, "action" to "signedin"); window.playlists(); post(guide, "action" to "next"); window.songs(); post(guide, "action" to "next")
        has(read(), "Are these your songs?")
        assertEquals("the window is over", guide, send(request("$guide/browser").GET()).to())
        assertEquals(204, send(request("$guide/band").GET()).statusCode())
    }

    @Test fun aNewSignInWhenTheOldOneExpired() {
        val s = add()
        site.signedIn.clear()
        assertTrue(runCatching { runBlocking { Providers.byId("custom.1")!!.playlists(env) } }.isFailure)
        assertEquals(State.SIGN_IN, s.get(1)!!.state)
        has(get("/connectors/custom.1"), "Musica Blu needs you to sign in again. Its syncs are stopped, nothing was removed.", "value=\"visit\"")
        val before = window.name
        // Left before it is done: what was there stays.
        assertEquals(guide, post("/connectors/custom.1", "action" to "visit"))
        assertEquals("in the profile it has", before to "custom.1", window.name to window.a.visit!!.first)
        assertEquals("/connectors/custom.1", post(guide, "action" to "over"))
        assertEquals(before to State.SIGN_IN, site.profile("custom.1") to s.get(1)!!.state)
        post("/connectors/custom.1", "action" to "visit")
        has(get(guide), "1 · Sign in as you usually do.")
        post(guide, "action" to "signedin")
        assertEquals("/connectors/custom.1", send(request(guide).GET()).to())
        assertEquals(State.READY, s.get(1)!!.state)
        assertEquals(4, runBlocking { Providers.byId("custom.1")!!.playlists(env) }.size)
        post("/connectors/custom.1", "action" to "signout")
        assertEquals(State.SIGN_IN, s.get(1)!!.state)
        assertNull(env.tokens.get("custom.1"))
        nothingTold()
    }

    @Test fun aSiteThatChangedIsTaughtAgain() {
        val s = add()
        site.changed = true
        assertTrue(runCatching { runBlocking { Providers.byId("custom.1")!!.playlists(env) } }.isFailure)
        assertEquals(State.CHANGED, s.get(1)!!.state)
        has(get("/connectors/custom.1"), "Musica Blu has changed its site: I can no longer read it.", "Teach it again (2 minutes)")
        site.changed = false
        has(shows("/connectors/custom.1", "action" to "teach"), "Are these your songs?")
        assertEquals("/connectors/custom.1", post(guide, "action" to "keep"))
        assertEquals(listOf("Musica Blu" to State.READY), s.all().map { it.name to it.state })
        assertEquals(window.name, site.profile("custom.1"))
    }

    /** One that came with a backup is a name and a page: nothing goes anywhere until its user showed it again, whatever else came with it. */
    @Test fun aReceivedServiceIsShownAgainOrRemoved() {
        val saved = add().saved()!!
        ServerDiy.services!!.remove(1)
        site.calls.clear()
        ServerDiy.services!!.restore(saved)
        val s = ServerDiy.services!!.all().single()
        assertEquals(State.RECEIVED, s.state)
        env.tokens.set(s.id, BrowserRecipeTransport.tokens(windows.first().name, address, BrowserIdentity("Test/1")))
        val page = get("/connectors/${s.id}")
        has(page, "Musica Blu came with a file, which holds only its name and its site: musicablu.example.", "Teach it again (2 minutes)", "value=\"remove\"")
        for (w in listOf("Allow", "value=\"allow\"", "value=\"visit\"", Site.API)) assertFalse(w, w in page.substringAfter("<main"))
        for (a in listOf("allow", "visit")) post("/connectors/${s.id}", "action" to a)
        assertEquals(State.RECEIVED, ServerDiy.services!!.get(s.number)!!.state)
        assertFalse("not among the sources", s.id in get("/syncs/new"))
        api("GET", "services/${s.id}/playlists"); api("GET", "diy"); get("/connectors")
        assertTrue(runCatching { runBlocking { Providers.byId(s.id)!!.tracks(env, "pl-7a31f0") } }.isFailure)
        assertEquals("nothing was sent", 0, site.calls.size)
        assertEquals("nor is it offered to be sent", "/connectors/${s.id}", send(request("/connectors/${s.id}/send").GET()).to())

        has(shows("/connectors/${s.id}", "action" to "teach"), "Are these your songs?")
        assertEquals("/connectors/${s.id}", post(guide, "action" to "keep"))
        assertEquals("the same service, so its syncs go on", "Musica Blu" to State.READY, ServerDiy.services!!.get(s.number)!!.let { it.name to it.state })
        assertEquals(4, runBlocking { Providers.byId(s.id)!!.playlists(env) }.size)
    }

    // ------------------------------------------------------------------ the log

    /** Its name and its site are in no line, from the moment it is written: in the file, on the page, in the output. */
    @Test fun theLogNeverNamesIt() {
        val out = ByteArrayOutputStream(); val was = System.out
        add()
        Log.init(env.dataDir)
        System.setOut(PrintStream(out, true, "UTF-8"))
        try {
            env.log("sync", "Musica Blu: 72 songs read")
            Log.add("web", "no answer from https://${Site.API}/v2/playlists/pl-7a31f0/tracks")
        } finally { System.setOut(was) }
        for (t in listOf(out.toString("UTF-8"), File(env.dataDir, "songport.log").readText(), Log.recent().joinToString("\n"))) {
            assertTrue(t, "service 1: 72 songs read" in t && "no answer from" in t)
            for (w in listOf("Musica Blu", "musicablu", "pl-7a31f0")) assertFalse("\"$w\" in $t", w in t)
        }
    }

    // ------------------------------------------------------------------ the API and the command line

    @Test fun theSameOverTheApi() {
        assertEquals(200 to JsonArray(emptyList()), api("GET", "diy"))
        add()
        // The list, which an assistant sees, is what it is called and how it is: not where it goes.
        assertEquals(200 to Json.parseToJsonElement("""[{"id": "custom.1", "name": "Musica Blu", "state": "ready"}]"""), api("GET", "diy"))
        val one = api("GET", "diy/custom.1").second
        assertEquals(listOf("custom.1", "Musica Blu", "ready", "false"), listOf("id", "name", "state", "canWrite").map { one.s(it) })
        assertEquals(listOf("playlists", "songs"), one.jsonObject["asks"]!!.jsonArray.map { it.s("what") })
        assertTrue(one.s("page")!!.endsWith("/connectors/custom.1"))
        assertFalse("no sign-in in an answer", window.name in one.toString())
        assertEquals(4, api("GET", "services/custom.1/playlists").second.jsonArray.size)
        assertEquals(400, api("POST", "syncs", """{"source": {"service": "csv", "playlist": "x"}, "target": {"service": "custom.1", "playlist": "pl-7a31f0"}}""").first)

        assertEquals("sign_in", api("DELETE", "diy/custom.1/sign-in").second.s("state"))
        assertEquals(404, api("GET", "diy/custom.7").first)
        // What needs its user in front of the site is on the pages alone.
        for ((m, p) in listOf("PUT" to "diy/draft", "POST" to "diy/custom.1/allow", "PUT" to "diy/custom.1/sign-in", "POST" to "diy")) assertTrue("$m $p", api(m, p, "{}").first in setOf(403, 404, 405))

        // A token that may only read sees the list and changes nothing.
        val reads = Api.newToken(env, setOf(Scopes.READ, Scopes.SYNCS_RUN, Scopes.SETTINGS))
        assertEquals(200, api("GET", "diy", with = reads).first)
        for ((m, p) in listOf("DELETE" to "diy/custom.1/sign-in", "DELETE" to "diy/custom.1")) assertEquals("$m $p", 403, api(m, p, "{}", reads).first)
        token = Api.newToken(env)
        assertEquals(200, api("DELETE", "diy/custom.1").first)
        assertEquals(200 to JsonArray(emptyList()), api("GET", "diy"))

        for (c in ApiDocs.CALLS.filter { it.path.startsWith("/diy") && it.method != "GET" }) assertEquals(c.path, Scopes.FULL, Scopes.ROUTES[c.method + " " + c.path.replace(Regex("\\{\\w+}"), "{}")])
        assertEquals(4, ApiDocs.CALLS.count { it.path.startsWith("/diy") })
        assertEquals(listOf("list_own_services"), Mcp.toolNames.filter { "own" in it })
        assertEquals(Scopes.READ, Scopes.TOOLS["list_own_services"])
        nothingTold()
    }

    @Test fun theSameOnTheCommandLine() {
        has(cli("diy").second, "No service made by you", "/connectors/missing")
        add()
        has(cli("diy").second, "Musica Blu  (custom.1)  ready, read only")
        assertFalse("the list says no address", "musicablu" in cli("diy").second + cli("diy", "--json").second)
        has(cli("diy", "show", "1").second, "It goes to: ", Site.API, "GET https://${Site.API}/v2/playlists/{playlist.id}/tracks", "/connectors/custom.1")
        has(cli("playlists", "custom.1").second, "Summer walk")
        has(cli("diy", "signout", "Musica Blu").second, "needs you to sign in")
        assertEquals(0, cli("diy", "rm", "custom.1").first)
        assertEquals(1, cli("diy", "show", "custom.1").first)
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
        for (p in listOf(guide, "/connectors/custom.1")) assertEquals(p, unknown, get(p))
        for (p in listOf("browser", "band", "send")) assertEquals(p, get("/connectors/nothing-here/$p").replace("nothing-here", "missing"), get("$guide/$p"))
        assertEquals(api("GET", "nothing-here").second.toString().replace("nothing-here", "diy"), api("GET", "diy").second.toString())
        assertTrue(ApiDocs.CALLS.none { it.path.startsWith("/diy") } && Cli.COMMANDS.none { it.name == "diy" } && "list_own_services" !in Mcp.toolNames)
        assertEquals(2, cli("diy").first)
        // The Microsoft Store's package never has it.
        showDiy(true)
        ServerDiy.install(env, officialOnly = true)
        assertNull(ServerDiy.services)
        assertEquals(unknown, get(guide))
        // Nor the iPhone app, which has no browser to show a site in.
        try { Auth.appRedirect = "songport://callback"; ServerDiy.install(env, officialOnly = false); assertNull(ServerDiy.services) } finally { Auth.appRedirect = null }
        ServerDiy.install(env, officialOnly = false)
        assertNotNull(ServerDiy.services)
    }

    /** The words of the app's own guide, in the server's language, where the app has them. */
    @Test fun theWordsAreTheApps() {
        assertEquals("Can't find your service? Add it yourself", Strings.load(null).text("diy_cant_find"))
        assertTrue(Strings.load("it").text("diy_cant_find").let { it != "diy_cant_find" && "Can't" !in it })
        assertFalse("only these of that build", Strings.load(null).has("plugins24_note_badge"))
        // The app's, and the few only a computer needs, from the server's own texts.
        val web = Web(env, Runner(env), Auth(env), null, "test")
        assertEquals(Strings.english.text("diy_cant_find"), web.diyText("diy_cant_find"))
        assertEquals("Sign out", web.diyText("diy_server_sign_out"))
    }
}
