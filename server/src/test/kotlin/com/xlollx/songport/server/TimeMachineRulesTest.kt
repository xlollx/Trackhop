package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.PlaylistHistory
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

/** The playlist time machine and the playlists by rules on Desktop and Docker: API, command line and pages, against a real server. */
class TimeMachineRulesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var data: java.io.File
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private class Mem(override val serviceId: String, override val displayName: String) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        /** Songs it counts and does not give. */
        var lost = 0
        var reads = 0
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
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, "List $id", t.size + lost) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { reads++; lists[playlistId]?.toList() } ?: throw IllegalStateException("no playlist $playlistId")
        override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists[playlistId]?.removeAll { t -> tracks.any { it.id == t.id } } } }
    }

    private val mem = Mem("mem", "Mem")
    private fun t(n: Int, year: Int = 1990 + n) = Track("s$n", "Song $n", listOf("Band $n"), year = year)

    @Before fun start() {
        installServerConnectors()
        Providers.testDoubles = listOf(mem)
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        mem.lists["a/b"] = (1..5).map { t(it) }.toMutableList()
        mem.lists["q"] = mutableListOf(t(2), t(20), t(21, year = 0))
    }

    @After fun stop() { rereadPause(3_000); server.stop(0); LocalKey.reset(); Providers.testDoubles = emptyList() }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonObject {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body()).let { it as? JsonObject ?: JsonObject(mapOf("list" to it)) }
    }

    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content
    private fun JsonObject.titles(k: String) = this[k]!!.jsonArray.map { it.jsonObject.s("title") }

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    /** The engine's pause before it asks a service again. */
    private fun rereadPause(ms: Long) { Class.forName("com.xlollx.songport.sync.SyncEngineKt").getMethod("setShrinkRereadMs", Long::class.java).invoke(null, ms) }

    private fun waitTask(id: String) {
        repeat(200) { if (api("GET", "tasks/$id").s("done") == "true") return; Thread.sleep(50) }
        error("the task did not end")
    }

    private val day = 24 * 60 * 60_000L

    /** Yesterday 1 to 7, now 1 to 5 and one more. */
    private fun changed() {
        PlaylistHistory.record(env, mem, "a/b", "Road", (1..7).map { t(it) }, System.currentTimeMillis() - 3 * day)
        PlaylistHistory.record(env, mem, "a/b", "Road", (1..5).map { t(it) }, System.currentTimeMillis() - day)
        mem.lists["a/b"]!! += t(9)
    }

    private val road = "timemachine/mem/a%2Fb"

    @Test fun thePlaylistGoesBackThroughTheApi() {
        changed()
        val all = api("GET", "timemachine")
        assertEquals("90", all.s("days"))
        assertEquals("a/b", all["playlists"]!!.jsonArray.single().jsonObject.s("playlist"))
        val versions = api("GET", road)["versions"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("0" to "2", "0" to "0"), versions.map { it.s("came") to it.s("left") })
        assertEquals("nothing is asked of the service to look", 0, mem.reads)
        val first = versions.last().s("id")
        assertEquals(listOf("Song 6", "Song 7"), api("GET", "$road/$first?with=${versions.first().s("id")}").titles("leftSince"))
        val now = api("GET", "$road/$first?with=now")
        assertEquals(listOf("Song 9"), now.titles("cameSince"))
        assertEquals(listOf("missing", "copy", "exact"), now["ways"]!!.jsonArray.map { it.jsonPrimitive.content })
        api("POST", "$road/$first/restore", """{"how":"all"}""", 400)
        waitTask(api("POST", "$road/$first/restore", """{"how":"missing"}""", 202).s("task"))
        assertEquals(listOf(1, 2, 3, 4, 5, 9, 6, 7).map { "s$it" }, mem.lists["a/b"]!!.map { it.id })
        val seen = api("GET", "$road/$first?with=now").s("seen")
        waitTask(api("POST", "$road/$first/restore", """{"how":"exact","seen":"$seen"}""", 202).s("task"))
        assertEquals((1..7).map { "s$it" }, mem.lists["a/b"]!!.map { it.id })
        api("POST", "$road/$first/restore", """{"how":"exact","seen":"$seen"}""", 409)
        api("PATCH", "timemachine", """{"days": 5}""", 400)
        assertEquals("0", api("PATCH", "timemachine", """{"days": 0}""").s("days"))
        api("GET", road, code = 404)
    }

    @Test fun theTimeMachinesPages() {
        changed()
        assertTrue(page("/tools/timemachine").body().contains("<b>Road</b>"))
        val id = PlaylistHistory.head(env, "mem", "a/b")!!.versions.first().at.let { "s$it" }
        assertTrue(page("/tools/timemachine?service=mem&playlist=a%2Fb").body().contains("moment=$id"))
        val one = page("/tools/timemachine?service=mem&playlist=a%2Fb&moment=$id").body()
        assertTrue(one, one.contains("Left since (2)") && one.contains("Came since (1)") && one.contains("Put back the songs that left"))
        val r = page("/tools/timemachine", mapOf("service" to "mem", "playlist" to "a/b", "moment" to id, "how" to "COPY"))
        assertTrue(r.headers().firstValue("Location").get().startsWith("/tools/task/"))
        waitTask(r.headers().firstValue("Location").get().substringAfterLast('/'))
        assertTrue(mem.lists.keys.any { it.startsWith("Road (") })
        assertEquals("the playlist itself is not touched", 6, mem.lists["a/b"]!!.size)
        assertEquals(404, page("/tools/timemachine?service=mem&playlist=none").statusCode())
    }

    /** The page said one song would go; one more came meanwhile: it is shown before anything is removed. */
    @Test fun noSongGoesThatThePageDidNotShow() {
        changed()
        val id = PlaylistHistory.head(env, "mem", "a/b")!!.versions.first().at.let { "s$it" }
        val here = "/tools/timemachine?service=mem&playlist=a%2Fb&moment=$id"
        fun seen() = Regex("""name="seen" value="([0-9a-f]+)"""").findAll(page(here).body()).last().groupValues[1]
        fun tap(seen: String) = page("/tools/timemachine", mapOf("service" to "mem", "playlist" to "a/b", "moment" to id, "how" to "EXACT", "seen" to seen)).headers().firstValue("Location").get()
        val before = seen()
        assertEquals(before, api("GET", "$road/$id?with=now").s("seen"))
        mem.lists["a/b"]!! += t(10)
        assertTrue(tap(before).contains("err=Other+songs"))
        api("POST", "$road/$id/restore", """{"how":"exact","seen":"$before"}""", 409)
        assertEquals(7, mem.lists["a/b"]!!.size)
        waitTask(tap(seen()).also { assertTrue(it, it.startsWith("/tools/task/")) }.substringAfterLast('/'))
        assertEquals((1..7).map { "s$it" }, mem.lists["a/b"]!!.map { it.id })
    }

    /** A list the service does not give whole: nothing is written to it, and every door says why. */
    @Test fun notReadWholeOnlyACopyIsPossibleAndTheRulesSaySo() {
        changed()
        rereadPause(0)
        mem.lost = 6
        val versions = api("GET", road)["versions"]!!.jsonArray.map { it.jsonObject }
        val now = api("GET", "$road/${versions.last().s("id")}?with=now")
        assertEquals(listOf("copy"), now["ways"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(now.s("problem"), now.s("problem").contains("6") && now.s("problem").contains("12"))
        assertEquals(now.s("problem"), api("POST", "$road/${versions.last().s("id")}/restore", """{"how":"missing"}""", 409).s("error"))
        assertTrue(cli("timemachine", "show", "mem", "Road", versions.last().s("id"), "--compare", "now").second.contains(now.s("problem")))
        assertEquals(6, mem.lists["a/b"]!!.size)

        val id = api("POST", "rules", """{"name":"Mix","from":[{"service":"mem","playlist":"a/b"}]}""", 201).s("id")
        assertTrue(api("GET", "rules/$id/tracks", code = 502).toString().contains("List a/b"))
        mem.lost = 0
        assertEquals(6, api("GET", "rules/$id/tracks")["tracks"]!!.jsonArray.size)
    }

    /** What is hidden stays hidden, whatever the look says of buttons; Enter in the rules' form saves in every browser. */
    @Test fun hiddenIsHidden() {
        assertTrue(Html.CSS.contains("[hidden]{display:none!important}"))
        assertTrue(page("/tools/rules/new").body().contains("""<button name="do" value="save" class="sr""""))
    }

    @Test fun rulesAreMadeReadAndUsedByASync() {
        val made = api("POST", "rules", """{"name":"Mix","from":[{"service":"mem","playlist":"a/b"},{"service":"mem","playlist":"q"}],"yearFrom":1992,"limit":10}""", 201)
        val id = made.s("id")
        assertEquals("List a/b", made["from"]!!.jsonArray[0].jsonObject.s("name"))
        val now = api("GET", "rules/$id/tracks")
        assertEquals(listOf("Song 2", "Song 3", "Song 4", "Song 5", "Song 20"), now.titles("tracks"))
        assertEquals(listOf("year"), now["unjudged"]!!.jsonArray.single().jsonObject["missing"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("Song 3", "Song 4", "Song 5"), api("POST", "rules/preview", """{"id":"$id","minus":[{"service":"mem","playlist":"q"}],"from":[{"service":"mem","playlist":"a/b"}]}""").titles("tracks"))
        assertEquals("a preview saves nothing", 0, api("GET", "rules/$id")["minus"]!!.jsonArray.size)
        api("POST", "rules", """{"name":"Mix","from":[{"service":"mem","playlist":"nope"}]}""", 400)
        api("POST", "rules", """{"name":"Mix","from":[]}""", 400)
        api("PATCH", "rules/$id", """{"yearFrom":"soon"}""", 400)
        api("PATCH", "rules/$id", """{"from":[{"service":"rules","playlist":"$id"}]}""", 400)
        assertEquals("1995", api("PATCH", "rules/$id", """{"yearTo":1995}""").s("yearTo"))
        val sync = api("POST", "syncs", """{"source":{"service":"rules","playlist":"$id"},"target":{"service":"mem"},"changes":"mirror"}""", 201)
        assertEquals("Mix", sync.s("name"))
        assertTrue(api("DELETE", "rules/$id", code = 409).toString().contains("Mix"))
        api("DELETE", "syncs/${sync.s("id")}")
        api("DELETE", "rules/$id")
        assertTrue(RulesProvider.lists(env).isEmpty())
    }

    @Test fun theRulesFormKeepsWhatIsTypedFromStepToStep() {
        assertTrue(page("/tools/rules").body().contains("No playlist by rules yet."))
        val one = page("/tools/rules/new", mapOf("name" to "Mine <b>", "artists" to "Band 2, Band 3", "service" to "mem", "do" to "service"))
        assertTrue(one.body(), one.body().contains("""value="Mine &lt;b&gt;"""") && one.body().contains("""<option value="q">List q</option>"""))
        val added = page("/tools/rules/new", mapOf("name" to "Mine", "artists" to "Band 2", "service" to "mem", "playlist" to "a/b", "do" to "from")).body()
        assertTrue(added.contains("List a/b") && added.contains("""value="Band 2""""))
        val from = """[{"provider":"mem","playlistId":"a/b","name":"List a/b"}]"""
        val seen = page("/tools/rules/new", mapOf("name" to "Mine", "from" to from, "artists" to "Band 2", "do" to "preview")).body()
        assertTrue(seen, seen.contains("Songs: 1") && RulesProvider.lists(env).isEmpty())
        assertTrue(page("/tools/rules/new", mapOf("name" to "Mine", "from" to from, "limit" to "x", "do" to "save")).body().contains("cannot be below zero"))
        assertEquals(303, page("/tools/rules/new", mapOf("name" to "Mine", "from" to from, "do" to "save")).statusCode().let { if (it == 302) 303 else it })
        val id = RulesProvider.lists(env).single().id
        env.store.updateSettings { it.copy(connectors = listOf("csv"), connectorsInit = true) } // the form wants a service added
        val sync = page("/syncs/new?src=rules&dst=mem&srcPlaylist=$id").body()
        assertTrue(sync, sync.contains("""<option value="$id" selected>Mine"""))
        assertTrue("the whole result by default, what leaves the rules leaves the target", sync.contains("""name="changes" value="mirror" checked"""))
        env.store.upsertJob(SyncJob("j", "Uses it", PlaylistRef("rules", id, "Mine"), PlaylistRef("mem", "q", "q")))
        assertTrue(page("/tools/rules/$id", mapOf("do" to "delete")).headers().firstValue("Location").get().contains("err="))
        assertEquals(1, RulesProvider.lists(env).size)
    }

    private fun openFile(text: String, origin: String = base): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("$base/tools/rules/open")).header("Authorization", auth).header("Origin", origin).header("Content-Type", "multipart/form-data; boundary=b")
            .POST(HttpRequest.BodyPublishers.ofString("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.json\"\r\nContent-Type: application/json\r\n\r\n$text\r\n--b--\r\n")).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    /** Every field of the form on [html], as a browser would send it. */
    private fun fields(html: String): Map<String, String> {
        fun plain(v: String) = v.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        return Regex("<input type=\"(?:hidden|text|number)\"[^>]*name=\"([^\"]+)\"[^>]*value=\"([^\"]*)\"").findAll(html.substringAfter("action=\"/tools/rules/new\"")).associate { it.groupValues[1] to plain(it.groupValues[2]) }
    }

    @Test fun rulesGoToAnotherServerAsAFile() {
        // A service the user has added, as the page offers it.
        Providers.install(Providers.engineFactories() + Providers.Factory("mem") { mem })
        env.store.updateSettings { it.copy(connectors = listOf("mem")) }
        val made = api("POST", "rules", """{"name":"Nineties è","from":[{"service":"mem","playlist":"a/b"}],"minus":[{"service":"mem","playlist":"q"}],"yearFrom":1990,"yearTo":1999}""", 201)
        assertTrue(page("/tools/rules/${made.s("id")}").body().contains("href=\"/tools/rules/${made.s("id")}/file\""))
        val file = page("/tools/rules/${made.s("id")}/file")
        assertEquals("application/json", file.headers().firstValue("Content-Type").get().substringBefore(';'))
        assertEquals("attachment; filename=\"Nineties _.rules.json\"; filename*=UTF-8''Nineties%20%C3%A8.rules.json", file.headers().firstValue("Content-Disposition").get())
        assertFalse(file.body(), made.s("id") in file.body() || "tester" in file.body())
        assertEquals(404, page("/tools/rules/nope/file").statusCode())
        api("DELETE", "rules/${made.s("id")}")

        // Both lists are here: the form is filled in, and Save keeps it.
        val here = openFile(file.body())
        assertEquals(200, here.statusCode())
        assertTrue(here.body(), "Nineties è" in here.body() && "nothing is kept until you press Save" in here.body() && "To choose" !in here.body())
        assertTrue("opening keeps nothing", RulesProvider.lists(env).isEmpty())
        val kept = page("/tools/rules/new", fields(here.body()) + ("do" to "save"))
        assertEquals(303, kept.statusCode())
        RulesProvider.lists(env).single().let { l ->
            assertEquals(listOf("a/b") to listOf("q"), l.from.map { it.playlistId } to l.minus.map { it.playlistId })
            assertEquals(Triple("Nineties è", 1990, 1999), Triple(l.name, l.yearFrom, l.yearTo))
        }
        RulesProvider.delete(env, RulesProvider.lists(env).single().id)

        // One of them is not: said, not saved, and another put in its place.
        val away = openFile(file.body().replace("\"a/b\"", "\"zz\"")).body()
        assertTrue(away, "<b>To choose</b> · Mem" in away && "value=\"put:from:0\"" in away && "value=\"put:minus:0\"" !in away)
        val early = page("/tools/rules/new", fields(away) + ("do" to "save"))
        assertEquals(200, early.statusCode())
        assertTrue(early.body(), "Some lists are not here" in early.body())
        assertTrue(RulesProvider.lists(env).isEmpty())
        val put = page("/tools/rules/new", fields(early.body()) + mapOf("do" to "put:from:0", "service" to "mem", "playlist" to "a/b")).body()
        assertFalse(put, "To choose" in put)
        assertEquals(303, page("/tools/rules/new", fields(put) + ("do" to "save")).statusCode())
        assertEquals(listOf("a/b"), RulesProvider.lists(env).single().from.map { it.playlistId })
    }

    @Test fun aFileFromAStrangerDoesNoHarm() {
        fun said(text: String) = page(openFile(text).headers().firstValue("Location").orElse("")).body()
        assertTrue("This is not a file of a playlist by rules." in said("hello"))
        assertTrue("This file is too big" in said("""{"trackhop":"rules","version":1,"x":"${"a".repeat(300_000)}"}"""))
        assertTrue("made by a newer Trackhop" in said("""{"trackhop":"rules","version":9}"""))
        assertTrue("“yearFrom” has a value that cannot be used" in said("""{"trackhop":"rules","version":1,"yearFrom":"x"}"""))
        val odd = openFile("""{"trackhop":"rules","version":1,"name":"<script>alert(1)</script>","artists":["\"><img src=x>"],"from":[{"service":"mem\u002e","playlist":"\"><b>","name":"<i>x</i>"}]}""").body()
        assertFalse(odd, "<script>alert" in odd || "<img src=x" in odd || "<i>x" in odd || "\"><b>" in odd)
        assertEquals("another site cannot send one", 403, openFile("{}", origin = "https://example.org").statusCode())
        assertEquals("/tools/rules", page("/tools/rules/open").headers().firstValue("Location").get())
        assertTrue(RulesProvider.lists(env).isEmpty())
    }

    @Test fun bothFromTheCommandLine() {
        changed()
        assertTrue(cli("timemachine").second.contains("Road  (Mem): 2 versions"))
        val shown = cli("timemachine", "show", "mem", "Road")
        assertEquals(shown.second, 0, shown.first)
        val first = shown.second.trim().lines().last().substringBefore(' ')
        val diff = cli("timemachine", "show", "mem", "road", first, "--compare", "now").second
        assertTrue(diff, diff.contains("Left since:\n  Band 6 - Song 6\n  Band 7 - Song 7\nCame since:\n  Band 9 - Song 9"))
        assertEquals(0, cli("timemachine", "restore", "mem", "Road", first, "missing", "--wait").first)
        assertEquals(8, mem.lists["a/b"]!!.size)
        assertEquals(0, cli("timemachine", "forget", "mem", "Road").first)

        val made = cli("rules", "set", "Mix", "--from", "mem:List a/b", "--from", "mem:q", "--minus", "mem:none", "--year", "1990-1999")
        assertEquals("a playlist that is not there", 1, made.first)
        val ok = cli("rules", "set", "Mix", "--from", "mem:List a/b", "--from", "mem:q", "--year", "1990-1999", "--artist", "Band 2", "--artist", "Band 21")
        assertEquals(ok.second, 0, ok.first)
        val now = cli("rules", "show", "mix").second
        assertTrue(now, now.contains("1. Band 2 - Song 2") && now.contains("Could not be judged (left out):\n  Band 21 - Song 21  (no year)"))
        assertEquals(0, cli("rules", "set", "mix", "--artist", "none", "--year", "none", "--limit", "3").first)
        assertEquals(3 to 0, RulesProvider.lists(env).single().let { it.limit to (it.yearFrom + it.artists.size) })
        assertEquals(2, cli("rules", "set", "mix", "--year", "ninety").first)
        assertEquals(0, cli("rules", "rm", "Mix").first)
        assertFalse(cli("rules").second.contains("Mix"))
    }

    // ------------------------------------------------------------------ a merge kept up to date

    private fun ran(sync: String, times: Int = 1) {
        repeat(2_400) { if (env.store.data.reports.count { it.jobId == sync } >= times) return; Thread.sleep(25) }
        error("the sync did not run")
    }
    private fun all() = mem.lists["All in one"]?.map { it.id }.orEmpty()

    /** Two lists that are new every week: one form makes the merge that follows them, and says what it made. */
    @Test fun aMergeIsKeptUpToDateFromThePlaylistsPage() {
        val files = com.xlollx.songport.providers.LocalFilesProvider
        fun week(name: String, songs: List<Int>) = kotlinx.coroutines.runBlocking { files.deletePlaylist(env, name); files.importTracks(env, name, songs.map { t(it) }) }
        fun merged() = kotlinx.coroutines.runBlocking { files.tracks(env, "All in one").map { it.title.substringAfter(' ').toInt() } }
        env.store.updateSettings { it.copy(connectors = listOf("csv"), connectorsInit = true) }
        week("Radar", listOf(1, 2, 3)); week("Found", listOf(3, 4))
        val card = page("/playlists/csv/Radar").body()
        assertTrue(card, listOf("Keep it up to date", "Only the songs they have now", "Keep every song", "How often").all { it in card })
        assertFalse("kept up to date, it is never by hand", card.contains("""<option value="0">manual"""))
        val form = mapOf("action" to "make", "op" to "merge", "with" to "Found", "dedupe" to "on", "keep" to "on", "songs" to "now", "every" to "1440", "at" to "07:30", "name" to "All in one")
        val seen = page("/playlists/csv/Radar", form + ("preview" to "1")).body()
        assertTrue(seen, seen.contains("""name="keep" value="on"""") && env.store.data.jobs.isEmpty() && RulesProvider.lists(env).isEmpty())
        val to = page("/playlists/csv/Radar", form).headers().firstValue("Location").get()
        val job = env.store.data.jobs.single()
        assertTrue(to, to.startsWith("/syncs/${job.id}?ok="))
        assertTrue(page(to).body().contains("Trackhop is making “All in one” from 2 playlists and will keep it up to date (daily at 07:30): change how often in its sync, and which playlists in Tools › Playlists by rules."))
        ran(job.id)
        assertEquals(listOf(1, 2, 3, 4), merged())
        week("Radar", listOf(30, 31))
        api("POST", "syncs/${job.id}/run", code = 202)
        ran(job.id, 2)
        assertEquals("the songs of this week", setOf(30, 31, 3, 4), merged().toSet())
        val wrong = page("/playlists/csv/Radar", form - "with").headers().firstValue("Location").get()
        assertTrue(wrong, wrong.contains("err=Pick+at+least+two"))
        assertEquals(1 to 1, env.store.data.jobs.size to RulesProvider.lists(env).size)
    }

    @Test fun aMergeIsKeptUpToDateThroughTheApi() {
        fun ask(body: String, code: Int) = api("POST", "rules/merge", """{"service":"mem",$body}""", code)
        ask(""""playlists":["q"]""", 400); ask(""""playlists":["q","nope"]""", 400); ask(""""playlists":["q","a/b"],"songs":"some"""", 400)
        ask(""""playlists":["q","a/b"],"schedule":"manual"""", 400); ask(""""playlists":["q","a/b"],"at":"soon"""", 400)
        assertTrue("nothing left behind", env.store.data.jobs.isEmpty() && RulesProvider.lists(env).isEmpty())
        val made = ask(""""playlists":["q","List a/b"],"name":"All in one","songs":"all","days":[1,5],"at":"8:00"""", 201)
        val sync = made["sync"]!!.jsonObject
        assertEquals("Mon, Fri at 08:00", sync.s("timing"))
        assertEquals(listOf("q", "a/b"), made["rules"]!!.jsonObject["from"]!!.jsonArray.map { it.jsonObject.s("playlist") })
        assertTrue(env.store.data.jobs.single().archive)
        assertTrue("its first run is asked for as any other", env.store.data.reports.isEmpty() && "All in one" !in mem.lists)
        assertEquals(Scopes.SYNCS_MANAGE, Scopes.forRoute("POST", listOf("rules", "merge")))
        api("GET", "rules/merge", code = 405)
    }

    @Test fun aMergeIsKeptUpToDateFromTheCommandLine() {
        val r = cli("newfrom", "mem", "List q", "merge", "--with", "a/b", "--keep", "now", "--schedule", "weekly", "--days", "mon", "--name", "All in one")
        assertEquals(r.second, 0, r.first)
        assertTrue(r.second, r.second.startsWith("Trackhop is making “All in one” from 2 playlists and will keep it up to date (every Mon at 09:00)"))
        ran(env.store.data.jobs.single().id)
        assertEquals(7, all().size)
        assertEquals(2, cli("newfrom", "mem", "List q", "copy", "--keep", "now").first)
        assertEquals(1, cli("newfrom", "mem", "List q", "merge", "--keep", "now").first)
    }

    // ------------------------------------------------------------------ a run's own way back (RunUndoWeb)

    /** A sync from "q" to "a/b", removals too, that has just run: 2 stays, 20 and 21 came, the others went. */
    private fun synced(): com.xlollx.songport.model.SyncReport {
        env.store.upsertJob(com.xlollx.songport.model.SyncJob(
            id = "j", name = "Q to Road", source = com.xlollx.songport.model.PlaylistRef("mem", "q", "Q"), target = com.xlollx.songport.model.PlaylistRef("mem", "a/b", "Road"),
            mirrorRemovals = true, everyMinutes = 60, unconfirmedExact = false,
        ))
        mem.lists["q"] = (1..4).map { t(it) }.toMutableList().also { it += t(20) }
        val r = kotlinx.coroutines.runBlocking { com.xlollx.songport.sync.SyncEngine(env).run(env.store.job("j")!!) }
        assertEquals(null, r.error)
        assertEquals(1 to 1, r.added to r.removed)
        return r
    }
    private fun road() = mem.lists["a/b"]!!.map { it.id }

    @Test fun aRunIsPutBackFromItsCardAndTheSyncIsPaused() {
        rereadPause(1)
        val r = synced()
        assertEquals(listOf("s1", "s2", "s3", "s4", "s20"), road())
        val card = page("/syncs/j").body()
        assertTrue(card, "/tools/timemachine?run=${r.id}" in card && "Before this sync…" in card)
        val shown = page("/tools/timemachine?run=${r.id}").body()
        assertTrue(shown, "Copy taken just before this sync: 5 songs" in shown)
        assertTrue("To put back (1)" in shown && "To take out (1)" in shown)
        assertTrue("“Q to Road” writes to this playlist" in shown && "name=\"pause\" checked" in shown)
        assertEquals("nothing written to look at it", 5, mem.lists["a/b"]!!.size)
        val seen = Regex("name=\"seen\" value=\"([^\"]*)\"").find(shown)!!.groupValues[1]
        val done = page("/tools/timemachine", mapOf("run" to r.id, "how" to "EXACT", "seen" to seen, "pause" to "on"))
        assertEquals(303, done.statusCode())
        val at = done.headers().firstValue("Location").get()
        waitTask(at.substringAfterLast('/'))
        assertTrue(page(at).body(), "Paused: Q to Road" in page(at).body())
        assertEquals(setOf("s1", "s2", "s3", "s4", "s5"), road().toSet())
        assertFalse(env.store.job("j")!!.enabled)
        assertEquals(404, page("/tools/timemachine?run=nothing").statusCode())
    }

    @Test fun theApiAndTheCommandLineGoBackToo() {
        rereadPause(1)
        PlaylistHistory.setDays(env, 0)
        val r = synced()
        val before = api("GET", "runs/${r.id}")["before"]!!.jsonObject
        assertEquals(listOf("mem", "a/b", "5", "true"), listOf("service", "playlist", "tracks", "exact").map { before.s(it) })
        val (code, said) = cli("timemachine", "before", r.id)
        assertEquals(said, 0, code)
        assertTrue(said, "just before that run" in said && "Would be put back:\n  Band 5 - Song 5" in said && "Would be taken out:\n  Band 20 - Song 20" in said && "would make the same changes again at its next run" in said)
        assertEquals("again", api("GET", "$road/${before.s("version")}?with=now")["nextRuns"]!!.jsonArray.single().jsonObject.s("effect"))
        val (back, words) = cli("timemachine", "before", r.id, "--restore", "--wait")
        assertEquals(words, 0, back)
        assertEquals(setOf("s1", "s2", "s3", "s4", "s5"), road().toSet())
        assertTrue("not asked to pause", env.store.job("j")!!.enabled)
    }

    // ------------------------------------------------------------------ what a review found in it

    /** "exact" takes songs out: whoever asks for it without having seen which gets the lists, and nothing is done. */
    @Test fun exactWithoutTheListsAnswersWithThem() {
        changed()
        val first = api("GET", road)["versions"]!!.jsonArray.last().jsonObject.s("id")
        val no = api("POST", "$road/$first/restore", """{"how":"exact"}""", 409)
        assertEquals(listOf("Song 6", "Song 7"), no.titles("leftSince"))
        assertEquals(listOf("Song 9"), no.titles("cameSince"))
        assertEquals("exact", no["send"]!!.jsonObject.s("how"))
        assertEquals(listOf(1, 2, 3, 4, 5, 9).map { "s$it" }, road())
        waitTask(api("POST", "$road/$first/restore", no["send"]!!.toString(), 202).s("task"))
        assertEquals((1..7).map { "s$it" }, road())
        // The command line: the lists and what to add to the command.
        mem.lists["a/b"]!! += t(9)
        val (code, said) = cli("timemachine", "restore", "mem", "Road", first, "exact")
        assertEquals(said, 1, code)
        assertTrue(said, "Would be taken out:\n  Band 9 - Song 9" in said && "--seen " in said)
        assertEquals(8, road().size)
        val seen = Regex("--seen ([0-9a-f]+)").find(said)!!.groupValues[1]
        assertEquals(0, cli("timemachine", "restore", "mem", "Road", first, "exact", "--seen", seen, "--wait").first)
        assertEquals((1..7).map { "s$it" }, road())
    }

    /** Only an older version is left: `--restore` alone would take out every song added since, by hand too. */
    @Test fun theCommandLineDoesNotGoBackToTheNearestByItself() {
        rereadPause(1)
        PlaylistHistory.record(env, mem, "a/b", "Road", (1..3).map { t(it) }, System.currentTimeMillis() - 3 * day)
        val r = synced()
        com.xlollx.songport.sync.RunCopies.clear(env)
        PlaylistHistory.head(env, "mem", "a/b")
        env.store.update { d -> d.copy(reports = d.reports.map { if (it.id == r.id) it.copy(startedEpoch = it.startedEpoch - day, targetCount = 77) else it }) }
        assertEquals("false", api("GET", "runs/${r.id}")["before"]!!.jsonObject.s("exact"))
        val there = road()
        val (code, said) = cli("timemachine", "before", r.id, "--restore", "--wait")
        assertEquals(said, 1, code)
        assertTrue(said, "the nearest version kept" in said && "Would be taken out:" in said && "--nearest" in said)
        assertEquals(there, road())
        val (yes, words) = cli("timemachine", "before", r.id, "--restore", "--nearest", "--wait")
        assertEquals(words, 0, yes)
        assertEquals(listOf("s1", "s2", "s3"), road())
    }

    /** Turning syncs off is for who may manage them, by this way too. */
    @Test fun pausingNeedsTheRightToManageSyncs() {
        rereadPause(1)
        val r = synced()
        val version = api("GET", "runs/${r.id}")["before"]!!.jsonObject.s("version")
        Api.setScopes(env, setOf("playlists.write"))
        val no = api("POST", "$road/$version/restore", """{"how":"missing","pause":true}""", 403)
        assertTrue(no.s("error"), "syncs.manage" in no.s("error"))
        assertTrue(env.store.job("j")!!.enabled)
        waitTask(api("POST", "$road/$version/restore", """{"how":"missing"}""", 202).s("task"))
        assertTrue(env.store.job("j")!!.enabled)
    }

    /** The syncs turned off for it are named in the answer, and on the syncs' page until somebody says what to do with them. */
    @Test fun whatWasPausedIsNotForgotten() {
        rereadPause(1)
        val r = synced()
        val version = api("GET", "runs/${r.id}")["before"]!!.jsonObject.s("version")
        val yes = api("POST", "$road/$version/restore", """{"how":"missing","pause":true}""", 202)
        assertEquals(listOf("Q to Road"), yes["paused"]!!.jsonArray.map { it.jsonPrimitive.content })
        waitTask(yes.s("task"))
        val line = "1 sync is paused since you put “Road” back."
        assertTrue(line in page("/").body())
        assertFalse(env.store.job("j")!!.enabled)
        assertEquals(303, page("/syncs/paused-for-undo", mapOf("do" to "on")).statusCode())
        assertTrue(env.store.job("j")!!.enabled)
        assertFalse(line in page("/").body())
    }

    @Test fun theRunsAsACsvFile() {
        val r = synced()
        RunHistory.of(env).record(r)
        val file = page("/tools/statistics?export=csv")
        assertEquals("text/csv; charset=utf-8", file.headers().firstValue("Content-Type").get())
        val rows = com.xlollx.songport.sync.CsvCodec.parseRows(file.body())
        assertEquals(com.xlollx.songport.sync.RunsCsv.HEADER, rows[0])
        assertEquals(listOf("Q to Road", "Mem", "Q", "Mem", "Road", "ok", "1", "1"), rows[1].subList(3, 11))
        val (code, out) = cli("statistics", "runs", "--format", "csv")
        assertEquals(0, code)
        assertEquals(file.body().replace("\r\n", "\n").trim(), out.trim())
        assertTrue("/tools/statistics?export=csv" in page("/log").body())
        api("GET", "statistics/runs?format=xml", code = 400)
    }
}
