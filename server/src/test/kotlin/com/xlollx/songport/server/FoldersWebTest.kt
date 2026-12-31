package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.FolderPlacing
import com.xlollx.songport.sync.FolderSyncs
import com.xlollx.songport.sync.KeptKind
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PublicProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Folders of playlists on Desktop and Docker: where playlists are ticked, the folders kept in sync, and the same from the API, the command line and MCP. */
class FoldersWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val rock = PlaylistFolder("f1", "Rock & roll")
    private val nineties = PlaylistFolder("f2", "90s")

    /** A service in memory, with folders. */
    private class Shelf(override val serviceId: String, private val makes: Boolean) : MusicProvider {
        val lists = LinkedHashMap<String, MutableList<Track>>()
        val folders = LinkedHashMap<String, List<PlaylistFolder>>()
        val madeIn = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
        override val displayName = serviceId.uppercase()
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val searchParallelism = 1
        override val readsFolders get() = true
        override val makesFolders get() = makes
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlistFolders(ctx: Env) = MusicProvider.FolderMap(folders.toMap())
        override suspend fun playlists(ctx: Env) = synchronized(lists) { lists.map { (id, t) -> Playlist(id, "List $id", t.size) } }
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(playlistId, playlistId)
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(lists) { lists[playlistId]?.toList() } ?: emptyList()
        override suspend fun search(ctx: Env, track: Track): List<Track> = listOf(track.copy(id = "$serviceId-${track.id}"))
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(lists) { lists[name] = ArrayList() }; madeIn[name] = MusicProvider.folderToMakeIn(); return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(lists) { lists.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("nothing is removed")
    }

    /** Deezer as somebody without an account sees it: one public profile. */
    private class Site : MusicProvider by Shelf("deezer", false) {
        val shown = LinkedHashMap<String, String>()
        override val id get() = serviceId
        override fun isConnected(ctx: Env) = false
        override fun readsProfiles(ctx: Env) = true
        override suspend fun publicProfile(ctx: Env, id: String) = PublicProfile(id, "Some One", shown.map { (i, n) -> Playlist(i, n, 1) })
        override suspend fun playlists(ctx: Env): List<Playlist> = error("there is no account to read")
        override suspend fun tracks(ctx: Env, playlistId: String) = listOf(Track("t$playlistId", "Song $playlistId", listOf("Band")))
    }

    /** A service with liked songs, whose playlists can be deleted. */
    private class Full(id: String) : MusicProvider by Shelf(id, false) {
        val inner = LinkedHashMap<String, MutableList<Track>>()
        val deleted = java.util.concurrent.CopyOnWriteArrayList<String>()
        override val id get() = serviceId
        override val supportsLikedSongs get() = true
        override val supportsLikedTarget get() = true
        override val canRenamePlaylists get() = true
        override val canDeletePlaylists get() = true
        override val canRemoveTracks get() = true
        override val readsFolders get() = false
        override fun supportsLibrary(playlistId: String?, asTarget: Boolean) = playlistId == MusicProvider.LIKED_ID
        override fun libraryEntries(ctx: Env, asTarget: Boolean) = listOf(Playlist(MusicProvider.LIKED_ID, "Liked songs"))
        override suspend fun playlists(ctx: Env) = synchronized(inner) { inner.filterKeys { it != MusicProvider.LIKED_ID }.map { (id, t) -> Playlist(id, "List $id".takeIf { deleted.isEmpty() && !id.startsWith("List") } ?: id, t.size) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = synchronized(inner) { inner[playlistId]?.toList() } ?: emptyList()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { synchronized(inner) { inner[name] = ArrayList() }; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { synchronized(inner) { inner.getOrPut(playlistId) { ArrayList() } += tracks } }
        override suspend fun deletePlaylist(ctx: Env, playlistId: String) { synchronized(inner) { inner.remove(playlistId) }; deleted += playlistId }
    }

    private val full = Full("full")
    private val other = Full("other")
    private val site = Site()
    private val from = Shelf("shelf", makes = false)
    private val maker = Shelf("maker", makes = true)
    private val plain = Shelf("plainer", makes = false)

    private fun put(id: String, vararg path: PlaylistFolder) { from.lists[id] = mutableListOf(Track("t$id", "Song $id", listOf("Band"))); if (path.isNotEmpty()) from.folders[id] = path.toList() }

    @Before fun start() {
        installServerConnectors()
        // Among the connectors, not beside them: the pages list only those.
        Providers.install(emptyList(), listOf(LocalFilesProvider, from, maker, plain, site, full, other))
        LocalKey.reset()
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("csv", "shelf", "maker", "plainer", "deezer", "full", "other"), connectorsInit = true) }
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
        LocalKey.write(data, server.address.port)
        put("a", rock); put("b", rock); put("c", rock, nineties); put("top")
    }

    @After fun stop() {
        server.stop(0); runner.stop(); LocalKey.reset()
        installServerConnectors()
    }

    private fun get(path: String): String = client.send(HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).also { assertEquals(path, 200, it.statusCode()) }.body()
    private fun post(path: String, vararg form: Pair<String, String>): String = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
            .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") })).build(), HttpResponse.BodyHandlers.ofString(),
    ).let { r -> r.headers().firstValue("Location").orElse(r.body()) }

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonElement {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body())
    }

    private fun cli(vararg args: String): String {
        val out = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data }
        assertEquals(args.joinToString(" ") + ": " + out.toString("UTF-8"), 0, code)
        return out.toString("UTF-8")
    }

    private fun jobs(): Map<String?, SyncJob> = env.store.data.jobs.associateBy { it.source.playlistId }
    private fun settled() { val until = System.currentTimeMillis() + 30_000; while (env.store.data.jobs.any { runner.isRunning(it.id) || it.lastReportId == null } && System.currentTimeMillis() < until) Thread.sleep(50) }

    @Test fun theFoldersAreHeadingsWithTheirOwnTick() {
        val html = get("/playlists/shelf")
        assertTrue(html, """name="f" value="f1"""" in html && """name="f" value="f2"""" in html)
        for (s in listOf("Rock &amp; roll</b>", "</span>90s</b>", "Put them in folders with the same names", "Write the folder before the name", "Rock &amp; roll / List a", "Keep the folder in sync")) assertTrue(s, s in html)
        assertFalse("the prefix is off", """name="folderprefix" checked""" in html)
        assertFalse("nor is anything kept before the tick", """name="followfolders" checked""" in html)
        assertTrue("a row says its folders to the script", """data-of="f1 f2"""" in html)
        val one = get("/playlists/shelf?folder=f2")
        assertTrue("List c" in one && "List a" !in one && "List top" !in one && """value="f1"""" !in one)
        // Without folders the page is as it was.
        from.folders.clear()
        assertFalse(get("/playlists/shelf").let { """name="f"""" in it || "infolders" in it || "data-of" in it })
    }

    @Test fun aFolderTickedIsAllOfItsPlaylistsAndTheCopiesGoInFolders() {
        post("/playlists/shelf/transfer", "f" to "f1", "to" to "maker", "infolders" to "on")
        settled()
        assertEquals(setOf("a", "b", "c"), jobs().keys)
        assertEquals(mapOf("List a" to listOf("Rock & roll"), "List b" to listOf("Rock & roll"), "List c" to listOf("Rock & roll", "90s")), maker.madeIn.toMap())
        assertTrue("not kept unless asked", FolderSyncs.list(env).isEmpty())
        assertTrue(jobs().values.all { it.schedule == Schedule.MANUAL })
    }

    @Test fun whereNoFolderCanBeMadeTheNameSaysItOnlyWhenAsked() {
        post("/playlists/shelf/transfer", "p" to "c", "to" to "plainer", "infolders" to "on")
        assertEquals("List c", jobs()["c"]!!.target.playlistName)
        post("/playlists/shelf/transfer", "p" to "b", "p" to "top", "to" to "maker", "infolders" to "on", "folderprefix" to "on")
        assertEquals("Rock & roll / List b", jobs()["b"]!!.target.playlistName)
        assertTrue(jobs()["b"]!!.target.folders.isEmpty())
        assertEquals("List top", jobs()["top"]!!.target.playlistName)
        settled()
    }

    @Test fun aFolderKeptInSyncGivesTheNextPlaylistItsSyncAndItIsOnThePage() {
        post("/playlists/shelf/transfer", "f" to "f1", "f" to "f2", "to" to "maker", "infolders" to "on", "followfolders" to "on")
        val k = FolderSyncs.list(env).single()
        assertEquals("the one inside comes with it", "f1" to FolderPlacing.FOLDER, k.folderId to k.placing)
        assertTrue("kept means every day", jobs().values.all { it.schedule == Schedule.DAILY })
        assertTrue("kept in sync" in get("/playlists/shelf"))
        put("d", rock, nineties)
        val task = post(PlaylistNews.PATH, "action" to "folderlook")
        assertTrue(task, task.startsWith("/tools/task/"))
        val until = System.currentTimeMillis() + 30_000
        while (PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.FOLDER } && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals(listOf("Rock & roll", "90s"), jobs()["d"]!!.target.folders)
        assertNull(jobs()["d"]!!.target.playlistId.takeIf { it != null && it != "List d" })
        val page = get(PlaylistNews.PATH)
        for (s in listOf("Kept in sync, new playlists too", "New playlists, now in sync", "1 new playlist, with a sync of its own", "List d", "SHELF → MAKER", """<span class="badge">New</span>""")) assertTrue(s, s in page)
        post(PlaylistNews.PATH, "action" to "folderstop", "folder" to k.id)
        assertTrue(FolderSyncs.list(env).isEmpty())
        assertEquals("its syncs stay", 4, jobs().size)
        settled()
    }

    @Test fun manyAtOnceWaitForAnAnswer() {
        val made = api("POST", "folders", """{"service":"shelf","folder":"rock & roll","to":"maker"}""", 201).jsonObject
        assertEquals(3, made["syncs"]!!.jsonArray.size)
        assertEquals("folder", made["placing"]!!.jsonPrimitive.content)
        settled()
        (1..11).forEach { put("n$it", rock) }
        val id = made["id"]!!.jsonPrimitive.content
        api("POST", "folders/look", code = 202)
        val until = System.currentTimeMillis() + 30_000
        while (PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.FOLDER_ASK } && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals("none was started", 3, jobs().size)
        assertEquals(11, api("GET", "folders").jsonObject["folders"]!!.jsonArray.single().jsonObject["waiting"]!!.jsonArray.size)
        val page = get(PlaylistNews.PATH)
        for (s in listOf("New playlists that wait for you", "Sync them", "Leave them alone", "11 new playlists wait for your answer")) assertTrue(s, s in page)
        assertTrue("the answers stay in sight", "and 6 more</summary>" in page && page.indexOf("List n5") < page.indexOf("and 6 more</summary>") && page.indexOf("List n6") > page.indexOf("and 6 more</summary>"))
        assertTrue("the switches come last", page.indexOf("Kept in sync, new playlists too</h2>") < page.indexOf("<h2>Notifications</h2>"))
        assertTrue("11 new playlists wait" in cli("folders"))
        // Two wait on one page: no is for good, yes makes them.
        api("POST", "folders/$id/answer", """{"answer":"maybe"}""", 400)
        assertEquals(11, api("POST", "folders/$id/answer", """{"answer":"yes"}""").jsonObject["syncs"]!!.jsonArray.size)
        assertEquals(14, jobs().size)
        assertTrue(PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.FOLDER_ASK })
        settled()
    }

    @Test fun theCommandLineSaysTheFoldersAndKeepsOne() {
        cli("playlists", "shelf", "--folders").let { assertTrue(it, "Rock & roll / 90s / List c" in it) }
        assertTrue("List c" in cli("playlists", "shelf") && "Rock" !in cli("playlists", "shelf"))
        assertTrue("3 syncs made" in cli("folders", "add", "shelf", "Rock & roll", "--to", "plainer", "--placing", "prefix", "--schedule", "weekly"))
        assertEquals(setOf("Rock & roll / List a", "Rock & roll / List b", "Rock & roll / 90s / List c"), jobs().values.mapTo(HashSet()) { it.target.playlistName })
        assertTrue(jobs().values.all { it.schedule == Schedule.WEEKLY })
        assertTrue("Rock & roll [shelf] -> plainer" in cli("folders"))
        cli("folders", "rm", "Rock & roll")
        assertTrue("No folder" in cli("folders"))
        settled()
    }

    @Test fun theApiSaysTheFoldersOnlyWhenAskedAndRefusesWhatItCannotKeep() {
        assertTrue(api("GET", "services/shelf/playlists").jsonArray.none { "folders" in it.jsonObject })
        val c = api("GET", "services/shelf/playlists?folders=1").jsonArray.first { it.jsonObject["id"]!!.jsonPrimitive.content == "c" }.jsonObject
        assertEquals(listOf("f1", "f2"), c["folders"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        api("POST", "folders", """{"service":"shelf","folder":"none such","to":"maker"}""", 400)
        api("POST", "folders", """{"service":"shelf","folder":"f1","to":"shelf"}""", 400)
        api("POST", "folders", """{"service":"csv","folder":"f1","to":"maker"}""", 400)
        api("DELETE", "folders/nothing", code = 404)
        assertTrue(FolderSyncs.list(env).isEmpty() && env.store.data.jobs.isEmpty())
    }

    @Test fun aPickerShowsAFolderAtATimeAndFindsByItsName() {
        val all = get("/syncs/new/pick?pick=src&svc=shelf")
        assertTrue(all, "Rock &amp; roll / 90s · 1" in all && """name="fold" value="f1"""" in all)
        val one = get("/syncs/new/pick?pick=src&svc=shelf&fold=f2")
        assertTrue("List c" in one && "List top" !in one)
        val found = get("/syncs/new/pick?pick=src&svc=shelf&q=90s")
        assertTrue("List c" in found && "List a" !in found)
        assertFalse("where it goes needs none", "Rock" in get("/syncs/new/pick?pick=dst&svc=maker"))
    }

    // ---------------------------------------------------------------- somebody's public profile

    private val link = "https://www.deezer.com/en/profile/123456"

    /** The link goes where a playlist's goes; the page shows what the profile has, all ticked, and follows it. */
    @Test fun aProfileIsFollowedFromItsLink() {
        site.shown["p1"] = "Mix"; site.shown["p2"] = "Rain"
        assertEquals("/playlists/deezer?profile=123456", post(PlaylistNews.PATH, "action" to "watch", "link" to link))
        val html = get("/playlists/deezer?profile=123456")
        for (s in listOf("Some One", "The playlists Some One made", "Follow this profile", "Mix", "Rain", """name="profile" value="123456"""")) assertTrue("$s\n$html", s in html)
        assertTrue("the button counts, as the app's", Regex("""<button id="run">Transfer \d+ playlists</button>""").containsMatchIn(html) && "\"Transfer 1 playlist\"" in html)
        post("/playlists/deezer/transfer", "profile" to "123456", "p" to "p1", "to" to "maker", "infolders" to "on", "followfolders" to "on")
        val k = FolderSyncs.list(env).single()
        assertEquals(Triple(KeptKind.PROFILE, "Some One", FolderPlacing.FOLDER), Triple(k.kind, k.name, k.placing))
        assertEquals("only the one ticked", setOf("p1"), jobs().keys)
        settled()
        site.shown["p3"] = "Made later"
        post(PlaylistNews.PATH, "action" to "folderlook")
        val until = System.currentTimeMillis() + 30_000
        while (PlaylistNotices.entries(env).none { it.kind == PlaylistNotices.Kind.FOLDER } && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals("the one left alone stays so", setOf("p1", "p3"), jobs().keys)
        assertEquals(listOf("Some One"), jobs()["p3"]!!.target.folders)
        assertTrue("Made later" in get(PlaylistNews.PATH))
        settled()
    }

    @Test fun theApiFollowsAProfile() {
        (1..11).forEach { site.shown["p$it"] = "Mix $it" }
        val q = URLEncoder.encode(link, "UTF-8")
        val seen = api("GET", "folders/profile?link=$q").jsonObject
        assertEquals("Some One" to 11, seen["name"]!!.jsonPrimitive.content to seen["playlists"]!!.jsonArray.size)
        val made = api("POST", "folders", """{"link":"$link","to":"maker"}""", 201).jsonObject
        assertEquals("profile", made["kind"]!!.jsonPrimitive.content)
        assertEquals("many wait from the start", 0 to 11, made["syncs"]!!.jsonArray.size to made["waiting"]!!.jsonArray.size)
        assertTrue(env.store.data.jobs.isEmpty())
        assertEquals(11, api("POST", "folders/${made["id"]!!.jsonPrimitive.content}/answer", """{"answer":"yes"}""").jsonObject["syncs"]!!.jsonArray.size)
        settled()
        api("POST", "folders", """{"link":"$link","to":"deezer"}""", 400)
        api("POST", "folders", """{"link":"https://example.org/x","to":"maker"}""", 400)
        assertTrue(api("GET", "folders/profile?link=" + URLEncoder.encode("https://open.spotify.com/user/someone", "UTF-8"), code = 409).toString().contains("Spotify"))
    }

    @Test fun theCommandLineAndMcpFollowAProfile() {
        site.shown["p1"] = "Mix"; site.shown["p2"] = "Rain"
        cli("folders", "show", link).let { assertTrue(it, "Some One [deezer]" in it && "Rain" in it) }
        cli("folders", "add", link, "--to", "plainer", "--placing", "prefix").let { assertTrue(it, "2 syncs made" in it) }
        assertEquals(setOf("Some One / Mix", "Some One / Rain"), jobs().values.mapTo(HashSet()) { it.target.playlistName })
        assertTrue("Some One [deezer] -> plainer" in cli("folders"))
        settled()
        for (n in listOf("show_profile", "follow_profile")) assertTrue(n, McpParity.tools.any { it.name == n })
    }

    // ---------------------------------------------------------------- the whole account

    private fun fill() { for ((id, n) in listOf("x" to 2, "y" to 3)) full.inner[id] = (1..n).mapTo(ArrayList()) { Track("$id$it", "Song $id$it", listOf("Band")) } }

    @Test fun theWholeAccountIsSaidThenCopiedThenTakenBack() {
        fill()
        assertTrue("offered with its playlists", "/playlists/full/account" in get("/playlists/full"))
        val before = get("/playlists/full/account?to=other")
        for (s in listOf("The whole account", "2 playlists · 5 songs", "Also: Liked songs", "less than an hour", "Remove there what I remove here")) assertTrue("$s\n$before", s in before)
        assertFalse("removals are off", """name="removals" checked""" in before)
        assertTrue("nothing yet", env.store.data.jobs.isEmpty() && FolderSyncs.list(env).isEmpty())
        post("/playlists/full/account", "to" to "other").let { assertTrue(it, it.startsWith("/playlists/news?ok=")) }
        settled()
        val k = FolderSyncs.list(env).single()
        assertEquals(KeptKind.ACCOUNT, k.kind)
        assertEquals(setOf("x", "y", MusicProvider.LIKED_ID), jobs().keys)
        assertTrue(jobs().values.all { it.schedule == Schedule.DAILY && !it.mirrorRemovals })
        val page = get(PlaylistNews.PATH)
        for (s in listOf("The whole account", "FULL → OTHER", "Stop keeping it in sync", "Stop and take it back", "Delete the copied playlists too")) assertTrue(s, s in page)
        val t = post(PlaylistNews.PATH, "action" to "wholeback", "folder" to k.id, "copies" to "on")
        assertTrue(t, t.startsWith("/tools/task/"))
        val until = System.currentTimeMillis() + 30_000
        while (env.store.data.jobs.isNotEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue(env.store.data.jobs.isEmpty() && FolderSyncs.list(env).isEmpty())
        assertEquals("the copies, none of the source", setOf("List x", "List y") to emptyList<String>(), other.deleted.toSet() to full.deleted.toList())
        assertEquals("each saved first", 2, kotlinx.coroutines.runBlocking { LocalFilesProvider.playlists(env) }.count { "List " in it.name })
    }

    @Test fun theApiAndTheCommandLineDoTheSame() {
        fill()
        val plan = api("GET", "folders/account?service=full&to=other").jsonObject
        assertEquals(listOf("2", "5", "1", "0"), listOf(plan["playlists"]!!.jsonArray.size.toString(), plan["songs"]!!.jsonPrimitive.content, plan["library"]!!.jsonArray.size.toString(), plan["synced"]!!.jsonPrimitive.content))
        cli("folders", "account", "full", "--to", "other").let { assertTrue(it, "2 playlists, 5 songs" in it && "Nothing was started" in it) }
        assertTrue(env.store.data.jobs.isEmpty())
        cli("folders", "account", "full", "--to", "other", "--removals", "--yes").let { assertTrue(it, "3 syncs made" in it) }
        settled()
        assertEquals(listOf("x", "y"), env.store.data.jobs.filter { it.mirrorRemovals }.map { it.source.playlistId })
        val k = api("GET", "folders").jsonObject["folders"]!!.jsonArray.single().jsonObject
        assertEquals(listOf("account", "3", "0", "0"), listOf("kind", "made", "byHand", "shared").map { k[it]!!.jsonPrimitive.content })
        val id = k["id"]!!.jsonPrimitive.content
        cli("folders", "takeback", id).let { assertTrue(it, "3 syncs deleted, 0 copied" in it) }
        assertTrue(env.store.data.jobs.isEmpty() && other.deleted.isEmpty())
        api("POST", "folders/$id/takeback", """{"copies":true}""", 404)
        api("POST", "folders", """{"account":"csv","to":"other"}""", 400)
        api("GET", "folders/account?service=full&to=full", code = 400)
        for (n in listOf("show_whole_account", "copy_whole_account", "take_back_whole_account")) assertTrue(n, McpParity.tools.any { it.name == n })
    }

    @Test fun aCopyWithASongAddedByHandIsSaidAndStays() {
        fill()
        post("/playlists/full/account", "to" to "other"); settled()
        val (copy, plain) = listOf("x", "y").map { jobs().getValue(it).target.playlistId!! }
        kotlinx.coroutines.runBlocking { other.addTracks(env, copy, listOf(Track("byhand", "Another one", listOf("Somebody")))) }
        val id = FolderSyncs.list(env).single().id
        val done = api("POST", "folders/$id/takeback", """{"copies":true}""").jsonObject
        assertEquals(listOf("3", "1", "1", "0", "0"), listOf("syncs", "playlists", "byHand", "shared", "failed").map { done[it]!!.jsonPrimitive.content })
        assertEquals(listOf(plain), other.deleted.toList())
    }
}
