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
class HomeScopeShots {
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
        env = ServerEnv(data, Strings.load(null), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), null, "test", Html.Edition.DESKTOP).start(0, loopbackOnly = true)
        LocalKey.write(data, server.address.port)
        env.store.updateSettings { it.copy(connectors = listOf("emby", "jellyfin", "ibroadcast"), connectorsInit = true) }
        env.tokens.set("ibroadcast", Tokens(accessToken = "t", refreshToken = "r", expiresAt = Long.MAX_VALUE, userName = "me"))
        Auth.appRedirect = "songport://callback"
        signIn("emby"); signIn("jellyfin")
    }

    private fun signIn(id: String) = env.tokens.set(id, Tokens("t", userId = "u", userName = "me", extra = mapOf("url" to "http://127.0.0.1:${home.address.port}/${if (id == "emby") "emby" else "jelly"}")))

    @After fun stop() { server.stop(0); home.stop(0); LocalKey.reset(); Auth.appRedirect = null }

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

    @Test fun pictures() {
        val p = ProcessBuilder("timeout", "240", "python3", "/tmp/claude-0/s/365203347872/scratchpad/hs260/shots.py", base, LocalOwner.openUrl(base), LocalOwner.openUrl(base)).redirectErrorStream(true).redirectOutput(File("/tmp/claude-0/s/365203347872/scratchpad/hs260/shots.log")).start()
        p.waitFor()
        Auth.appRedirect = null
        ProcessBuilder("timeout", "240", "python3", "/tmp/claude-0/s/365203347872/scratchpad/hs260/shots.py", base, LocalOwner.openUrl(base), LocalOwner.openUrl(base), "wide").redirectErrorStream(true).redirectOutput(File("/tmp/claude-0/s/365203347872/scratchpad/hs260/shots2.log")).start().waitFor()
    }
}
