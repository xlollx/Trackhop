package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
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
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** Stars and plays between servers ([MarksServer]) on the page, the API and the command line, from an Emby to a Jellyfin, both played here. */
class MarksServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var home: HttpServer
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private val written = CopyOnWriteArrayList<String>()
    private val base get() = "http://127.0.0.1:${server.address.port}"
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())

    private fun song(id: String, title: String, stars: Int, plays: Int) =
        """{"Id":"$id","Name":"$title","Type":"Audio","Artists":["Velmora"],"Album":"Ferries","RunTimeTicks":2000000000,"UserData":{"PlayCount":$plays,"Rating":${stars * 2}}}"""

    @Before fun start() {
        installServerConnectors()
        home = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        home.createContext("/") { ex ->
            val path = ex.requestURI.path
            val query = ex.requestURI.rawQuery.orEmpty()
            val jelly = path.startsWith("/jelly")
            val sent = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val songs = if (jelly) listOf(song("j1", "Slow Harbour", 0, 0), song("j2", "Two Lanterns", 2, 1)) else listOf(song("e1", "Slow Harbour", 4, 9), song("e2", "Two Lanterns", 5, 6), song("e3", "Nowhere Else", 3, 1))
            val answer = when {
                ex.requestMethod == "POST" -> { written += "${path.substringAfter("/UserItems/").substringBefore("/")} $sent"; sent }
                "MusicAlbum" in query -> """{"Items":[],"TotalRecordCount":0}"""
                Regex(".*/Items/[^/]+").matches(path) -> songs.first { "\"${path.substringAfterLast("/")}\"" in it }
                else -> """{"Items":[${songs.joinToString(",")}],"TotalRecordCount":${songs.size}}"""
            }.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, answer.size.toLong()); ex.responseBody.use { it.write(answer) }
        }
        home.start()
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        env.store.updateSettings { it.copy(connectors = listOf("emby", "jellyfin"), connectorsInit = true) }
        signIn("emby"); signIn("jellyfin")
    }

    private fun signIn(id: String) = env.tokens.set(id, Tokens("t", userId = "u", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${home.address.port}/${if (id == "emby") "emby" else "jelly"}")))

    @After fun stop() { server.stop(0); home.stop(0); LocalKey.reset() }

    private fun send(method: String, path: String, body: String? = null, type: String = "application/json"): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).header("Origin", base).header("Content-Type", type)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun form(vararg f: Pair<String, String>) = send("POST", "/tools/marks", f.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }, "application/x-www-form-urlencoded")
        .headers().firstValue("Location").orElse("")

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        return Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data } to out.toString("UTF-8")
    }

    private fun ended(path: String): String {
        repeat(200) { send("GET", path).body().let { if ("<progress>" !in it) return it }; Thread.sleep(50) }
        error("still running: $path")
    }

    @Test fun thePageShowsWhatWouldChangeAndWritesItOnlyWhenAsked() {
        assertTrue(send("GET", "/tools").body().contains("href=\"/tools/marks\""))
        val page = send("GET", "/tools/marks").body()
        assertTrue(page, page.contains("name=\"from\" value=\"emby\"") && page.contains("name=\"to\" value=\"jellyfin\"") && page.contains("value=\"keep\" checked") && page.contains("marks_stars_unseen"))
        // Emby cannot be written to; the server chosen on one side leaves the other.
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:9")))
        env.store.updateSettings { it.copy(connectors = it.connectors + "subsonic") }
        fun pair(q: String) = send("GET", "/tools/marks$q").body().let { b -> listOf("from", "to").map { Regex("name=\"$it\" value=\"([a-z]+)\"").find(b)!!.groupValues[1] } }
        assertEquals(listOf("jellyfin", "subsonic"), pair("?to=jellyfin&from=jellyfin"))
        assertEquals(listOf("emby", "jellyfin"), pair("?turn=to&from=jellyfin&to=jellyfin"))
        assertEquals(listOf("subsonic", "jellyfin"), pair("?turn=to&from=subsonic&to=jellyfin"))
        val preview = ended(form("from" to "emby", "to" to "jellyfin", "stars" to "on", "plays" to "on", "existing" to "keep").also { assertTrue(it, it.startsWith("/tools/task/")) })
        assertTrue(preview, preview.contains("Slow Harbour") && preview.contains("Nowhere Else"))
        assertTrue("$written", written.isEmpty())
        val id = Regex("name=\"preview\" value=\"([^\"]+)\"").find(preview)!!.groupValues[1]
        assertTrue(form("action" to "write", "preview" to "other").contains("err="))
        val done = ended(form("action" to "write", "preview" to id))
        assertTrue(done, done.contains("marks_done"))
        assertEquals("$written", setOf("j1"), written.map { it.substringBefore(" ") }.toSet())
        assertEquals(2, written.size)
        // Written once: the same preview does not write again.
        assertTrue(form("action" to "write", "preview" to id).contains("err="))
    }

    @Test fun withOneServerThereIsNothingToCopy() {
        env.tokens.clear("emby")
        assertFalse(send("GET", "/tools").body().contains("href=\"/tools/marks\""))
        assertTrue(send("GET", "/tools/marks").body().contains("marks_need_two"))
    }

    @Test fun throughTheApi() {
        val r = send("POST", "/api/v1/tools/marks", """{"from":"emby","to":"jellyfin"}""")
        assertEquals(r.body(), 200, r.statusCode())
        val said = r.body().replace(Regex("\\s"), "")
        assertTrue(said, said.contains("\"existing\":\"keep\"") && said.contains("\"now\":0,\"then\":4") && !said.contains("\"what\":\"plays\""))
        for (bad in listOf("{}", """{"from":"emby","to":"emby"}""", """{"from":"jellyfin","to":"emby"}""", """{"from":"emby","to":"jellyfin","existing":"lower"}""", """{"from":"emby","to":"jellyfin","stars":false}"""))
            assertEquals(bad, 400, send("POST", "/api/v1/tools/marks", bad).statusCode())
        assertEquals(404, send("POST", "/api/v1/tools/marks/none/write").statusCode())
        assertTrue(written.isEmpty())
        val id = Regex("\"preview\":\"([^\"]+)\"").find(said)!!.groupValues[1]
        val w = send("POST", "/api/v1/tools/marks/$id/write")
        assertEquals(w.body(), 202, w.statusCode())
        repeat(100) { if (written.isEmpty()) Thread.sleep(50) }
        assertTrue("$written", written.single().startsWith("j1 "))
    }

    @Test fun fromTheCommandLine() {
        val (code, said) = cli("marks", "emby", "jellyfin", "--existing", "higher")
        assertEquals(said, 0, code)
        assertTrue(said, said.contains("stars 0 -> 4  Velmora - Slow Harbour") && said.contains("stars 2 -> 5  Velmora - Two Lanterns") && said.contains("Nothing was written"))
        assertTrue("where they are seen: $said", said.contains("its own apps do not show them"))
        assertTrue(written.isEmpty())
        val (done, text) = cli("marks", "emby", "jellyfin", "--plays", "--no-stars", "--write", "--wait")
        assertEquals(text, 0, done)
        assertTrue("$written", written.single().let { it.startsWith("j1 ") && it.contains("9") })
        assertEquals(2, cli("marks", "emby").first)
    }
}
