package com.xlollx.songport.server

import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.CsvCodec
import com.xlollx.songport.sync.FolderWatch
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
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
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.Base64

/** The watched folder (#267) on the page, by the API and against what must never be read. */
class WatchedFolderServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var folder: File
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private var now = System.currentTimeMillis()

    @Before fun start() {
        data = tmp.newFolder("data"); folder = tmp.newFolder("lists")
        installServerConnectors()
        env = ServerEnv(data, Strings.load("en"), "https://songport.example.org")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() { WatchedFolderServer.base = null; server.stop(0) }

    private fun m3u(songs: Iterable<Int>) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Band $it - Song $it\nMusic/Band $it/Song $it.mp3\n" }
    private fun songs(name: String) = CsvCodec.parse(File(data, "csv/$name.csv").readText()).map { it.title.removePrefix("Song ").toInt() }
    private fun files() = File(data, "csv").list().orEmpty().sorted()
    private fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    private fun post(path: String, vararg form: Pair<String, String>): String = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> q(k) + "=" + q(v) })).build(), HttpResponse.BodyHandlers.ofString(),
    ).headers().firstValue("Location").orElse("")
    private fun read(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun get(path: String): String = read(path).body()
    private fun said(to: String) = URLDecoder.decode(to, "UTF-8")
    private fun api(method: String, path: String, body: String = ""): Pair<Int, String> = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
    ).let { it.statusCode() to it.body() }

    private fun watch(f: File = folder) = said(post("/files/watched", "action" to "save", "folder" to f.path))
    private fun look(): FolderWatch.Result { now += 60_000; return WatchedFolderServer.look(env, now) }
    /** What the Notifications page holds, once its own thread has written it. */
    private fun history(): List<NotifyHistory.Entry> { Thread.sleep(300); return NotifyHistory.of(env).entries.value }
    private fun settle(): FolderWatch.Result { look(); return look() }

    @Test fun offUntilAFolderIsSavedOnThePage() {
        File(folder, "Road.m3u8").writeText(m3u(1..3))
        assertTrue(get("/connectors/csv").contains("Watched folder"))
        settle()
        assertEquals(emptyList<String>(), files())
        assertTrue(watch(File(folder, "missing")).contains("is not a folder here"))
        assertTrue(watch(File("lists")).contains("is not a folder here"))
        assertTrue(watch(File(data, "csv").apply { mkdirs() }).contains("choose another one"))
        assertEquals("", env.store.data.settings.watchedFolder)
        assertTrue(watch().contains("ok="))
        settle()
        assertEquals(listOf("Road.csv"), files())
        assertTrue(get("/connectors/csv").contains("Files followed: 1"))
        assertTrue(watch(File("")).contains("Saved: no folder"))
        File(folder, "Beach.m3u8").writeText(m3u(1..3))
        settle()
        assertEquals(listOf("Road.csv"), files())
    }

    @Test fun theFlatpakSaysHowToOpenTheFolderToIt() {
        val there = "/home/me/Bob's Music/Playlists"
        val flatpak = mapOf("FLATPAK_ID" to "io.github.xlollx.Trackhop")
        val said = WatchedFolderServer.problem(env, there, flatpak)!!
        assertTrue(said, said.contains("""flatpak override --user --filesystem='/home/me/Bob'\''s Music/Playlists:ro' io.github.xlollx.Trackhop"""))
        assertTrue(WatchedFolderServer.problem(env, there, emptyMap())!!.contains("is not a folder here"))
        assertEquals(null, WatchedFolderServer.problem(env, folder.path, flatpak))
        assertFalse("no command from something that is no path", WatchedFolderServer.problem(env, "Playlists", flatpak)!!.contains("override"))
    }

    /** A player on Windows or in Wine that writes all its playlists again by itself, into a folder that Syncthing may carry here. */
    @Test fun anAutomaticExportFolderIsFollowed() {
        fun export(name: String, songs: Iterable<Int>) = File(folder, name).apply { delete(); writeText("\uFEFF" + songs.joinToString("") { "Z:\\home\\me\\Music\\Band $it\\Album $it\\0${it % 10} Song $it.mp3\r\n" }) }.setLastModified(now)
        export("Road trip.m3u8", 1..8); export("Été.m3u8", 11..15)
        watch(); settle()
        assertEquals(setOf("Road trip.csv", "Été.csv"), files().toSet())
        assertEquals((1..8).toList(), songs("Road trip"))
        // Every file is written again, one of them with a change.
        export("Road trip.m3u8", listOf(2, 1) + (3..9)); export("Été.m3u8", 11..15)
        assertEquals(listOf("Road trip"), settle().updated)
        assertEquals(listOf(2, 1) + (3..9), songs("Road trip"))
        assertEquals("nothing to answer", 0, history().size)
        assertTrue(LocalFilesProvider.updatedAt(env, "Été") == null)
    }

    @Test fun theSchedulerLooksAndTheSyncThatStartsFromItSeesTheNewVersion() {
        val f = File(folder, "Road.m3u8").apply { writeText(m3u(1..3)) }
        watch(); settle()
        fun version() = runBlocking { LocalFilesProvider.playlistVersion(env, "Road") }
        val before = version()
        f.writeText(m3u(1..5)); f.setLastModified(now)
        look()
        val runner = Runner(env)
        // What was seen a minute ago, as the clock says it to the scheduler.
        val end = System.currentTimeMillis() + 20_000
        env.keyValues("folder_watch")["state"] = env.keyValues("folder_watch")["state"]!!.replace(Regex("\"since\":\\d+"), "\"since\":1")
        runBlocking { runner.tick(System.currentTimeMillis()) }
        while (songs("Road").size != 5 && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals((1..5).toList(), songs("Road"))
        assertTrue(before != version())
    }

    @Test fun whatNeedsAnAnswerWaitsOnThePageOfTheUpdates() {
        val f = File(folder, "Road trip.m3u8").apply { writeText(m3u(1..20)) }
        watch(); settle()
        f.writeText(m3u(101..120)); f.setLastModified(now)
        settle()
        assertEquals((1..20).toList(), songs("Road trip"))
        val e = history().single()
        assertEquals("/files/watched?name=Road+trip.m3u8", NotifyPages.url(e.target))
        assertTrue(get("/connectors/csv").contains("none of the songs of “Road trip”"))
        val to = read("/files/watched?name=Road+trip.m3u8").headers().firstValue("Location").orElse("")
        assertTrue(to, to.startsWith("/files/update?t="))
        val page = get(to)
        assertTrue(page.contains("it may be another playlist"))
        val v = Regex("name=\"v:0\" value=\"([^\"]*)\"").find(page)!!.groupValues[1]
        assertTrue(said(post("/files/update", "t" to to.substringAfter("t="), "v:0" to v, "action" to "update")).contains("it may be another playlist"))
        assertEquals((1..20).toList(), songs("Road trip"))
        post("/files/update", "t" to to.substringAfter("t="), "v:0" to v, "u:0" to "1", "action" to "update")
        assertEquals((101..120).toList(), songs("Road trip"))
        assertFalse(get("/connectors/csv").contains("none of the songs of"))
        // It goes on following the file.
        f.writeText(m3u(101..121)); f.setLastModified(now + 1)
        settle()
        assertEquals(21, songs("Road trip").size)
        assertEquals(1, history().size)
    }

    @Test fun aNameTakenCanBecomeAPlaylistOfItsOwn() {
        LocalFilesProvider.importFileAsPlaylist(env, "Road.m3u8", m3u(1..3))
        val f = File(folder, "Road.m3u8").apply { writeText(m3u(7..9)) }
        watch(); settle()
        val to = read("/files/watched?name=Road.m3u8").headers().firstValue("Location").orElse("")
        assertTrue(get(to).let { it.contains("There is already a playlist called “Road”") && it.contains("Make a new one") })
        post("/files/update", "t" to to.substringAfter("t="), "action" to "new")
        assertEquals(listOf("Road (2).csv", "Road.csv"), files())
        f.writeText(m3u(7..10)); f.setLastModified(now)
        settle()
        assertEquals(listOf(listOf(1, 2, 3), listOf(7, 8, 9, 10)), listOf(songs("Road"), songs("Road (2)")))
    }

    @Test fun aLinkAFolderOrAPathNeverLeadsOut() {
        val outside = tmp.newFolder("outside")
        File(outside, "Secret.m3u8").writeText(m3u(1..3))
        File(folder, "Inner").mkdirs(); File(folder, "Inner/Deep.m3u8").writeText(m3u(1..3))
        val linked = runCatching {
            Files.createSymbolicLink(File(folder, "Secret.m3u8").toPath(), File(outside, "Secret.m3u8").toPath())
            Files.createSymbolicLink(File(folder, "Dir.m3u8").toPath(), outside.toPath())
        }.isSuccess
        org.junit.Assume.assumeTrue("this system makes no links", linked)
        watch(); settle()
        assertEquals(emptyList<String>(), files())
        val source = WatchedFolderServer.source(env)!!
        assertEquals(emptyList<String>(), source.files().map { it.name })
        for (name in listOf("Secret.m3u8", "../outside/Secret.m3u8", "Inner/Deep.m3u8", "..", "", File(outside, "Secret.m3u8").path))
            assertTrue(name, runCatching { source.open(name).use { it.readBytes() } }.isFailure)
        assertTrue(said(read("/files/watched?name=" + q("../outside/Secret.m3u8")).headers().firstValue("Location").orElse("")).contains("no longer here"))
        // The folder itself may be a link: the person chose it.
        val door = File(tmp.root, "door"); Files.createSymbolicLink(door.toPath(), folder.toPath())
        File(folder, "Road.m3u8").writeText(m3u(1..3))
        assertTrue(watch(door).contains("ok=")); settle()
        assertEquals(listOf("Road.csv"), files())
    }

    @Test fun theFolderIsNeverWrittenTo() {
        val f = File(folder, "Road.m3u8").apply { writeText(m3u(1..3)); setLastModified(1_000_000_000_000) }
        watch(); settle()
        LocalFilesProvider.delete(env, "Road"); settle()
        assertEquals(listOf("Road.m3u8"), folder.list()!!.toList())
        assertEquals(m3u(1..3), f.readText()); assertEquals(1_000_000_000_000, f.lastModified())
    }

    @Test fun onASharedServerOnlyAFolderOfOnesOwn() {
        val root = tmp.newFolder("shared")
        val lists = tmp.newFolder("mounted")
        fun person(name: String, vararg p: String) = ServerEnv(File(root, "users/$name").apply { mkdirs() }, Strings.load("en"), "https://songport.example.org", p.toSet())
        val ana = person("ana", Permissions.FOLDERS); val bob = person("bob"); val boss = person("boss", Permissions.FOLDERS, Permissions.ADMIN)
        val hers = File(lists, "ana").apply { mkdirs() }; val his = File(lists, "bob").apply { mkdirs() }
        File(his, "Private.m3u8").writeText(m3u(1..3)); File(hers, "Road.m3u8").writeText(m3u(1..3))
        // No place set by the admin: folders are the admin's only, and what is there is not said.
        for (f in listOf(hers, his, File(lists, "none"))) assertTrue(f.path, WatchedFolderServer.problem(ana, f.path)!!.contains("only the admin"))
        WatchedFolderServer.base = lists
        assertEquals(null, WatchedFolderServer.problem(ana, hers.path))
        // A folder that only happens to be called like her.
        for (f in listOf(File(tmp.root, "ana").apply { mkdirs() }, File(hers, "ana").apply { mkdirs() }, File(lists, "none")))
            assertTrue(f.path, WatchedFolderServer.problem(ana, f.path)!!.contains(File(lists, "ana").path))
        for (f in listOf(his, lists, File(hers, "../bob"), File(root, "users/bob"), File(root, "users/bob/ana").apply { mkdirs() }, File(root, "users/ana/csv").apply { mkdirs() }))
            assertTrue(f.path, WatchedFolderServer.problem(ana, f.path) != null)
        // A name that is also a folder's on the way to somebody else's.
        val mounted = person("mounted", Permissions.FOLDERS)
        assertTrue(lists.path, lists.path.split('/').contains("mounted"))
        assertTrue(WatchedFolderServer.problem(mounted, his.path) != null)
        assertTrue(WatchedFolderServer.problem(bob, his.path)!!.contains("ask the admin"))
        assertEquals(null, WatchedFolderServer.problem(boss, lists.path))
        assertTrue(WatchedFolderServer.problem(boss, File(root, "users/bob").path) != null)
        // Whatever the settings say by then: the permission taken back, a link in its place.
        ana.store.updateSettings { it.copy(watchedFolder = his.path) }
        assertEquals(null, WatchedFolderServer.source(ana))
        bob.store.updateSettings { it.copy(watchedFolder = his.path) }
        WatchedFolderServer.look(bob, now); WatchedFolderServer.look(bob, now + 60_000)
        assertEquals(emptyList<String>(), File(bob.dataDir, "csv").list().orEmpty().toList())
    }

    @Test fun thePageOfOneWhoSharesTheServerOffersOnlyTheirFolder() {
        val lists = tmp.newFolder("mounted"); val hers = File(lists, "ana").apply { mkdirs() }
        val ana = ServerEnv(File(tmp.newFolder("shared"), "users/ana").apply { mkdirs() }, Strings.load("en"), "https://songport.example.org", setOf(Permissions.FOLDERS))
        val own = Web(ana, Runner(ana), Auth(ana), "sekret", "test").start(0)
        fun card() = client.send(HttpRequest.newBuilder(URI("http://127.0.0.1:${own.address.port}/connectors/csv")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
            .substringAfter("data-of=\"watched\"", "").substringBefore("</details>")
        try {
            card().let { assertTrue(it, it.contains("only the admin can watch one") && !it.contains("watchfolder") && !it.contains("<button")) }
            WatchedFolderServer.base = lists
            card().let { assertTrue(it, it.contains("placeholder=\"${hers.path}\"") && !it.contains("only the admin")) }
            // The place taken away later: nothing is read, and it can still be stopped.
            ana.store.updateSettings { it.copy(watchedFolder = hers.path) }; WatchedFolderServer.base = null
            assertEquals(null, WatchedFolderServer.source(ana))
            card().let { assertTrue(it, it.contains("only the admin can watch one") && it.contains("watchfolder")) }
        } finally { own.stop(0) }
    }

    @Test fun aTokenStaysInsideTheBaseAndAnAssistantNeedsOne() {
        fun assistant(folder: String) = Mcp.run(Cli.connect(base, token) { data }, Mcp.callFor("change_setting", kotlinx.serialization.json.buildJsonObject { put("key", kotlinx.serialization.json.JsonPrimitive("watchedFolder")); put("value", kotlinx.serialization.json.JsonPrimitive(folder)) }))
        val inside = File(folder, "mine").apply { mkdirs() }; val out = tmp.newFolder("elsewhere")
        val refused = assistant(folder.path)
        assertFalse(refused.second, refused.first); assertTrue(refused.second, refused.second.contains("TRACKHOP_WATCH_BASE"))
        assertEquals("", env.store.data.settings.watchedFolder)
        assertEquals("the owner's own token", 200, api("PATCH", "settings", """{"watchedFolder":"${out.path}"}""").first)
        assertEquals(200, api("PATCH", "settings", """{"watchedFolder":""}""").first)
        WatchedFolderServer.base = folder
        Files.createSymbolicLink(File(folder, "way out").toPath(), out.toPath())
        for (f in listOf(out.path, File(folder, "way out").path, File(folder, "../elsewhere").path)) {
            assertEquals(f, 400, api("PATCH", "settings", """{"watchedFolder":"$f"}""").first)
            assertFalse(f, assistant(f).first)
        }
        assertEquals("", env.store.data.settings.watchedFolder)
        assertTrue(assistant(inside.path).first); assertEquals(inside.path, env.store.data.settings.watchedFolder)
        assertEquals(200, api("PATCH", "settings", """{"watchedFolder":"${folder.path}"}""").first)
        assertTrue(api("GET", "settings").second.contains("\"watchedFolderBase\":\"${folder.path}\""))
        // The person on the page chooses any.
        assertTrue(watch(out).contains("ok="))
    }

    @Test fun aWatchedFolderIsNotTakenForWhatTrackhopWrites() {
        watch()
        val link = File(tmp.root, "link"); Files.createSymbolicLink(link.toPath(), folder.toPath())
        for (key in listOf("backupFolder", "wantedFolder", "gamesFolder")) for (f in listOf(folder, link)) {
            val (code, text) = api("PATCH", "settings", """{"$key":"${f.path}"}""")
            assertEquals("$key $text", 400, code); assertTrue(text, text.contains("watches this folder"))
        }
        assertTrue(said(post("/tools/backup", "action" to "settings", "schedule" to "MANUAL", "folder" to link.path)).contains("watches this folder"))
        // Both in one go.
        val other = tmp.newFolder("both")
        assertEquals(400, api("PATCH", "settings", """{"watchedFolder":"${other.path}","backupFolder":"${other.path}"}""").first)
        assertEquals("", env.store.data.settings.backupFolder)
        // A set-up that has it all the same says why nothing is read.
        env.store.updateSettings { it.copy(kodiFolder = link.path) }
        File(folder, "Road.m3u8").writeText(m3u(1..3)); settle()
        assertEquals(emptyList<String>(), files())
        assertTrue(get("/connectors/csv").contains("Trackhop writes its own files in this folder"))
    }

    @Test fun byTheApiAndTheCommandLine() {
        assertEquals(400, api("PATCH", "settings", """{"watchedFolder":"/no/such/folder"}""").first)
        File(folder, "Road.m3u8").writeText(m3u(1..3))
        val out = ByteArrayOutputStream(); val p = PrintStream(out, true, "UTF-8")
        assertEquals(out.toString("UTF-8"), 0, Cli.run(listOf("--url", base, "--token", token, "settings", "set", "watchedFolder", folder.path), emptyMap(), p, p) { data })
        settle()
        val got = api("GET", "settings").second
        assertTrue(got, got.contains(""""file":"Road.m3u8","playlist":"Road.csv","state":"followed","asks":false"""))
        assertEquals(200, api("PATCH", "settings", """{"watchedFolder":""}""").first)
        assertFalse(api("GET", "settings").second.contains("watchedFolderState"))
    }
}
