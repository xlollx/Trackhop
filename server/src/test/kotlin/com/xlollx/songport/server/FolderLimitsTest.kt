package com.xlollx.songport.server

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.Base64

/** Who may point Trackhop at which folder of the server: an assistant and whoever shares the server only in the place set for that. */
class FolderLimitsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private lateinit var lists: File
    private lateinit var out: File
    private val open = mutableListOf<com.sun.net.httpserver.HttpServer>()

    private inner class Person(dir: File, permissions: Set<String>?, root: File?) {
        val env = ServerEnv(dir.apply { mkdirs() }, Strings.load("en"), "https://songport.example.org", permissions)
        private val server = Web(env, Runner(env), Auth(env), "sekret", "test", sharedRoot = root).start(0).also { open += it }
        val base = "http://127.0.0.1:${server.address.port}"
        val token = Api.newToken(env)
        val settings get() = env.store.data.settings

        fun api(body: String, path: String = "settings", method: String = "PATCH"): Pair<Int, String> = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(),
        ).let { it.statusCode() to it.body() }

        fun assistant(key: String, value: String) = Mcp.run(Cli.connect(base, token) { env.dataDir }, Mcp.callFor("change_setting", buildJsonObject { put("key", JsonPrimitive(key)); put("value", JsonPrimitive(value)) }))

        /** What the page answers, in words. */
        fun post(path: String, vararg form: Pair<String, String>): String = client.send(
            HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form.joinToString("&") { (k, v) -> java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8") })).build(), HttpResponse.BodyHandlers.ofString(),
        ).headers().firstValue("Location").orElse("").let { URLDecoder.decode(it, "UTF-8") }

        fun page(path: String): String = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString()).body()
    }

    /** Each folder's form on the pages, and what it saves. */
    private fun forms(p: Person, folder: String): Map<String, Pair<() -> String, () -> String>> = mapOf(
        "backup" to ({ p.post("/tools/backup", "action" to "settings", "schedule" to "WEEKLY", "folder" to folder) } to { p.settings.backupFolder }),
        "wanted" to ({ p.post("/tools/wanted", "action" to "folder", "folder" to folder, "format" to "csv") } to { p.settings.wantedFolder }),
        "games" to ({ p.post("/connectors/osu/games-folder", "folder" to folder) } to { p.settings.gamesFolder }),
        "kodi" to ({ p.post("/connectors/kodi/kodi-folder", "folder" to folder) } to { p.settings.kodiFolder }),
        "clone hero" to ({ p.post("/connectors/clonehero/clonehero-folder", "folder" to folder) } to { p.settings.cloneHeroFolder }),
    )

    @Before fun start() { installServerConnectors(); lists = tmp.newFolder("lists"); out = tmp.newFolder("elsewhere") }
    @After fun stop() { WatchedFolderServer.base = null; open.forEach { it.stop(0) } }

    @Test fun anAssistantPointsTrackhopOnlyAtTheBase() {
        val me = Person(tmp.newFolder("data"), null, null)
        val keys = listOf("backupFolder" to { me.settings.backupFolder }, "wantedFolder" to { me.settings.wantedFolder }, "gamesFolder" to { me.settings.gamesFolder })
        val inside = File(lists, "mine").apply { mkdirs() }
        Files.createSymbolicLink(File(lists, "way out").toPath(), out.toPath())
        for ((key, saved) in keys) {
            me.assistant(key, inside.path).let { assertFalse("$key ${it.second}", it.first); assertTrue(it.second, it.second.contains(WatchedFolderServer.BASE)) }
            assertEquals(key, "", saved())
        }
        WatchedFolderServer.base = lists
        for ((key, saved) in keys) {
            for (f in listOf(out.path, File(lists, "way out").path, File(lists, "../elsewhere").path)) {
                me.assistant(key, f).let { assertFalse("$key $f", it.first); assertTrue(it.second, it.second.contains(lists.path)) }
                assertEquals(key, "", saved())
            }
            me.assistant(key, inside.path).let { assertTrue("$key ${it.second}", it.first) }
            assertEquals(key, inside.path, saved())
            // The owner's own token goes anywhere, as it always did.
            assertEquals(key, 200, me.api("""{"$key":"${out.path}"}""").first)
            assertEquals(key, out.path, saved())
        }
        WatchedFolderServer.base = null
        // To stop is to point nowhere; what is no folder is changed as before.
        for ((key, saved) in keys) { assertTrue(key, me.assistant(key, "").first); assertEquals(key, "", saved()) }
        assertTrue(me.assistant("backupKeepDays", "30").first); assertEquals(30, me.settings.backupKeepDays)
    }

    @Test fun whoSharesTheServerChoosesOnlyInTheirOwnFolder() {
        val root = tmp.newFolder("shared")
        val ana = Person(File(root, "users/ana"), setOf(Permissions.FOLDERS, Permissions.API), root)
        val hers = File(lists, "ana/copies").apply { mkdirs() }; val his = File(lists, "bob").apply { mkdirs() }
        for ((what, form) in forms(ana, hers.path)) { form.first().let { assertTrue("$what: $it", it.contains("only the admin can choose one")) }; assertEquals(what, "", form.second()) }
        assertTrue(ana.api("""{"gamesFolder":"${hers.path}"}""").let { it.first == 400 && it.second.contains("only the admin can choose one") })
        WatchedFolderServer.base = lists
        // What there is on the server is not said either: the same words for a folder that is there and one that is not.
        for (f in listOf(his.path, lists.path, out.path, "/no/such/folder", File(lists, "ana/../bob").path, File(lists, "anabel").apply { mkdirs() }.path))
            for ((what, form) in forms(ana, f)) { form.first().let { assertTrue("$what $f: $it", it.contains("choose ${File(lists, "ana").path} or a folder in it")) }; assertEquals("$what $f", "", form.second()) }
        for (key in listOf("backupFolder", "wantedFolder", "gamesFolder")) assertEquals(key, 400, ana.api("""{"$key":"${his.path}"}""").first)
        for ((what, form) in forms(ana, hers.path)) { form.first().let { assertTrue("$what: $it", it.contains("ok=")) }; assertEquals(what, hers.path, form.second()) }
        // Trackhop's own data folder, offered by a button on the page, stays theirs.
        assertTrue(ana.post("/tools/wanted", "action" to "folder", "usedata" to "1").contains("ok="))
        // Whoever manages the server chooses any.
        val boss = Person(File(root, "users/boss"), setOf(Permissions.FOLDERS, Permissions.ADMIN), root)
        for ((what, form) in forms(boss, out.path)) { form.first().let { assertTrue("$what: $it", it.contains("ok=")) }; assertEquals(what, out.path, form.second()) }
    }

    /** A shared playlist's group may meet in a folder: the same places. */
    @Test fun aGroupMeetsOnlyInAFolderOfOnesOwn() {
        val root = tmp.newFolder("shared")
        val ana = Person(File(root, "users/ana"), setOf(Permissions.FOLDERS, Permissions.API), root)
        val hers = File(lists, "ana/met").apply { mkdirs() }
        fun make(folder: File) = ana.api("""{"group":"Sunday","name":"Ana","service":"csv","meets":"folder","folder":"${folder.path}"}""", "shared", "POST")
        make(hers).let { assertEquals(it.second, 400, it.first); assertTrue(it.second, it.second.contains("only the admin can choose one")) }
        assertTrue(ana.page("/tools/shared/new").contains("only the admin can choose one"))
        WatchedFolderServer.base = lists
        make(out).let { assertEquals(it.second, 400, it.first); assertTrue(it.second, it.second.contains("or a folder in it")) }
        assertEquals(emptyList<String>(), ana.env.store.data.groups.map { it.name })
        make(hers).let { assertEquals(it.second, 201, it.first) }
        assertEquals(listOf(hers.path), ana.env.store.data.groups.map { it.folder })
    }

    /** Chosen before there was such a rule (or by the admin for them): nothing stops, and the rest of the form is still saved. */
    @Test fun aFolderChosenBeforeStays() {
        val root = tmp.newFolder("shared")
        val ana = Person(File(root, "users/ana"), setOf(Permissions.FOLDERS, Permissions.API), root)
        ana.env.store.updateSettings { it.copy(backupFolder = out.path, wantedFolder = out.path, gamesFolder = out.path, kodiFolder = out.path, cloneHeroFolder = out.path) }
        assertTrue(ana.env.gamesSink() != null && ana.env.kodiSink() != null)
        for (base in listOf(null, lists)) {
            WatchedFolderServer.base = base
            for ((what, form) in forms(ana, out.path)) form.first().let { assertTrue("$what: $it", it.contains("ok=")) }
        }
        assertEquals(com.xlollx.songport.model.Schedule.WEEKLY, ana.settings.backupSchedule)
        assertEquals(200, ana.api("""{"backupFolder":"${out.path}","backupKeepDays":30}""").first)
        for ((what, form) in forms(ana, "")) { assertTrue(what, form.first().contains("ok=")); assertEquals(what, "", form.second()) }
    }

    @Test fun thePagesSayWhichFolder() {
        val root = tmp.newFolder("shared")
        val ana = Person(File(root, "users/ana"), setOf(Permissions.FOLDERS), root)
        val pages = listOf("/tools/backup", "/tools/wanted/where", "/connectors/osu", "/connectors/kodi", "/connectors/clonehero")
        for (p in pages) ana.page(p).let { assertTrue(p, it.contains("only the admin can choose one")); assertFalse(p, it.contains("type=\"text\" name=\"folder\"") || it.contains("id=\"wt-folder\"")) }
        WatchedFolderServer.base = lists
        for (p in pages) ana.page(p).let { assertTrue(p, it.contains("choose ${File(lists, "ana").path} or a folder in it")); assertTrue(p, it.contains("placeholder=\"${File(lists, "ana").path}\"")) }
        val me = Person(tmp.newFolder("data"), null, null)
        for (p in pages) me.page(p).let { assertFalse(p, it.contains("server is shared")); assertTrue(p, it.contains("name=\"folder\"")) }
    }

    /** An invite names where its group meets: the same addresses as for a group made here, whatever the invite is for. */
    @Test fun anInviteFollowsTheRulesOfANewGroup() {
        val root = tmp.newFolder("shared")
        val ana = Person(File(root, "users/ana"), setOf(Permissions.API), root)
        val key = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 })
        val maker = com.xlollx.songport.shared.Identity.create().id
        fun invite(server: String, follow: Boolean) = com.xlollx.songport.shared.Invite("0123456789abcdef", "Sunday", maker, transport = com.xlollx.songport.shared.Invite.NTFY, server = server, key = key, follow = follow).link()
        for (follow in listOf(false, true)) for (server in listOf("http://127.0.0.1:9", "http://169.254.1.1", "http://localhost:9")) {
            val link = invite(server, follow)
            assertTrue("a whole invite", com.xlollx.songport.shared.Invite.parse(link) != null)
            ana.api("""{"link":"$link","service":"csv","name":"Ana"}""", "shared", "POST").let { assertEquals("$server $follow ${it.second}", 400, it.first); assertTrue(it.second, it.second.contains("only the admin can use it")) }
            assertTrue(ana.env.store.data.groups.isEmpty())
        }
        // The home network stays open, as for a new group; whoever has the server for themselves uses any.
        val me = Person(tmp.newFolder("data"), null, null)
        for ((who, server) in listOf(ana to "http://192.168.1.50:8081", me to "http://127.0.0.1:9"))
            who.api("""{"link":"${invite(server, false)}","service":"csv","name":"Ana"}""", "shared", "POST").let { assertFalse(it.second, it.second.contains("only the admin")) }
    }

    @Test fun theAddressOfLidarrIsForThePage() {
        val me = Person(tmp.newFolder("data"), null, null)
        fun set(value: String) = runCatching { me.assistant("lidarrUrl", value) }.exceptionOrNull()?.message.orEmpty()
        for (v in listOf("http://192.168.1.50:8686", "")) assertTrue(set(v), set(v).contains("on the Trackhop page"))
        assertEquals("", LidarrSettings.read(me.env).url)
        // The user's own token, as before.
        assertEquals(200, me.api("""{"lidarrUrl":"http://192.168.1.50:8686"}""").first)
    }
}
