package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LocalFilesProvider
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

/** Shared playlists made and joined on Desktop and Docker: the pages, the API and the command line, with an ntfy server in memory and a friend with a Trackhop of their own. */
class SharedPagesTest {
    @get:Rule val tmp = TemporaryFolder()
    /** As much of ntfy as a group needs; [full]: it takes nothing more today. */
    @Volatile private var full = false
    private val ntfy = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            private val kept = ArrayList<Triple<Long, String, String>>()
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(kept) {
                val t = System.currentTimeMillis() / 1000
                val topic = request.requestUrl!!.pathSegments[0]
                if (request.method == "POST") {
                    if (full) return MockResponse().setResponseCode(429).setBody("""{"code":42908,"http":429,"error":"limit reached: daily message quota reached"}""")
                    kept += Triple(t, topic, request.body.readUtf8()); return MockResponse().setBody("""{"time":$t}""")
                }
                val from = request.requestUrl?.queryParameter("since")?.toLongOrNull() ?: 0
                MockResponse().setBody(kept.withIndex().filter { (_, m) -> m.first >= from && m.second == topic }.joinToString("") { (i, m) -> """{"id":"m$i","time":${m.first},"event":"message","message":${JsonPrimitive(m.third)}}""" + "\n" })
            }
        }
        start()
    }
    private val meet get() = ntfy.url("/").toString().trimEnd('/')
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

    @After fun stop() { runner.stop(); server.stop(0); ntfy.shutdown(); LocalKey.reset() }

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

    @Test fun theFirstWayNeedsNothingAndIsChosen() {
        val first = page("/tools/shared").body()
        assertTrue(first, "/tools/shared/new" in first && "/tools/shared/join" in first)
        val new = page("/tools/shared/new").body()
        assertTrue(new, Regex("""value="ntfy" checked""").containsMatchIn(new))
        assertEquals("one is chosen", 1, Regex("""name="via" value="[a-z]+" checked""").findAll(new).count())
        assertTrue("the easy one comes first", new.indexOf("value=\"ntfy\"") < new.indexOf("value=\"folder\""))
        assertTrue(new, "Nothing to set up" in new && "value=\"Best\"" in new)
        assertFalse("no server of the user's to meet on: not offered", "value=\"server\"" in new)
        assertEquals(400, page("/tools/shared/new", form + ("group" to "")).statusCode())
        assertEquals(400, page("/tools/shared/new", form + mapOf("via" to "folder", "folder" to File(data, "not there").path)).statusCode())
        assertTrue("nothing was made", groups().isEmpty() && env.store.data.jobs.isEmpty())
    }

    @Test fun aGroupMadeOnThePageReachesAFriendAndTheirSongsComeBack() {
        val at = to(page("/tools/shared/new", form + mapOf("other" to "on", "server" to meet))).substringBefore('?')
        val g = groups().single()
        assertEquals("/tools/shared/${g.id}", at)
        assertEquals(Invite.NTFY to true, g.transport to g.createdHere)
        waitFor("the songs sent") { env.store.job(g.twinId)?.lastReportId != null }
        val theirs = friendJoins(g)
        assertEquals(setOf("Song 1", "Song 2"), heard(theirs))
        val shown = page(at).body()
        val invite = SharedTransports.invite(env, g)
        assertTrue(shown, "Friday" in shown && "Ana" in shown && "Best" !in shown.substringBefore("<body"))
        assertTrue("the invite and its code", Html.h(invite.link()) in shown && invite.code.split('-').all { "<b>$it</b>" in shown } && "<svg" in shown)
        assertTrue("the friend is there within the page's own look", "Ben" in shown || "Ben" in page(at).body())
        // Made a curator by the one who made the group, the friend's song comes here.
        val ben = SharedGroups.members(theirs, SharedGroups.load(friend, theirs.id)).single { it.me }.id
        assertTrue(to(page(at, mapOf("do" to "role", "member" to ben, "curator" to "1"))).startsWith(at))
        SharedGroups.refresh(friend, theirs)
        SharedGroups.add(friend, theirs, listOf(song(3)))
        page(at, mapOf("do" to "run"))
        waitFor("the friend's song") { "Song 3" in here("Best") }
        assertTrue("Ben" in page(at).body())
        assertEquals("/tools/shared", to(page(at, mapOf("do" to "leave"))).substringBefore('?'))
        assertTrue(groups().isEmpty() && here("Best").size == 3)
    }

    @Test fun aGroupInAFolderAndOneJoinedFromItsLink() {
        val folder = tmp.newFolder("met").path
        val at = to(page("/tools/shared/new", form + mapOf("via" to "folder", "folder" to folder))).substringBefore('?')
        val g = groups().single()
        waitFor("the file in the folder") { env.store.job(g.twinId)?.lastReportId != null }
        assertEquals(setOf("Song 1", "Song 2"), heard(friendJoins(g, folder)))
        assertFalse("a folder's invite is no secret", "gkey err" in page(at).body())
        // The other way round: the friend's group, joined here from the page.
        val theirs = SharedGroups.create(friend, "Sunday", meet, "ntfy", "Ben", "Files", PlaylistRef("csv", "x", "x"), transport = Invite.NTFY)
        SharedGroups.add(friend, theirs, listOf(song(7)))
        val link = SharedTransports.invite(friend, theirs).link()
        assertEquals(400, page("/tools/shared/join", mapOf("link" to "https://example.org")).statusCode())
        val asked = page("/tools/shared/join", mapOf("link" to link)).body()
        assertTrue(asked, "Sunday" in asked && "value=\"join\"" in asked)
        assertEquals("only looked at", 1, groups().size)
        to(page("/tools/shared/join", mapOf("link" to link, "name" to "Ana", "service" to "csv", "do" to "join")))
        waitFor("the friend's songs") { here("Sunday") == setOf("Song 7") }
        // The sync the other way knows the playlist the first one made: no error, and once a curator the songs go out.
        waitFor("both ways") { env.store.job(groups().last().twinId)?.lastReportId != null }
        assertEquals(emptyList<String?>(), env.store.data.reports.mapNotNull { it.error })
        val ana = SharedGroups.members(theirs, SharedGroups.refresh(friend, theirs)).single { it.name == "Ana" }.id
        SharedGroups.setCurator(friend, theirs, ana, true)
        runBlocking { LocalFilesProvider.addTracks(env, "Sunday", listOf(song(8))) }
        waitFor("Ana's song at the friend's") { ("Song 8" in heard(theirs)).also { if (!it) { page("/tools/shared/${theirs.id}", mapOf("do" to "run")); SharedGroups.refresh(friend, theirs) } } }
        SharedGroups.setCurator(friend, theirs, ana, false)
        page("/tools/shared/${theirs.id}", mapOf("do" to "run"))
        waitFor("a follower again") { "name=\"mode\"" in page("/tools/shared/${theirs.id}").body() }
        val follower = page("/tools/shared/${theirs.id}").body()
        assertTrue("a follower chooses how the copy behaves, and feeds no chat", "name=\"mode\"" in follower && "/chat\"" !in follower)
    }

    @Test fun theFormOfOlderScriptsStillJoins() {
        val theirs = SharedGroups.create(friend, "Sunday", meet, "ntfy", "Ben", "Files", PlaylistRef("csv", "x", "x"), transport = Invite.NTFY)
        SharedGroups.add(friend, theirs, listOf(song(7)))
        val r = to(page("/tools/shared", mapOf("action" to "join", "link" to SharedTransports.invite(friend, theirs).link(), "name" to "Ana", "service" to "csv")))
        assertTrue(r, r.startsWith("/tools/shared?ok="))
        waitFor("its songs") { here("Sunday") == setOf("Song 7") }
        assertTrue(to(page("/tools/shared", mapOf("action" to "leave", "group" to theirs.id))).startsWith("/tools/shared?ok="))
        assertTrue(groups().isEmpty())
    }

    @Test fun aServerThatTakesNoMoreIsSaidAndTheSongsGoOutLater() {
        to(page("/tools/shared/new", form + mapOf("other" to "on", "server" to meet)))
        val g = groups().single()
        waitFor("the songs sent") { env.store.job(g.twinId)?.lastReportId != null }
        val theirs = friendJoins(g)
        full = true
        SharedGroups.add(env, g, listOf(song(5)))
        val said = page("/tools/shared/${g.id}").body()
        assertTrue(said, "Your latest changes are kept here" in said)
        assertFalse(api("GET", "shared/${g.id}").jsonObject["waitsUntil"] is JsonNull)
        assertEquals(setOf("Song 1", "Song 2"), heard(theirs))
        full = false
        File(data, "shared/ntfy/limits.json").delete() // the server's new day
        SharedGroups.refresh(env, g)
        assertEquals(setOf("Song 1", "Song 2", "Song 5"), heard(theirs))
        assertTrue(api("GET", "shared/${g.id}").jsonObject["waitsUntil"] is JsonNull)
    }

    @Test fun theSameThroughTheApiAndTheCommandLine() {
        api("POST", "shared", """{"group":"Friday","service":"nope"}""", 400)
        api("POST", "shared", """{"group":"Friday","service":"csv","meets":"pigeon"}""", 400)
        val made = api("POST", "shared", """{"group":"Friday","service":"csv","playlist":"best","name":"Ana","server":"$meet"}""", 201).jsonObject
        val id = made.s("id")
        assertEquals(id, Invite.parse(made.s("invite"))!!.groupId)
        val one = api("GET", "shared/$id").jsonObject
        assertEquals(made.s("invite"), one.s("invite"))
        assertEquals(0, one["chats"]!!.jsonArray.size)
        api("GET", "shared/nope", code = 404)
        api("PUT", "shared/$id/chat", """{"chat":"none"}""", 404)
        val folder = tmp.newFolder("met").path
        val c = cli("shared", "create", "Sunday", "csv", "--folder", folder, "--name", "Ana")
        assertEquals(c.second, 0, c.first)
        val g = groups().single { it.name == "Sunday" }
        assertTrue(c.second, SharedTransports.invite(env, g).link() in c.second)
        assertTrue(cli("shared", "show", g.id).second.contains("Invite: https://"))
        assertEquals(2, cli("shared", "create", "Sunday", "csv", "--here", "--ntfy", meet).first)
        assertTrue(cli("shared").second.let { "Friday" in it && "Sunday" in it })
        assertEquals(0, cli("shared", "leave", g.id).first)
    }
}
