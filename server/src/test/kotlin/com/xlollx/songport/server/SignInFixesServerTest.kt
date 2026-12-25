package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.providers.DeezerProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SpotifyProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** The sign-in review of 03/12/2026, on the server: Deezer's stateless callback and the password limit. */
class SignInFixesServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: ServerEnv

    @Before fun start() {
        env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        Providers.testDoubles = listOf(DeezerProvider(), SpotifyProvider())
    }

    @After fun stop() {
        Providers.testDoubles = emptyList()
    }

    private fun refused(auth: Auth, params: Map<String, String>): String? =
        try { runBlocking { auth.complete(params) }; null } catch (e: IllegalStateException) { e.message }

    @Test fun aTokenWithoutStateIsTakenOnlyForTheOneDeezerSignInWaiting() {
        val auth = Auth(env)
        // Nothing waits: nothing is stored.
        assertEquals("auth_no_pending", refused(auth, mapOf("access_token" to "ATTACKER")))
        // Another service's sign-in waits: a stateless token is not its answer.
        auth.begin(SpotifyProvider())
        assertEquals("auth_state_mismatch", refused(auth, mapOf("access_token" to "ATTACKER")))
        // Deezer's and another's wait together: which one it answers cannot be told.
        auth.begin(DeezerProvider())
        assertEquals("auth_state_mismatch", refused(auth, mapOf("access_token" to "ATTACKER")))
        assertNull(env.tokens.get("deezer"))
    }

    @Test fun aTokenInTheCallbackAddressIsRefusedAndWrongPasswordsAreLimited() {
        installServerConnectors()
        val web = Web(env, Runner(env), Auth(env), "sekret", "test")
        val server: HttpServer = web.start(0)
        try {
            val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            fun get(path: String, password: String, from: String? = null) = client.send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}$path"))
                    .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:$password".toByteArray()))
                    .apply { from?.let { header("X-Forwarded-For", it) } }.GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            val r = get("/callback?access_token=ATTACKER&expires=0", "sekret")
            assertTrue(r.statusCode() in 300..399)
            assertTrue(r.headers().firstValue("Location").orElse("").contains("err="))
            assertNull(env.tokens.get("deezer"))
            // The fragment goes back in a form posted to this page, never in the address.
            val page = get("/callback", "sekret").body()
            assertTrue(page.contains("f.method = 'post'") && !page.contains("'/callback?'"))
            // Behind a reverse proxy (this test's loopback): the client it names counts, not the proxy.
            repeat(LoginLimit.FREE) { assertEquals(401, get("/", "wrong$it", from = "203.0.113.7").statusCode()) }
            repeat(5) { assertTrue(get("/", "more$it", from = "203.0.113.7").statusCode() in listOf(401, 429)) }
            assertEquals("the guessing client waits, even with the right password", 429, get("/", "sekret", from = "203.0.113.7").statusCode())
            assertEquals("the owner elsewhere is not locked out", 200, get("/", "sekret", from = "198.51.100.2").statusCode())
            // The same stale password again and again (a monitor, an old bookmark) is one guess, never a lock-out.
            repeat(20) { assertEquals(401, get("/", "old-password", from = "192.0.2.50").statusCode()) }
            assertEquals(200, get("/", "sekret", from = "192.0.2.50").statusCode())
        } finally {
            server.stop(0)
        }
    }

    // ------------------------------------------------------------ the form after a sign-in that failed

    /** Trackhop's pages, and a made-up Navidrome that knows one password. */
    private fun withServers(edition: Html.Edition = Html.Edition.SERVER, block: (get: (String) -> String, post: (String, String) -> String, navidrome: String) -> Unit) {
        Providers.testDoubles = emptyList()
        installServerConnectors()
        env = ServerEnv(tmp.newFolder(), Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("subsonic", "jellyfin")) }
        val music = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val ok = "u=anna" in ex.requestURI.rawQuery.orEmpty() && signInWorks
                val body = if (ok) """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""" else """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}"""
                ex.sendResponseHeaders(200, body.length.toLong()); ex.responseBody.use { it.write(body.toByteArray()) }
            }
            start()
        }
        val server = Web(env, Runner(env), Auth(env), "sekret", "test", edition).start(0)
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
        val base = "http://127.0.0.1:${server.address.port}"
        fun ask(path: String) = HttpRequest.newBuilder(URI("$base$path")).header("Authorization", "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray()))
        try {
            block({ client.send(ask(it).GET().build(), HttpResponse.BodyHandlers.ofString()).body() }, { path, form ->
                client.send(ask(path).header("Origin", base).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString())
                    .headers().firstValue("Location").orElse("")
            }, "http://127.0.0.1:${music.address.port}")
        } finally {
            server.stop(0); music.stop(0)
        }
    }

    @Volatile private var signInWorks = false
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    @Test fun aWrongPasswordLeavesTheFormFilledInWithoutTheSecrets() = withServers { get, post, navidrome ->
        val back = post("/connectors/subsonic/connect", "url=${enc(navidrome)}&url2=${enc("https://me:url-pw@music.example.org/?key=url-key")}&user=anna&secret=s3cret-pw&headers=${enc("CF-Access-Client-Secret: header-s3cret")}")
        assertTrue(back, "err=" in back && "&again=" in back)
        for (secret in listOf("s3cret-pw", "header-s3cret", "url-pw", "url-key", "anna", "example.org")) assertTrue("$secret is in the address", secret !in back)
        val page = get(back)
        assertTrue(page, "value=\"$navidrome\"" in page && "value=\"https://music.example.org/\"" in page && "value=\"anna\"" in page)
        assertTrue("which headers to type again", "Extra headers you had: CF-Access-Client-Secret." in page)
        for (secret in listOf("s3cret-pw", "header-s3cret", "url-pw", "url-key")) assertTrue("$secret is on the page", secret !in page)
        // Once: whoever finds the address later (the browser's history) sees an empty form.
        get(back).let { assertTrue("value=\"anna\"" !in it && navidrome !in it) }
    }

    @Test fun whatWasTypedIsKeptForItsOwnServiceAndTenMinutes() {
        val drafts = SignInDrafts()
        val d = SignInDraft("http://nas:4533", user = "anna")
        val code = drafts.put("subsonic", d, now = 0)
        assertEquals(SignInDraft.NONE, drafts.take(code, "jellyfin", now = 1))
        assertEquals(d, drafts.take(code, "subsonic", now = 1))
        assertEquals(SignInDraft.NONE, drafts.take(code, "subsonic", now = 1))
        val late = drafts.put("subsonic", d, now = 0)
        assertEquals(SignInDraft.NONE, drafts.take(late, "subsonic", now = 11 * 60_000))
        assertEquals(SignInDraft.NONE, drafts.take(null, "subsonic"))
        assertEquals("nas:4533/x", SignInDraft.address(" anna:p@ss@nas:4533/x?apiKey=1#k "))
    }

    @Test fun reconnectRemembersWhereAndWho() = withServers { get, post, navidrome ->
        signInWorks = true
        val done = post("/connectors/subsonic/connect", "url=${enc(navidrome)}&url2=${enc("https://music.example.org")}&user=anna&secret=s3cret-pw&headers=${enc("X-Proxy: header-s3cret")}")
        assertTrue(done, "ok=" in done)
        // The password was changed on the server: Reconnect signs out and leads to the form.
        signInWorks = false
        val back = post("/connectors/subsonic/reconnect", "")
        assertNull(env.tokens.get("subsonic"))
        val page = get(back)
        assertTrue(page, "value=\"$navidrome\"" in page && "value=\"https://music.example.org\"" in page && "value=\"anna\"" in page && "Extra headers you had: X-Proxy." in page)
        for (secret in listOf("s3cret-pw", "header-s3cret")) assertTrue(secret !in page && secret !in back)
    }

    @Test fun aPasswordChangedOnTheServerIsSaidInServicesUntilTheNextSignIn() = withServers { get, post, navidrome ->
        val form = "url=${enc(navidrome)}&user=anna&secret=s3cret-pw"
        signInWorks = true
        post("/connectors/subsonic/connect", form)
        assertTrue("""<span class="ok">connected</span> · anna""" in get("/connectors"))
        signInWorks = false
        runBlocking { SessionsKeepAlive.run(env, pause = {}, tell = {}) }
        assertTrue("""<span class="err">Session expired</span> · anna""" in get("/connectors"))
        assertTrue("the service ended the session." in get("/"))
        val again = post("/connectors/subsonic/reconnect", "")
        assertFalse("signed out: its form says it now", "the service ended the session." in get("/"))
        assertTrue("value=\"anna\"" in get(again))
        signInWorks = true
        post("/connectors/subsonic/connect", form)
        assertTrue("""<span class="ok">connected</span> · anna""" in get("/connectors"))
    }

    // ------------------------------------------------------------ a server that does not answer

    private fun closedPort() = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }

    @Test fun inDockerLocalhostIsTheContainerAndThePageSaysSo() {
        val port = closedPort()
        for (edition in Html.Edition.entries) withServers(edition) { get, post, _ ->
            for (typed in listOf("http://localhost:$port", "127.0.0.1:$port", "http://127.0.0.1:$port/music")) {
                val page = get(post("/connectors/subsonic/connect", "url=${enc(typed)}&user=anna&secret=pw"))
                val host = SignInDraft.address(typed).substringAfter("://").substringBefore('/')
                assertTrue("$edition $typed: $page", "No server answers at $host." in page)
                assertEquals("$edition $typed", edition == Html.Edition.SERVER, "In Docker, localhost is" in page)
                assertFalse("the platform's words", "Failed to connect" in page)
            }
            // Jellyfin's code asks the server first: the same words.
            val code = get(post("/connectors/jellyfin/quickconnect", "url=${enc("http://localhost:$port")}"))
            assertTrue(code, "No server answers at localhost:$port." in code)
        }
    }

    @Test fun aNameNobodyHasIsSaidWithTheAddress() = withServers { get, post, navidrome ->
        val page = get(post("/connectors/subsonic/connect", "url=${enc("http://no-such-host.invalid:4533/rest")}&url2=${enc("http://localhost:${closedPort()}")}&user=anna&secret=pw"))
        assertTrue(page, "No server answers at no-such-host.invalid:4533, localhost:" in page)
        assertFalse("only when every address is this machine", "In Docker, localhost is" in page)
        // What the server itself answers stays as it is.
        val refused = get(post("/connectors/subsonic/connect", "url=${enc(navidrome)}&user=anna&secret=wrong"))
        assertTrue(refused, "Wrong username or password" in refused)
        assertFalse("No server answers" in refused)
    }
}
