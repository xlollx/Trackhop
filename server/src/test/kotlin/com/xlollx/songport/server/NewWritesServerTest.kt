package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.providers.IBroadcastProvider
import com.xlollx.songport.providers.NewWrites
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
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** Writing never tried on a real account ([NewWrites], iBroadcast's likes and stars): off until turned on, on its page, through the API and from the command line. */
class NewWritesServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var data: File
    private lateinit var env: ServerEnv
    private val base get() = "http://127.0.0.1:${server.address.port}"
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val ib = IBroadcastProvider()

    @Before fun start() {
        installServerConnectors()
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1")
        server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0)
        LocalKey.write(data, server.address.port)
        env.store.updateSettings { it.copy(connectors = listOf("ibroadcast", "subsonic"), connectorsInit = true) }
        env.tokens.set("ibroadcast", Tokens(accessToken = "t", refreshToken = "r", expiresAt = Long.MAX_VALUE, userName = "me"))
        env.tokens.set("subsonic", Tokens(accessToken = "pw", userName = "me", extra = mapOf("url" to "http://127.0.0.1:9")))
    }

    @After fun stop() { server.stop(0); LocalKey.reset() }

    private fun send(method: String, path: String, body: String? = null, type: String = "application/json"): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI(base + path)).header("Authorization", auth).header("Origin", base).header("Content-Type", type)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        return Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(out, true, "UTF-8")) { data } to out.toString("UTF-8")
    }

    @Test fun theServicesPageSaysWhatItMeansAndTurnsItOnAndOff() {
        val page = send("GET", "/connectors/ibroadcast").body()
        assertTrue(page, page.contains("new_writes_note") && page.contains("new_writes_turn_on") && page.contains("""action="/connectors/ibroadcast/newwrites""""))
        assertFalse(NewWrites.allowed(env, ib))
        assertEquals(303, send("POST", "/connectors/ibroadcast/newwrites", "on=1", "application/x-www-form-urlencoded").statusCode())
        assertTrue(NewWrites.allowed(env, ib))
        assertTrue(send("GET", "/connectors/ibroadcast").body().contains("new_writes_turn_off"))
        send("POST", "/connectors/ibroadcast/newwrites", "on=0", "application/x-www-form-urlencoded")
        assertFalse(NewWrites.allowed(env, ib))
        // A service with nothing new has neither the card nor the action, and a GET changes nothing.
        assertFalse(send("GET", "/connectors/subsonic").body().contains("new_writes_note"))
        assertEquals(404, send("POST", "/connectors/subsonic/newwrites", "on=1", "application/x-www-form-urlencoded").statusCode())
        assertEquals(405, send("GET", "/connectors/ibroadcast/newwrites").statusCode())
    }

    @Test fun throughTheApi() {
        assertTrue(send("GET", "/api/v1/services/ibroadcast").body().replace(" ", "").contains(""""newWrites":false"""))
        val on = send("PUT", "/api/v1/services/ibroadcast/new-writes", """{"on": true}""")
        assertEquals(on.body(), 200, on.statusCode())
        assertTrue(on.body().replace(" ", "").contains(""""newWrites":true"""))
        assertTrue(NewWrites.allowed(env, ib))
        assertEquals(400, send("PUT", "/api/v1/services/ibroadcast/new-writes", "{}").statusCode())
        assertEquals(400, send("PUT", "/api/v1/services/subsonic/new-writes", """{"on": true}""").statusCode())
        assertFalse(send("GET", "/api/v1/services/subsonic").body().contains("newWrites"))
    }

    @Test fun fromTheCommandLine() {
        assertTrue(cli("new-writes", "ibroadcast").second.contains(": off"))
        val on = cli("new-writes", "ibroadcast", "on")
        assertEquals(on.second, 0, on.first)
        assertTrue(on.second.contains(": on") && NewWrites.allowed(env, ib))
        assertTrue(cli("new-writes", "ibroadcast", "off").second.contains(": off"))
        assertFalse(NewWrites.allowed(env, ib))
        assertTrue(cli("new-writes", "subsonic").second.contains("nothing in writing"))
        assertEquals(2, cli("new-writes", "ibroadcast", "maybe").first)
    }
}
