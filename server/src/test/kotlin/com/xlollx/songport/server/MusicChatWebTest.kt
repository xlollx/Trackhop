package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.chat.MusicChats
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SharedTransports
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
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
import java.io.PrintStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The user's own Telegram chat on Desktop and Docker: set up, read while the server runs, answered. A stand-in for Telegram, never the real one. */
class MusicChatWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var telegram: MockWebServer
    private lateinit var server: HttpServer
    private lateinit var runner: Runner
    private lateinit var env: ServerEnv
    private lateinit var data: java.io.File
    private lateinit var base: String
    private lateinit var token: String
    private val bot = "1".repeat(9) + ":" + "Fake" + "x".repeat(31)
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private val updates = ArrayList<Pair<Long, String>>()
    private val said = java.util.Collections.synchronizedList(ArrayList<Pair<String, String>>())
    private var last = 100L

    private fun says(chat: Long, text: String) = synchronized(updates) {
        last++
        updates += last to """{"update_id":$last,"message":{"message_id":$last,"date":${System.currentTimeMillis() / 1000},"from":{"id":7,"first_name":"Secretname"},"chat":{"id":$chat,"type":"supergroup","title":"Songs $chat"},"text":"$text"}}"""
    }

    private fun answer(r: RecordedRequest): MockResponse {
        fun ok(s: String) = MockResponse().setBody("""{"ok":true,"result":$s}""")
        val (who, method) = r.requestUrl!!.pathSegments.let { it[0] to it[1] }
        if (who != "bot$bot") return MockResponse().setResponseCode(401).setBody("""{"ok":false,"error_code":401,"description":"Unauthorized"}""")
        val body = r.body.readUtf8()
        return when (method) {
            "getMe" -> ok("""{"id":555,"username":"my_songs_bot","can_read_all_group_messages":true}""")
            "getUpdates" -> synchronized(updates) {
                val from = Regex(""""offset":(\d+)""").find(body)?.groupValues?.get(1)?.toLong() ?: r.requestUrl!!.queryParameter("offset")?.toLongOrNull() ?: 0
                if (from > 0) updates.removeAll { it.first < from }
                ok(updates.joinToString(",", "[", "]") { it.second })
            }
            "getChat" -> ok("""{"id":1,"type":"supergroup"}""")
            "getChatMemberCount" -> ok("2")
            "getChatMember" -> ok("""{"status":"member"}""")
            "sendMessage", "setMessageReaction" -> { said += method to body; ok(if (method == "sendMessage") """{"message_id":${9000 + said.size}}""" else "true") }
            else -> MockResponse().setResponseCode(404)
        }
    }

    @Before fun start() {
        telegram = MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(request) }; start() }
        Notify.telegramApi = telegram.url("/").toString().trimEnd('/')
        ChatListener.minPauseMs = 50
        installServerConnectors()
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("csv"), connectorsInit = true) }
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        base = "http://127.0.0.1:${server.address.port}"
        token = Api.newToken(env)
    }

    @After fun stop() {
        runner.stop(); server.stop(0); telegram.shutdown(); LocalKey.reset()
        Notify.telegramApi = "https://api.telegram.org"
        ChatListener.minPauseMs = 1_000
    }

    private fun page(path: String, form: Map<String, String>? = null): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).let { b ->
            if (form == null) b.GET() else b.header("Content-Type", "application/x-www-form-urlencoded").header("Origin", base)
                .POST(HttpRequest.BodyPublishers.ofString(form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }))
        }.build(), HttpResponse.BodyHandlers.ofString(),
    )
    private fun to(r: HttpResponse<String>) = r.headers().firstValue("Location").orElse("no redirect: ${r.body()}")

    private fun api(method: String, path: String, body: String? = null, code: Int = 200): JsonElement {
        val r = client.send(
            HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $token").header("Content-Type", "application/json")
                .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals("$method $path: ${r.body()}", code, r.statusCode())
        assertFalse("the token is never given back", bot in r.body())
        return Json.parseToJsonElement(r.body())
    }
    private fun JsonObject.s(k: String) = this[k]!!.jsonPrimitive.content

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").replace("\r\n", "\n")
    }

    private fun waitFor(what: String, yes: () -> Boolean) {
        repeat(2_400) { if (yes()) return; Thread.sleep(25) }
        error("not in time: $what; said: $said")
    }
    private fun files(name: String) = runBlocking { runCatching { LocalFilesProvider.tracks(env, name) }.getOrDefault(emptyList()).map { it.title } }

    /** The two steps of the page: the bot's token, then the chat found; the page never holds the token. */
    private fun setUp(): String {
        says(-100777, "hello")
        val found = page("/tools/telegram", mapOf("token" to bot, "do" to "find")).body()
        assertTrue(found, found.contains("Songs -100777") && bot !in found)
        val draft = Regex("""name="draft" value="([^"]+)"""").find(found)!!.groupValues[1]
        val at = to(page("/tools/telegram", mapOf("draft" to draft, "chat" to "-100777|", "do" to "use")))
        assertTrue(at, at.startsWith("/tools/telegram/"))
        return at.substringAfterLast('/')
    }

    @Test fun aSongWrittenInTheChatIsInThePlaylistWithinSeconds() {
        val id = setUp()
        val c = MusicChats.all(env).single()
        assertEquals(id to true, c.channel to c.commands)
        val here = page("/tools/telegram/$id").body()
        assertTrue(here, here.contains("They go nowhere yet") && here.contains("/syncs/new?src=chat&amp;srcPlaylist=$id"))
        val form = page("/syncs/new?src=chat&dst=csv&srcPlaylist=$id").body()
        assertTrue("a chat only adds", form.contains("""name="changes" value="add" checked"""))
        assertTrue("its songs start it, no clock", form.contains("""<option value="0" selected>manual"""))
        env.store.upsertJob(SyncJob("j", "Chat songs", PlaylistRef("chat", id, "Songs"), PlaylistRef("csv", null, "From the chat")))
        says(-100777, "Band 3 - Song Number 3")
        says(-100999, "Band 9 - Song Number 9")
        waitFor("the song in the playlist") { files("From the chat") == listOf("Song Number 3") }
        waitFor("the reaction") { said.any { it.first == "setMessageReaction" } }
        assertTrue("nothing to a chat that is not the user's", said.none { "-100999" in it.second })
        says(-100777, "/last")
        waitFor("the answer to /last") { said.any { it.first == "sendMessage" && "Chat songs" in it.second } }
        assertTrue(page("/tools/telegram/$id").body().contains("Band 3 – Song Number 3"))
        assertTrue("used by a sync, it stays", to(page("/tools/telegram/$id", mapOf("do" to "stop"))).contains("err="))
        env.store.deleteJob("j")
        assertEquals("/tools/telegram", to(page("/tools/telegram/$id", mapOf("do" to "stop"))))
        assertTrue(MusicChats.all(env).isEmpty() && Notify.channels(env).isEmpty())
    }

    @Test fun theDiaryAndTheSwitchesThroughTheApiAndTheCommandLine() {
        val id = setUp()
        runBlocking { LocalFilesProvider.importTracks(env, "Best", listOf(com.xlollx.songport.model.Track("a", "Old", listOf("Band")))) }
        val x = api("PATCH", "chats/$id", """{"commands":false,"diary":[{"service":"csv","playlist":"Best"}]}""").jsonObject
        assertEquals("false", x.s("commands"))
        assertEquals("Best", x["diary"]!!.jsonArray.single().jsonObject.s("name"))
        api("PATCH", "chats/$id", """{"diary":[{"service":"csv","playlist":"nope"}]}""", 400)
        api("GET", "chats/none", code = 404)
        assertEquals("my_songs_bot", api("GET", "chats").jsonArray.single().jsonObject.s("bot"))
        val shown = cli("chats")
        assertTrue(shown.second, shown.first == 0 && shown.second.contains("from csv:Best"))
        assertEquals(0, cli("chats", "set", "Songs -100777", "--no-diary", "--listen", "off").first)
        assertEquals(false to 0, MusicChats.all(env).single().let { it.listen to it.diary.size })
        assertEquals(2, cli("chats", "set", "Songs -100777", "--listen", "maybe").first)
        assertTrue(cli("chats", "find", "--channel", "Songs -100777").second.contains("-100777  Songs -100777"))
        val made = cli("new", "chat", "Songs -100777", "csv", "--name", "From Telegram")
        assertEquals(made.second, 0, made.first)
        assertEquals(PlaylistRef("chat", id, "Songs -100777"), env.store.data.jobs.single().source)
        env.store.deleteJob(env.store.data.jobs.single().id)
        assertEquals(0, cli("chats", "rm", "Songs -100777").first)
        api("POST", "chats", """{"token":"$bot"}""", 400)
        assertEquals("Mine", api("POST", "chats", """{"token":"$bot","chat":"-100777","name":"Mine"}""", 201).jsonObject.s("name"))
        assertFalse("not in a report either", bot in api("GET", "diagnostics").toString())
    }

    @Test fun aChatFeedsASharedPlaylistFromItsPageToAFriend() {
        val folder = tmp.newFolder("met").path
        val at = to(page("/tools/shared/new", mapOf("group" to "Friday", "name" to "Ana", "service" to "csv", "playlist" to "?new", "via" to "folder", "folder" to folder))).substringBefore('?')
        val g = env.store.data.groups.single()
        waitFor("the group's first run") { env.store.job(g.jobId)?.lastReportId != null }
        val friend = ServerEnv(tmp.newFolder("friend"), Strings.load(null), "http://127.0.0.1")
        val theirs = SharedGroups.join(friend, Invite.parse(SharedTransports.invite(env, g).link())!!, folder, "", "Ben", "Files", PlaylistRef("csv", null, "Friday")).first
        // From the group's page to a chat not set up yet, and back to it.
        assertTrue(page(at).body().contains("$at/chat"))
        assertTrue(page("$at/chat").body().contains("/tools/telegram?for=${g.id}"))
        says(-100777, "hello")
        val found = page("/tools/telegram", mapOf("token" to bot, "do" to "find", "for" to g.id)).body()
        val draft = Regex("""name="draft" value="([^"]+)"""").find(found)!!.groupValues[1]
        val back = to(page("/tools/telegram", mapOf("draft" to draft, "chat" to "-100777|", "do" to "use", "for" to g.id)))
        assertTrue(back, back.startsWith("$at/chat"))
        val chat = MusicChats.all(env).single().channel
        assertTrue(page(back).body().contains("Songs -100777"))
        assertTrue(to(page("$at/chat", mapOf("chat" to chat))).startsWith("$at/chat?ok="))
        page("$at/chat", mapOf("chat" to chat))
        assertEquals("asked twice, one sync", 1, MusicChats.syncs(env, chat).size)
        says(-100777, "Band 3 - Song Number 3")
        waitFor("the song in the group") { SharedGroups.listing(friend, theirs).map { it.title } == listOf("Song Number 3") }
        waitFor("the reaction") { said.any { it.first == "setMessageReaction" } }
        assertEquals(chat, api("GET", "shared/${g.id}").jsonObject["chats"]!!.jsonArray.single().jsonPrimitive.content)
        assertTrue("said on the group's page", page(at).body().contains("Songs -100777"))
    }
}
