package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.CloudNet
import com.xlollx.songport.shared.CloudWays
import okio.Buffer
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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

/** Groups that meet through a file in the user's cloud, from the pages, the API and the command line. */
class CloudPagesTest {
    @get:Rule val tmp = TemporaryFolder()
    /** A cloud whose program keeps [drive] in step: its files, by link. [shared]: the links are open to everyone. */
    @Volatile private var shared = true
    private lateinit var drive: File
    private val cloud = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val f = File(drive, request.requestUrl!!.pathSegments.joinToString("/"))
                return if (!shared) MockResponse().setBody("<html>Sign in</html>") else if (f.isFile) MockResponse().setBody(Buffer().write(f.readBytes())) else MockResponse().setResponseCode(404)
            }
        }
        start()
    }
    private fun link(name: String) = "http://localhost:${cloud.port}/$name"
    private fun testing(on: Boolean) = CloudNet::class.java.getDeclaredField("testing").run { isAccessible = true; setBoolean(null, on) }
    private lateinit var server: HttpServer
    private lateinit var runner: Runner
    private lateinit var env: ServerEnv
    private lateinit var friend: ServerEnv
    private lateinit var data: File
    private lateinit var base: String
    private lateinit var token: String
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    @Before fun start() {
        installServerConnectors()
        testing(true)
        drive = tmp.newFolder("drive")
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("csv"), connectorsInit = true) }
        friend = ServerEnv(tmp.newFolder("friend"), Strings.load(null), "http://127.0.0.1")
        runBlocking { LocalFilesProvider.importTracks(env, "Best", listOf(song(1), song(2))) }
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() { runner.stop(); server.stop(0); cloud.shutdown(); testing(false); LocalKey.reset() }

    private fun song(n: Int) = Track("t$n", "Song $n", listOf("Band $n"), "Album", 200_000)
    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )
    private fun to(r: HttpResponse<String>) = r.headers().firstValue("Location").orElseGet { error("no redirect: ${r.body()}") }
    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonElement {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        return Json.parseToJsonElement(r.body())
    }
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }
    private fun waitFor(what: String, yes: () -> Boolean) {
        repeat(1_600) { if (yes()) return; Thread.sleep(25) }
        error("not in time: $what; reports: ${env.store.data.reports.map { it.jobName to it.error }}")
    }

    private fun groups() = env.store.data.groups
    /** The friend joins from the invite, on an older or another Trackhop: only the group's own files and messages between them. */
    private fun friendJoins(g: SharedGroup, folder: String = ""): SharedGroup =
        SharedGroups.join(friend, Invite.parse(SharedTransports.invite(env, g).link())!!, folder, "", "Ben", "Files", PlaylistRef("csv", null, g.name)).first
    private fun heard(g: SharedGroup): Set<String> = SharedGroups.listing(friend, g).map { it.title }.toSet()
    private fun here(name: String) = runBlocking { runCatching { LocalFilesProvider.tracks(env, name) }.getOrDefault(emptyList()).map { it.title }.toSet() }
    private val form get() = mapOf("group" to "Friday", "name" to "Ana", "service" to "csv", "playlist" to "Best", "via" to "ntfy")


    @Test fun theOtherWaysAreClosedUntilAskedFor() {
        val new = page("/tools/shared/new").body()
        assertTrue(new, "<details class=\"ways\"><summary>" in new)
        assertTrue("the automatic one stands above them", new.indexOf("value=\"ntfy\" checked") < new.indexOf("class=\"ways\""))
        for (k in listOf("cloud", "dav", "folder")) assertTrue(k, new.indexOf("value=\"$k\"") > new.indexOf("class=\"ways\""))
        assertTrue("one of them chosen: open", "<details class=\"ways\" open>" in page("/tools/shared/new?via=cloud").body())
    }

    @Test fun aFileInTheCloudIsMadeSharedAndReadByItsLink() {
        val f = form + mapOf("via" to "cloud", "file" to drive.path)
        // Step 1: the file, in the folder given; nothing else is made yet.
        val step = page("/tools/shared/new", f + ("do" to "cloudfile")).body()
        val file = File(drive, CloudServer.FILE_NAME)
        assertTrue(step, file.isFile && Html.h(file.path) in step && groups().isEmpty())
        assertEquals("its link is missing", 400, page("/tools/shared/new", f).statusCode())
        shared = false
        assertTrue("not open to everyone", page("/tools/shared/new", f + ("fileLink" to link(file.name))).let { it.statusCode() == 400 && "Share it with anyone" in it.body() })
        shared = true
        assertTrue("another file", page("/tools/shared/new", f + ("fileLink" to link("other"))).statusCode() == 400)
        assertTrue("nothing was made", groups().isEmpty() && env.store.data.jobs.isEmpty())
        val at = to(page("/tools/shared/new", f + ("fileLink" to link(file.name)))).substringBefore('?')
        val g = groups().single()
        assertEquals(Invite.CLOUD to file.path, g.transport to g.cloudFile)
        waitFor("the songs in the file") { env.store.job(g.twinId)?.lastReportId != null }
        assertFalse("sealed", "Song 1" in file.readText() || "Friday" in file.readText())
        val theirs = friendJoins(g)
        assertEquals(setOf("Song 1", "Song 2"), heard(theirs))
        val shown = page(at).body()
        assertTrue(shown, "id=\"row-cloud\"" in shown && "id=\"row-friend\"" in shown && Html.h(link(file.name)) in shown)
        // The friend's own file, whose link they send: a member from then on, and once a curator their song comes here.
        val bens = File(drive, "ben.trackhop").path
        CloudWays.prepare(friend, bens)
        val writes = SharedGroups.setCloudFile(friend, theirs, bens, link("ben.trackhop"))
        assertTrue(to(page(at, mapOf("do" to "friend", "fileLink" to link("nothing.trackhop")))).contains("err="))
        assertFalse(to(page(at, mapOf("do" to "friend", "fileLink" to link("ben.trackhop")))).contains("err="))
        val ben = SharedGroups.members(writes, SharedGroups.load(friend, writes.id)).single { it.me }.id
        page(at, mapOf("do" to "role", "member" to ben, "curator" to "1"))
        waitFor("the curator's word in the file") { runCatching { SharedGroups.refresh(friend, writes).let { SharedGroups.role(writes, it) == SharedGroups.Role.CURATOR } }.getOrDefault(false) }
        SharedGroups.add(friend, writes, listOf(song(3)))
        // Asked for again while the sync that the new curator started is still going: that one may have read before the song was there.
        waitFor("the friend's song") { ("Song 3" in here("Best")).also { if (!it) page(at, mapOf("do" to "run")) } }
        assertTrue("Ben" in page(at).body())
    }

    @Test fun anAddressAtHomeIsForTheAdminOfASharedServer() {
        assertTrue(env.homeAddresses)
        val texts = Strings.load(null)
        assertFalse(ServerEnv(tmp.newFolder("guest"), texts, "http://127.0.0.1", permissions = setOf(Permissions.FOLDERS)).homeAddresses)
        assertTrue(ServerEnv(tmp.newFolder("admin"), texts, "http://127.0.0.1", permissions = setOf(Permissions.ADMIN)).homeAddresses)
    }

    @Test fun aFollowerMakesAFileOfTheirOwnOnThePage() {
        val anas = File(drive, "ana.trackhop").path
        CloudWays.prepare(friend, anas)
        val theirs = SharedGroups.create(friend, "Sunday", link("ana.trackhop"), "localhost", "Ben", "Files", PlaylistRef("csv", "x", "x"), transport = Invite.CLOUD, cloudFile = anas)
        SharedGroups.add(friend, theirs, listOf(song(7)))
        val invite = SharedTransports.invite(friend, theirs).link()
        to(page("/tools/shared/join", mapOf("link" to invite, "name" to "Ana", "service" to "csv", "do" to "join")))
        waitFor("the friend's songs") { here("Sunday") == setOf("Song 7") }
        val at = "/tools/shared/${theirs.id}"
        val made = to(page(at, mapOf("do" to "cloudmake", "file" to File(drive, "mine.trackhop").path)))
        assertTrue(made, "ok=" in made && made.endsWith("#row-cloud") && File(drive, "mine.trackhop").isFile)
        assertTrue(page(made.substringBefore('#')).body().contains("<details class=\"set\" id=\"row-cloud\" open"))
        val done = to(page(at, mapOf("do" to "cloud", "file" to File(drive, "mine.trackhop").path, "fileLink" to link("mine.trackhop"))))
        assertFalse(done, "err=" in done)
        assertTrue("the link to send", Html.h(link("mine.trackhop")) in page(at).body())
    }

    @Test fun theSameThroughTheApiAndTheCommandLine() {
        val file = File(drive, "list.trackhop")
        val asked = api("POST", "shared", """{"group":"Friday","service":"csv","playlist":"best","meets":"cloud","file":${JsonPrimitive(file.path)}}""", 400)
        assertTrue("$asked", file.isFile && file.path in asked.jsonObject.s("error"))
        val made = api("POST", "shared", """{"group":"Friday","service":"csv","playlist":"best","meets":"cloud","file":${JsonPrimitive(file.path)},"fileLink":"${link("list.trackhop")}"}""", 201).jsonObject
        assertEquals(Invite.CLOUD, Invite.parse(made.s("invite"))!!.transport)
        assertEquals(link("list.trackhop"), api("GET", "shared/${made.s("id")}").jsonObject.s("fileLink"))
        api("PUT", "shared/${made.s("id")}/file", """{"friend":"${link("nobody")}"}""", 400)
        // One file serves several groups.
        val c = cli("shared", "create", "Sunday", "csv", "--file", file.path, "--file-link", link("list.trackhop"))
        assertEquals(c.second, 0, c.first)
        assertEquals(2, groups().map { it.cloudFile }.count { it == file.path })
        api("POST", "shared", """{"group":"Monday","service":"csv","meets":"dav","folderLink":"https://files.example.org/no-share"}""", 400)
        api("POST", "shared", """{"group":"Monday","service":"csv","meets":"cloud","file":${JsonPrimitive(File(drive, "no/such/file").path)}}""", 400)
    }

    /** A service with one playlist of the user's own, which can be written: what a playlist to follow needs. */
    private inner class Shelf : MusicProvider {
        override val serviceId = "mem"
        override val displayName = "Mem"
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist("best", "Best", 2, ownedByMe = true))
        override suspend fun tracks(ctx: Env, playlistId: String) = listOf(song(1), song(2))
        override suspend fun search(ctx: Env, track: Track) = emptyList<Track>()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = error("who shares it makes none")
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("who shares it receives nothing")
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("who shares it receives nothing")
    }

    @Test fun aPlaylistToFollowThroughTheCloud() {
        val v2 = Features.v2; Features.v2 = true
        try { followed() } finally { Features.v2 = v2; installServerConnectors() }
    }

    private fun followed() {
        Providers.install(Providers.engineFactories() + Providers.Factory("mem") { Shelf() })
        env.store.updateSettings { it.copy(connectors = listOf("csv", "mem")) }
        // On the page: under "Other ways", its file made first.
        val asked = to(page("/playlists/mem/best", mapOf("action" to "follow", "do" to "cloudfile", "via" to "cloud", "file" to File(drive, "page.trackhop").path)))
        assertTrue(asked, "file=" in asked && File(drive, "page.trackhop").isFile && groups().isEmpty())
        assertTrue("<details class=\"ways\" open>" in page(asked.substringBefore('#')).body())
        val file = File(drive, "follow.trackhop")
        CloudWays.prepare(env, file.path)
        api("POST", "services/mem/playlists/best/follow", """{"file":${JsonPrimitive(file.path)},"fileLink":"${link("follow.trackhop")}"}""", 201)
        val g = groups().single()
        assertTrue(g.follow && g.transport == Invite.CLOUD)
        waitFor("the songs in the file") { env.store.job(g.twinId)?.lastReportId != null }
        val theirs = friendJoins(g)
        assertEquals(setOf("Song 1", "Song 2"), heard(theirs))
        val shown = page("/tools/shared/${g.id}").body()
        assertTrue(shown, "Stop sharing it" in shown && "row-friend" !in shown && "Others can follow it" in shown)
    }
}
