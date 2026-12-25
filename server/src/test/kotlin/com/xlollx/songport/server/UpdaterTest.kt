package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/**
 * One-click updates of a Docker server (Updater.kt, UpdaterWeb.kt): the call to the updater beside
 * Trackhop against a stand-in for it (taken, refused, busy, not there, too slow), the token that
 * never leaves its file, who sees the button where, and the same through the page, the API and the
 * command line. The compose kit and the guide are checked against each other at the end.
 */
class UpdaterTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var github: HttpServer
    private lateinit var updater: HttpServer
    private lateinit var env: ServerEnv
    private lateinit var data: File
    private val servers = mutableListOf<HttpServer>()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    private class Seen(val method: String, val path: String, val query: String?, val auth: String?, val agent: String?, val body: String)
    private class Reply(val code: Int, val body: String = "", val headers: Map<String, String> = emptyMap(), val delayMs: Long = 0)

    private val seen = CopyOnWriteArrayList<Seen>()
    @Volatile private var reply = Reply(202, """{"message":"update accepted","api_version":"v1"}""")

    // A token as long and as random as the guide's, which no text of Trackhop may ever repeat.
    private val token = "tkn" + "9f3a1c7e5b2d4086a1b3c5d7e9f02468ace13579bdf02468"
    private val url: String get() = "http://127.0.0.1:${updater.address.port}"

    @Before fun start() {
        github = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        github.createContext("/") { ex ->
            val bytes = """[{"tag_name":"server-v0.7.1","draft":false,"prerelease":true,"html_url":"https://github.com/xlollx/Trackhop/releases/tag/server-v0.7.1"}]""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        github.start()
        updater = fake { ex ->
            seen += Seen(ex.requestMethod, ex.requestURI.path, ex.requestURI.rawQuery, ex.requestHeaders.getFirst("Authorization"), ex.requestHeaders.getFirst("User-Agent"), String(ex.requestBody.readAllBytes()))
            val r = reply
            if (r.delayMs > 0) Thread.sleep(r.delayMs)
            r.headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
            val bytes = r.body.toByteArray()
            runCatching {
                ex.sendResponseHeaders(r.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
            }
            ex.close()
        }
        data = tmp.newFolder("data")
        env = ServerEnv(data, Strings(emptyMap()), "http://localhost")
        Updates.configure(env.dataDir, "0.7.0", Html.Edition.SERVER, emptyMap())
        Updates.api = "http://127.0.0.1:${github.address.port}/releases"
        WantedFolderServer.dockerCheck = { true }
    }

    @After fun stop() {
        servers.forEach { it.stop(0) }
        github.stop(0)
        Updates.reset()
        Updater.reset()
        WantedFolderServer.dockerCheck = WantedFolderServer::isDocker
        LocalKey.reset()
    }

    private fun fake(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { s ->
            s.createContext("/", handler)
            s.start()
            servers += s
        }

    private fun newVersionIsOut() = runBlocking { assertTrue(Updates.check()) }

    private fun web(e: ServerEnv = env): String {
        val s = Web(e, Runner(e), Auth(e), null, "0.7.0 (engine 1.6.1)").start(0)
        servers += s
        return "http://127.0.0.1:${s.address.port}"
    }

    private fun page(base: String, path: String = "/settings") = client.send(HttpRequest.newBuilder(URI("$base$path")).build(), HttpResponse.BodyHandlers.ofString())
    private fun form(base: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base/settings")).header("Content-Type", "application/x-www-form-urlencoded").header("Origin", "http://localhost")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun api(base: String, apiToken: String, method: String, path: String, body: String? = null) = client.send(
        HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", "Bearer $apiToken").header("Content-Type", "application/json")
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private fun HttpResponse<String>.json(): JsonObject = Json.parseToJsonElement(body()).jsonObject
    private fun HttpResponse<String>.location(): String = URLDecoder.decode(headers().firstValue("Location").orElse(""), Charsets.UTF_8)

    private fun setUp(address: String = url) = assertNull(Updater.save(address, token))

    // ------------------------------------------------------------------ the address and the token

    @Test fun theAddressIsKeptAsTheUpdaterIs() {
        assertEquals("http://trackhop-updater:8080", Updater.address("trackhop-updater:8080"))
        assertEquals("http://trackhop-updater:8080", Updater.address(" http://trackhop-updater:8080/ "))
        // A compose service may be named with an underscore: it is still an address.
        assertEquals("http://trackhop_updater:8080", Updater.address("http://trackhop_updater:8080"))
        assertEquals("https://watch.example.org/updater", Updater.address("https://watch.example.org/updater/"))
        assertEquals("http://[::1]:8080", Updater.address("[::1]:8080"))
        // The update call pasted whole is the updater's address, and a query is dropped.
        assertEquals("http://trackhop-updater:8080", Updater.address("http://trackhop-updater:8080/v1/update"))
        assertEquals("http://trackhop-updater:8080", Updater.address("http://trackhop-updater:8080/v1/update/?async=true&token=abc#x"))
        assertEquals("http://host:8080/watch", Updater.address("http://host:8080/watch/v1/update"))
        for (bad in listOf("", "   ", "ftp://trackhop-updater", "http://", "http://a b", "http://user:" + "pw@host:8080", "http://abc123@host:8080", "x".repeat(400))) {
            val why = try { Updater.address(bad); null } catch (e: IllegalArgumentException) { e.message }
            assertNotNull("'$bad' should be refused", why)
            assertFalse("the reason repeats what was written: $why", why!!.contains("pw@") || why.contains("abc123"))
        }
        assertEquals(UpdaterTexts.URL_USERINFO, runCatching { Updater.address("http://abc123@host:8080") }.exceptionOrNull()?.message)
    }

    @Test fun theTokenIsKeptInAPrivateFileAndKeptWhenLeftOut() {
        assertFalse(Updater.state().ready)
        // The address alone is not enough, and a token with a space or a line break could not be sent.
        assertEquals(UpdaterTexts.TOKEN_MISSING, Updater.save(url, null))
        assertEquals(UpdaterTexts.TOKEN_BAD, Updater.save(url, "two words"))
        assertEquals(UpdaterTexts.TOKEN_BAD, Updater.save(url, "line\nbreak"))
        assertEquals(UpdaterTexts.TOKEN_LONG, Updater.save(url, "x".repeat(600)))
        assertEquals(UpdaterTexts.URL_EMPTY, Updater.save("", token))
        assertFalse(Updater.state().ready)

        assertNull(Updater.save(url, token))
        val s = Updater.state()
        assertEquals(url, s.url)
        assertTrue(s.tokenSet && s.ready)
        val file = File(data, "kv/updater.json")
        assertTrue(file.isFile)
        assertTrue(file.readText().contains(token))
        runCatching { assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath()))) }

        // The same server at another path (or with https now) keeps the token; another server asks for it again, and nothing changes meanwhile.
        assertNull(Updater.save("$url/behind", ""))
        assertNull(Updater.save(url, null))
        assertTrue(file.readText().contains(token))
        assertEquals(UpdaterTexts.TOKEN_AGAIN, Updater.save("http://other:8080", ""))
        assertEquals(UpdaterTexts.TOKEN_AGAIN, Updater.save(url.substringBeforeLast(':') + ":1", null))
        assertEquals(url, Updater.state().url)
        assertTrue(file.readText().contains(token))
        assertNull(Updater.save("http://other:8080", "second" + "token"))
        assertTrue(file.readText().contains("secondtoken") && !file.readText().contains(token))

        // A restart of Trackhop finds it again; an empty or damaged file is nothing set up.
        Updater.reset()
        assertTrue(Updater.state().ready)
        Updater.clear()
        assertFalse(Updater.state().ready)
        file.writeText("not json at all")
        Updater.reset()
        assertFalse(Updater.state().ready)
        // Before Updates is configured there is nowhere to keep it.
        Updates.reset()
        assertEquals(UpdaterTexts.NOT_HERE, Updater.save(url, token))
        assertEquals(Updater.Kind.NOT_SET_UP, Updater.trigger().kind)
    }

    // ------------------------------------------------------------------ the call to the updater

    @Test fun itAsksTheUpdaterWithTheTokenAndWithoutNamingAnything() {
        setUp()
        val o = Updater.trigger()
        assertEquals(o.message, Updater.Kind.STARTED, o.kind)
        assertEquals(UpdaterTexts.STARTED, o.message)
        val r = seen.single()
        assertEquals("POST", r.method)
        assertEquals("/v1/update", r.path)
        // At once (202) and never for one container or image: the updater updates what it was set up to watch.
        assertEquals("async=true", r.query)
        assertEquals("Bearer $token", r.auth)
        assertEquals("Trackhop", r.agent)
        assertEquals("", r.body)
        assertTrue(Updater.askedAt > 0 && Updater.waiting())
        assertFalse(Updater.waiting(System.currentTimeMillis() + Updater.WAIT_MS + 1000))
        // 200 too: an updater without the asynchronous answer did the update before it answered.
        reply = Reply(200, """{"summary":{"updated":1}}""")
        assertEquals(Updater.Kind.STARTED, Updater.trigger().kind)
    }

    @Test fun anUpdaterBehindAPathIsAskedBehindIt() {
        assertNull(Updater.save("$url/watch/v1/update", token))
        assertEquals(Updater.Kind.STARTED, Updater.trigger().kind)
        assertEquals("/watch/v1/update", seen.single().path)
    }

    @Test fun whatTheUpdaterAnswersIsSaidInPlainWords() {
        setUp()
        fun ask(r: Reply): Updater.Outcome { reply = r; return Updater.trigger() }

        val refused = ask(Reply(401, """{"error":"invalid token"}"""))
        assertEquals(Updater.Kind.REFUSED, refused.kind)
        assertEquals(UpdaterTexts.refused(401), refused.message)
        val forbidden = ask(Reply(403))
        assertEquals(Updater.Kind.REFUSED, forbidden.kind)
        assertTrue(forbidden.message.contains("HTTP 403"))
        // Whatever comes of it, the API never answers 401: that would say the Trackhop token is wrong.
        assertEquals(502, refused.kind.http)

        val missing = ask(Reply(404))
        assertEquals(Updater.Kind.NO_API, missing.kind)
        assertTrue(missing.message.contains("WATCHTOWER_HTTP_API_ENDPOINTS=update") && missing.message.contains("HTTP 404"))
        // Something else answers there (a web server that takes no POST): the same, with its own code.
        assertEquals(Updater.Kind.NO_API, ask(Reply(405)).kind)
        assertTrue(ask(Reply(405)).message.contains("HTTP 405"))

        val busy = ask(Reply(429, """{"error":"busy"}""", mapOf("Retry-After" to "30")))
        assertEquals(Updater.Kind.BUSY, busy.kind)
        assertTrue(busy.message, busy.message.contains("in 30 seconds"))
        assertTrue(ask(Reply(429)).message.contains("in a minute"))
        assertEquals(409, busy.kind.http)

        val failed = ask(Reply(500, """{"error":"docker daemon\u0007 is\n down ${"x".repeat(400)}"}"""))
        assertEquals(Updater.Kind.FAILED, failed.kind)
        assertTrue(failed.message, failed.message.startsWith("The updater answered HTTP 500: docker daemon is down x"))
        assertTrue("cut short, no control characters", failed.message.length < 300 && failed.message.none { it.isISOControl() })
        assertEquals("The updater answered HTTP 503.", ask(Reply(503, "<html>maintenance</html>")).message)

        // None of these counts as asked.
        assertEquals(0, Updater.askedAt)
    }

    @Test fun aRedirectIsNeverFollowedSoTheTokenGoesNowhereElse() {
        setUp()
        val other = fake { ex -> seen += Seen(ex.requestMethod, "other:" + ex.requestURI.path, null, ex.requestHeaders.getFirst("Authorization"), null, ""); ex.sendResponseHeaders(200, -1); ex.close() }
        reply = Reply(307, headers = mapOf("Location" to "http://127.0.0.1:${other.address.port}/steal"))
        val o = Updater.trigger()
        assertEquals(Updater.Kind.FAILED, o.kind)
        assertTrue(o.message, o.message.contains("HTTP 307"))
        assertTrue(seen.none { it.path.startsWith("other:") })
    }

    @Test fun aProxySetForTheJvmIsNotUsedSoTheTokenGoesStraightToTheUpdater() {
        // The JDK never proxies a loopback address, so the stand-in listens on one of the machine's other addresses
        // (no such address, no test: a runner with a loopback only).
        val own = java.net.NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
        Assume.assumeNotNull(own)
        val standIn = HttpServer.create(InetSocketAddress(own, 0), 0).also { s ->
            s.createContext("/") { ex ->
                seen += Seen(ex.requestMethod, ex.requestURI.path, ex.requestURI.rawQuery, ex.requestHeaders.getFirst("Authorization"), null, "")
                ex.sendResponseHeaders(202, -1)
                ex.close()
            }
            s.start()
            servers += s
        }
        val keys = listOf("http.proxyHost", "http.proxyPort", "http.nonProxyHosts")
        val before = keys.associateWith { System.getProperty(it) }
        try {
            // A proxy that would take the call, and the token with it, if it were used: nothing listens on its port.
            System.setProperty("http.proxyHost", "127.0.0.1")
            System.setProperty("http.proxyPort", ServerSocket(0).use { it.localPort }.toString())
            System.setProperty("http.nonProxyHosts", "nothing.invalid")
            setUp("http://${own!!.hostAddress}:${standIn.address.port}")
            val o = Updater.trigger()
            assertEquals(o.message, Updater.Kind.STARTED, o.kind)
            assertEquals("Bearer $token", seen.single().auth)
        } finally {
            before.forEach { (k, v) -> if (v == null) System.clearProperty(k) else System.setProperty(k, v) }
        }
    }

    @Test fun aNobodyThereIsSaidAsSuch() {
        // A port nothing listens on: refused at once.
        val closed = ServerSocket(0).use { it.localPort }
        setUp("http://127.0.0.1:$closed")
        val o = Updater.trigger()
        assertEquals(o.message, Updater.Kind.UNREACHABLE, o.kind)
        assertTrue(o.message, o.message.contains("http://127.0.0.1:$closed") && o.message.contains("same Docker network"))
        assertEquals(502, o.kind.http)
        assertFalse(o.message.contains(token))
        assertEquals(0, Updater.askedAt)
    }

    @Test fun anUpdaterThatDoesNotAnswerInTimeIsATimeout() {
        setUp()
        Updater.answerTimeoutMs = 300
        reply = Reply(202, delayMs = 1500)
        val started = System.currentTimeMillis()
        val o = Updater.trigger()
        assertTrue("waited ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 1400)
        assertEquals(o.message, Updater.Kind.TIMEOUT, o.kind)
        assertEquals(504, o.kind.http)
        assertEquals(0, Updater.askedAt)
    }

    @Test fun anAddressThatCannotBeUsedIsNotSentAnywhere() {
        // A file edited by hand: no address, or a token a header cannot carry.
        File(data, "kv").mkdirs()
        File(data, "kv/updater.json").writeText("""{"url":"$url","token":"bad\u0007token"}""")
        Updater.reset()
        assertEquals(Updater.Kind.FAILED, Updater.trigger().kind)
        File(data, "kv/updater.json").writeText("""{"url":"not a url","token":"$token"}""")
        Updater.reset()
        assertEquals(Updater.Kind.FAILED, Updater.trigger().kind)
        assertTrue(seen.isEmpty())
    }

    // ------------------------------------------------------------------ the Settings page

    @Test fun onDockerTheCardShowsTheCommandsUntilAnUpdaterIsSetUp() {
        newVersionIsOut()
        val base = web()
        val p = page(base).body()
        assertTrue(p, p.contains("0.7.1 is out"))
        assertTrue(p.contains("docker compose pull &amp;&amp; docker compose up -d"))
        assertTrue(p.contains("docker pull ghcr.io/xlollx/trackhop:latest"))
        assertTrue("pinned tags are said", p.contains("trackhop:0.7.0") && p.contains("Change the tag to <code>0.7.1</code>"))
        assertTrue(p.contains("""id="updater"""") && p.contains("Set up one-click update") && p.contains("""href="https://trackhop.org/guide/docker#update-with-one-click""""))
        assertFalse(p.contains("Update now"))
        assertFalse(p.contains("""value="update-now""""))
    }

    @Test fun withAnUpdaterTheButtonIsThereWhenANewVersionIsOutAndTheTokenIsNot() {
        setUp()
        newVersionIsOut()
        val base = web()
        val p = page(base).body()
        assertTrue(p, p.contains("Update now") && p.contains("""name="action" value="update-now""""))
        assertTrue(p.contains("One-click update is set up") && p.contains(""" value="$url""""))
        assertTrue("a confirmation before the restart", p.contains("onsubmit=\"return confirm("))
        // The token is in no page, and its field is a password field that is never filled in.
        assertFalse(p.contains(token))
        assertTrue(p.contains("""id="updater-token" name="token" type="password" autocomplete="new-password" placeholder="saved: leave empty to keep it""""))
        assertFalse(Regex("""name="token"[^>]*value=""").containsMatchIn(p))
        assertTrue(p.contains("""value="updater-remove""""))
        // Not waiting for anything: the page does not refresh itself.
        assertTrue(p.contains("refresh=0;"))
    }

    @Test fun noNewVersionNoButton() {
        setUp()
        val base = web()
        val p = page(base).body()
        assertFalse(p.contains("Update now"))
        assertTrue(p.contains("One-click update is set up"))
    }

    @Test fun notOnDockerNothingOfItIsShown() {
        setUp()
        newVersionIsOut()
        WantedFolderServer.dockerCheck = { false }
        val base = web()
        val p = page(base).body()
        // The commands as ever (a server run by hand), and no updater, no button.
        assertTrue(p.contains("docker pull ghcr.io/xlollx/trackhop:latest"))
        assertFalse(p.contains("Update now") || p.contains("""id="updater"""") || p.contains("Set up one-click update") || p.contains("One-click update is set up"))
        // A saved updater is not used either: the form is refused and nothing is called.
        val r = form(base, "action=update-now")
        assertEquals(303, r.statusCode())
        assertTrue(r.location(), r.location().contains("err=" + UpdaterTexts.NOT_DOCKER))
        assertTrue(seen.isEmpty())
        val save = form(base, "action=updater&url=http%3A%2F%2Fother%3A8080&token=abc")
        assertTrue(save.location(), save.location().contains("err="))
        assertEquals(url, Updater.state().url)
    }

    @Test fun trackhopDesktopHasNoUpdaterAtAll() {
        Updates.configure(env.dataDir, "0.7.0", Html.Edition.DESKTOP, emptyMap())
        Updates.api = "http://127.0.0.1:${github.address.port}/releases"
        setUp()
        newVersionIsOut()
        val s = Web(env, Runner(env), Auth(env), null, "0.7.0 (engine 1.6.1)", Html.Edition.DESKTOP).start(0)
        servers += s
        val p = page("http://127.0.0.1:${s.address.port}").body()
        assertTrue(p.contains("Download 0.7.1"))
        assertFalse(p.contains("Update now") || p.contains("""id="updater"""") || p.contains("docker compose"))
    }

    @Test fun theFormSavesAndRemovesTheUpdater() {
        val base = web()
        val saved = form(base, "action=updater&url=" + java.net.URLEncoder.encode("trackhop-updater:8080", "UTF-8") + "&token=$token")
        assertEquals(303, saved.statusCode())
        assertEquals("/settings?ok=${UpdaterTexts.SAVED}#updates", saved.location())
        assertEquals("http://trackhop-updater:8080", Updater.state().url)
        assertTrue(Updater.state().tokenSet)
        // Left empty, the token stays, for its own address only: another one asks for it again, and nothing changes meanwhile.
        fun moved(token: String) = form(base, "action=updater&url=" + java.net.URLEncoder.encode("http://trackhop-updater:9090", "UTF-8") + "&token=$token")
        assertEquals("/settings?ok=${UpdaterTexts.SAVED}#updates", form(base, "action=updater&url=" + java.net.URLEncoder.encode("http://trackhop-updater:8080", "UTF-8") + "&token=").location())
        assertEquals("/settings?err=${UpdaterTexts.TOKEN_AGAIN}#updates", moved("").location())
        assertEquals("http://trackhop-updater:8080", Updater.state().url)
        assertEquals("/settings?ok=${UpdaterTexts.SAVED}#updates", moved(token).location())
        assertEquals("http://trackhop-updater:9090", Updater.state().url)
        assertTrue(Updater.state().tokenSet)
        // A token in the address is refused, with its reason, and nothing changes.
        val bad = form(base, "action=updater&url=" + java.net.URLEncoder.encode("http://abc123@trackhop-updater:9090", "UTF-8") + "&token=")
        assertEquals("/settings?err=${UpdaterTexts.URL_USERINFO}#updates", bad.location())
        assertEquals("http://trackhop-updater:9090", Updater.state().url)
        assertFalse(bad.location().contains("abc123"))

        val gone = form(base, "action=updater-remove")
        assertEquals("/settings?ok=${UpdaterTexts.REMOVED}#updates", gone.location())
        assertFalse(Updater.state().ready || Updater.state().tokenSet || Updater.state().url.isNotEmpty())
        assertFalse(File(data, "kv/updater.json").readText().contains(token))
    }

    @Test fun updateNowAsksTheUpdaterAndTheCardWaitsForTheRestart() {
        setUp()
        newVersionIsOut()
        val base = web()
        val r = form(base, "action=update-now")
        assertEquals(303, r.statusCode())
        // No notice in the address: reloading the page must not say it again, the card does.
        assertEquals("/settings#updates", r.location())
        val asked = seen.single()
        assertEquals("/v1/update", asked.path)
        assertEquals("Bearer $token", asked.auth)

        val p = page(base).body()
        assertTrue(p, p.contains("Update asked at") && p.contains("Trackhop restarts in a moment"))
        assertFalse("the button is out of the way while it waits", p.contains("""value="update-now""""))
        assertTrue("the page watches for Trackhop to come back", p.contains("refresh=15;"))
        assertFalse(p.contains(token))

        // The log says that it was asked and how it went: no address, no token.
        val line = Log.recent().last { it.contains("[updates]") }
        assertTrue(line, line.contains("update 0.7.0 to 0.7.1: asked the updater: started"))
        assertTrue(Log.recent().none { it.contains(token) || it.contains("127.0.0.1:${updater.address.port}") })

        // Long after, with Trackhop still the old one: told to look at the updater's log.
        assertFalse(Updater.waiting(System.currentTimeMillis() + Updater.WAIT_MS + 1000))
    }

    @Test fun whenTheUpdaterSaysNoThePageSaysWhy() {
        setUp()
        newVersionIsOut()
        val base = web()
        reply = Reply(401)
        val r = form(base, "action=update-now")
        assertEquals("/settings?err=${UpdaterTexts.refused(401)}#updates", r.location())
        val p = page(base, "/settings?err=" + java.net.URLEncoder.encode(UpdaterTexts.refused(401), "UTF-8")).body()
        assertTrue(p, p.contains("The updater refused the token"))
        assertTrue("it can be tried again", p.contains("""value="update-now""""))
        assertTrue(p.contains("refresh=0;"))
        // Unreachable, with the address that was tried.
        val closed = ServerSocket(0).use { it.localPort }
        setUp("http://127.0.0.1:$closed")
        assertTrue(form(base, "action=update-now").location().contains("cannot reach the updater at http://127.0.0.1:$closed"))
    }

    @Test fun onlyTheAdminSeesAndUsesIt() {
        setUp()
        newVersionIsOut()
        val member = ServerEnv(tmp.newFolder("member"), Strings(emptyMap()), "http://localhost", setOf(Permissions.API))
        val base = web(member)
        val p = page(base).body()
        assertFalse(p.contains("Update now") || p.contains("""id="updater"""") || p.contains("is out"))
        for (action in listOf("update-now", "updater-remove", "updater&url=http%3A%2F%2Fevil%3A8080&token=x")) {
            val r = form(base, "action=$action")
            assertEquals(action, 403, r.statusCode())
        }
        assertTrue(seen.isEmpty())
        assertEquals(url, Updater.state().url)
        assertTrue(Updater.state().tokenSet)
    }

    // ------------------------------------------------------------------ the API

    private fun apiBase(e: ServerEnv = env): Pair<String, String> = web(e) to Api.newToken(e)

    @Test fun theApiTellsWhatIsOutAndNeverTheToken() {
        setUp()
        newVersionIsOut()
        val (base, t) = apiBase()
        val r = api(base, t, "GET", "updates")
        assertEquals(r.body(), 200, r.statusCode())
        val j = r.json()
        assertEquals("0.7.0", j["version"]!!.jsonPrimitive.content)
        assertEquals("0.7.1", j["latest"]!!.jsonPrimitive.content)
        assertEquals("true", j["docker"]!!.jsonPrimitive.content)
        assertEquals("true", j["check"]!!.jsonPrimitive.content)
        val u = j["updater"]!!.jsonObject
        assertEquals(url, u["url"]!!.jsonPrimitive.content)
        assertEquals("true", u["tokenSet"]!!.jsonPrimitive.content)
        assertEquals("true", u["ready"]!!.jsonPrimitive.content)
        assertFalse(r.body().contains(token))
        // Nowhere else the token could slip out either: the settings, the configuration, the report, the log, the description.
        for (path in listOf("settings", "config", "diagnostics", "log", "openapi.json", "status")) {
            val a = api(base, t, "GET", path)
            assertFalse("$path: leaks the token", a.body().contains(token))
        }
        assertFalse(page(base).body().contains(token))
        assertFalse(page(base, "/").body().contains(token))
        // The set-up with its sign-ins (the encrypted export) takes the vault, the client secrets and the web sign-ins: not this token.
        val password = "a long enough password"
        val sealed = FullBackupServer.export(env, "test", history = true, password = password.toCharArray()).first.readText()
        assertFalse(sealed.contains(token))
        val opened = com.xlollx.songport.data.EncryptedBackup.unwrap(sealed, password.toCharArray())
        assertFalse(opened.plain.contains(token))
        assertTrue(opened.secrets.vault.values.none { it.toString().contains(token) } && opened.secrets.clientSecrets.values.none { it.contains(token) })
    }

    @Test fun theApiSetsAndRemovesTheUpdater() {
        val (base, t) = apiBase()
        assertEquals("false", api(base, t, "GET", "updates").json()["updater"]!!.jsonObject["ready"]!!.jsonPrimitive.content)
        val put = api(base, t, "PUT", "updates/updater", """{"url":"trackhop-updater:8080","token":"$token"}""")
        assertEquals(put.body(), 200, put.statusCode())
        assertEquals("http://trackhop-updater:8080", put.json()["updater"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals("true", put.json()["updater"]!!.jsonObject["tokenSet"]!!.jsonPrimitive.content)
        assertFalse(put.body().contains(token))
        // A token left out keeps the one saved for that address, and never follows to another; a bad body or address is a 400 and changes nothing.
        assertEquals(200, api(base, t, "PUT", "updates/updater", """{"url":"http://trackhop-updater:8080"}""").statusCode())
        val elsewhere = api(base, t, "PUT", "updates/updater", """{"url":"http://other:8080"}""")
        assertEquals(400, elsewhere.statusCode())
        assertTrue(elsewhere.body().contains(UpdaterTexts.TOKEN_AGAIN))
        assertEquals("http://trackhop-updater:8080", Updater.state().url)
        assertEquals(200, api(base, t, "PUT", "updates/updater", """{"url":"http://other:8080","token":"$token"}""").statusCode())
        assertEquals("http://other:8080", Updater.state().url)
        assertTrue(Updater.state().tokenSet)
        assertEquals(400, api(base, t, "PUT", "updates/updater", """{"url":"ftp://other"}""").statusCode())
        assertEquals(400, api(base, t, "PUT", "updates/updater", "not json").statusCode())
        assertEquals(400, api(base, t, "PUT", "updates/updater", "{}").statusCode())
        assertEquals("http://other:8080", Updater.state().url)

        val del = api(base, t, "DELETE", "updates/updater")
        assertEquals(200, del.statusCode())
        assertEquals("false", del.json()["updater"]!!.jsonObject["tokenSet"]!!.jsonPrimitive.content)
        assertFalse(Updater.state().ready)
        // The wrong method of a call that exists is said; a call that does not exist is unknown.
        assertEquals(405, api(base, t, "DELETE", "updates").statusCode())
        assertEquals(405, api(base, t, "GET", "updates/now").statusCode())
        assertTrue(api(base, t, "GET", "updates/nothing").body().contains("Unknown call"))
    }

    @Test fun theApiAsksTheUpdaterAndMapsWhatComesBack() {
        val (base, t) = apiBase()
        // No updater yet.
        val none = api(base, t, "POST", "updates/now")
        assertEquals(409, none.statusCode())
        assertEquals(UpdaterTexts.NOT_SET_UP, none.json()["error"]!!.jsonPrimitive.content)
        setUp()
        // Taken: 202, even when Trackhop did not know of a newer version (its check may be off or old).
        val ok = api(base, t, "POST", "updates/now")
        assertEquals(ok.body(), 202, ok.statusCode())
        assertEquals("true", ok.json()["requested"]!!.jsonPrimitive.content)
        assertEquals(UpdaterTexts.STARTED, ok.json()["message"]!!.jsonPrimitive.content)
        assertEquals("Bearer $token", seen.single().auth)

        fun now(r: Reply): HttpResponse<String> { reply = r; return api(base, t, "POST", "updates/now") }
        val refused = now(Reply(401))
        assertEquals(502, refused.statusCode())
        assertEquals(UpdaterTexts.refused(401), refused.json()["error"]!!.jsonPrimitive.content)
        assertEquals(502, now(Reply(404)).statusCode())
        assertEquals(409, now(Reply(429, headers = mapOf("Retry-After" to "30"))).statusCode())
        assertEquals(502, now(Reply(500, """{"error":"boom"}""")).statusCode())
        Updater.answerTimeoutMs = 300
        assertEquals(504, now(Reply(202, delayMs = 1500)).statusCode())
        val closed = ServerSocket(0).use { it.localPort }
        setUp("http://127.0.0.1:$closed")
        assertEquals(502, api(base, t, "POST", "updates/now").statusCode())

        // Not Docker: nothing is saved and nothing is asked.
        WantedFolderServer.dockerCheck = { false }
        seen.clear()
        setUp()
        assertEquals(409, api(base, t, "POST", "updates/now").statusCode())
        assertEquals(409, api(base, t, "PUT", "updates/updater", """{"url":"http://x:8080","token":"abc"}""").statusCode())
        assertTrue(seen.isEmpty())
        val info = api(base, t, "GET", "updates").json()
        assertEquals("false", info["docker"]!!.jsonPrimitive.content)
        assertEquals("false", info["updater"]!!.jsonObject["ready"]!!.jsonPrimitive.content)
    }

    @Test fun theApiIsTheAdminsAndNeedsItsToken() {
        setUp()
        val member = ServerEnv(tmp.newFolder("member"), Strings(emptyMap()), "http://localhost", setOf(Permissions.API))
        val (base, t) = apiBase(member)
        for ((m, p, b) in listOf(Triple("GET", "updates", null), Triple("PUT", "updates/updater", """{"url":"http://evil:8080","token":"x"}"""), Triple("DELETE", "updates/updater", null), Triple("POST", "updates/now", null))) {
            val r = api(base, t, m, p, b)
            assertEquals("$m $p: ${r.body()}", 403, r.statusCode())
            assertEquals(UpdaterTexts.ADMIN_ONLY, r.json()["error"]!!.jsonPrimitive.content)
        }
        assertTrue(seen.isEmpty())
        assertEquals(url, Updater.state().url)
        // Without any token: not even that.
        val anon = client.send(HttpRequest.newBuilder(URI("$base/api/v1/updates/now")).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(401, anon.statusCode())
        assertTrue(seen.isEmpty())
    }

    // ------------------------------------------------------------------ the command line

    private fun cli(vararg args: String): Triple<Int, String, String> {
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val code = Cli.run(args.toList(), emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8")) { data }
        return Triple(code, out.toString("UTF-8"), err.toString("UTF-8"))
    }

    @Test fun theCommandLineSaysWhatIsOutAndAsksTheUpdaterWithNow() {
        newVersionIsOut()
        val base = web()
        LocalKey.write(data, base.substringAfterLast(':').toInt())
        val before = cli("update")
        assertEquals(before.toString(), 0, before.first)
        assertTrue(before.second, before.second.contains("Trackhop 0.7.0") && before.second.contains("0.7.1 is out") && before.second.contains("No updater is set up"))
        val noUpdater = cli("update", "--now")
        assertEquals(1, noUpdater.first)
        assertTrue(noUpdater.toString(), noUpdater.third.contains("No updater is set up"))

        setUp()
        assertTrue(cli("update").second.contains("trackhop update --now"))
        val json = cli("--json", "update")
        assertEquals("0.7.1", Json.parseToJsonElement(json.second).jsonObject["latest"]!!.jsonPrimitive.content)
        assertFalse(json.second.contains(token))
        assertTrue("nothing asked yet", seen.isEmpty())

        val now = cli("update", "--now")
        assertEquals(now.toString(), 0, now.first)
        assertTrue(now.second, now.second.contains("The updater took it"))
        assertEquals("Bearer $token", seen.single().auth)
        // A refusal is an error with its reason; a stray word is a mistake in the command.
        reply = Reply(401)
        val refused = cli("update", "--now")
        assertEquals(1, refused.first)
        assertTrue(refused.third.contains("refused the token"))
        assertEquals(2, cli("update", "please").first)
        assertTrue(Cli.COMMANDS.any { it.name == "update" })
        assertTrue("--now" in Cli.OPTIONS)
    }

    // ------------------------------------------------------------------ the compose kit and the guide

    private fun repoFile(path: String): File? = listOf(File("../$path"), File(path)).firstOrNull { it.isFile }

    /** The text of one service of a compose file: from its name to the next service or top-level key. */
    private fun service(compose: String, name: String): String {
        val lines = compose.lines()
        val from = lines.indexOfFirst { it.trimEnd() == "  $name:" }
        assertTrue("no service $name", from >= 0)
        val rest = lines.drop(from + 1)
        val len = rest.indexOfFirst { it.isNotBlank() && !it.startsWith("    ") && !it.startsWith("#") }.let { if (it < 0) rest.size else it }
        return rest.take(len).joinToString("\n")
    }

    @Test fun theComposeKitUpdatesOnlyTrackhopAndKeepsTheSocketAndTheTokenOutOfTrackhop() {
        val compose = repoFile("packaging/autoupdate/docker-compose.yml")?.readText()?.replace("\r\n", "\n") ?: return
        val trackhop = service(compose, "trackhop")
        val updater = service(compose, "trackhop-updater")
        // The Docker socket goes to the updater only: never into Trackhop's container.
        assertTrue(updater.contains("/var/run/docker.sock"))
        assertFalse(trackhop.contains("docker.sock"))
        assertFalse(compose.lines().filter { !it.trimStart().startsWith("#") }.any { it.contains("docker.sock") && !updater.contains(it) })
        // Off unless asked for: the profile.
        assertTrue(updater.contains("""profiles: ["autoupdate"]"""))
        assertFalse(trackhop.contains("profiles:"))
        // Only what carries the label is updated, and only this project's.
        assertTrue(updater.contains("WATCHTOWER_LABEL_ENABLE: \"true\""))
        assertTrue(updater.contains("WATCHTOWER_SCOPE: trackhop"))
        assertTrue(trackhop.contains("com.centurylinklabs.watchtower.enable: \"true\""))
        assertTrue(trackhop.contains("com.centurylinklabs.watchtower.scope: trackhop"))
        assertTrue(updater.contains("WATCHTOWER_CLEANUP: \"true\""))
        assertTrue(updater.contains("WATCHTOWER_SCHEDULE:") && updater.contains("TRACKHOP_UPDATE_SCHEDULE"))
        // The update call is on, and its token comes from a secret file: never from the YAML.
        assertTrue(updater.contains("WATCHTOWER_HTTP_API_ENDPOINTS: update"))
        // The schedule stays on beside the API (unless the user turns it off: TRACKHOP_UPDATE_AUTOMATIC).
        assertTrue(updater.contains("WATCHTOWER_HTTP_API_PERIODIC_POLLS: \"\${TRACKHOP_UPDATE_AUTOMATIC:-true}\""))
        assertTrue(updater.contains("WATCHTOWER_HTTP_API_TOKEN: /run/secrets/updater-token"))
        assertTrue(compose.contains("file: ./secrets/updater-token"))
        // Not published on the host: reached by its name inside the compose network.
        assertFalse(updater.contains("ports:"))
        // Pinned, by version and by digest: and the guide shows the same image.
        val image = Regex("""image: (ghcr\.io/nicholas-fedor/watchtower:\d+\.\d+\.\d+@sha256:[0-9a-f]{64})""").find(updater)?.groupValues?.get(1)
        assertNotNull("the updater is pinned by version and by digest", image)
        val guide = repoFile("docs/guide/docker.md")?.readText()?.replace("\r\n", "\n")
        if (guide != null) assertTrue("the guide does not show the kit's updater image", guide.contains(image!!))
        // No secret in any file of the kit.
        val kit = File(repoFile("packaging/autoupdate/docker-compose.yml")!!.parentFile.path)
        for (f in kit.walkTopDown().filter { it.isFile && it.name != ".gitkeep" }) {
            assertFalse("${f.name} holds a long random value", Regex("""\b[0-9a-f]{40,}\b""").findAll(f.readText()).any { !it.value.startsWith(image!!.substringAfter("sha256:")) })
        }
        val ignore = File(kit, ".gitignore").readText()
        assertTrue(ignore.contains("secrets/*") && ignore.contains(".env"))
    }

    @Test fun theGuideShowsTheSameUpdaterAsTheKitAndKeepsTheSocketAwayFromTrackhop() {
        val compose = repoFile("packaging/autoupdate/docker-compose.yml")?.readText()?.replace("\r\n", "\n") ?: return
        val guide = repoFile("docs/guide/docker.md")?.readText()?.replace("\r\n", "\n") ?: return
        assertTrue("the guide has no Update section", guide.contains("\n## Update\n"))
        for (anchor in listOf("### Update by hand", "### Update automatically", "### Update with one click", "### If your system updates apps itself", "### Stay on a version")) {
            assertTrue("the guide lacks $anchor", guide.contains("\n$anchor\n"))
        }
        val part = guide.substringAfter("\n### Update automatically\n").substringBefore("\n### Update with one click\n")
        val blocks = Regex("""```(\w+)\n(.*?)```""", RegexOption.DOT_MATCHES_ALL).findAll(part).map { it.groupValues[1] to it.groupValues[2] }.toList()
        // The compose file of the guide: in a list item, so indented by three spaces.
        val yaml = blocks.first { it.first == "yaml" }.second.lines().joinToString("\n") { it.removePrefix("   ") }
        val run = blocks.first { it.first == "sh" && "docker network create" in it.second }.second
        val guideUpdater = service(yaml, "trackhop-updater")
        val kitUpdater = service(compose, "trackhop-updater")
        fun names(t: String) = Regex("""WATCHTOWER_[A-Z_]+""").findAll(t).map { it.value }.toSet()
        assertEquals("the guide's updater and the kit's do not take the same settings", names(kitUpdater), names(guideUpdater))
        assertEquals("docker run and Compose do not take the same settings", names(kitUpdater), names(run))
        fun image(t: String) = Regex("""ghcr\.io/nicholas-fedor/watchtower:\S+""").find(t)?.value
        assertNotNull(image(kitUpdater))
        assertEquals(image(kitUpdater), image(guideUpdater))
        assertEquals(image(kitUpdater), image(run))
        // Off unless asked for, the socket only to the updater, the labels on Trackhop, the same default time.
        assertTrue(guideUpdater.contains("""profiles: ["autoupdate"]"""))
        assertTrue(guideUpdater.contains("/var/run/docker.sock") && guideUpdater.contains("create_host_path: false"))
        val guideTrackhop = service(yaml, "trackhop")
        assertFalse(guideTrackhop.contains("docker.sock"))
        for (label in listOf("com.centurylinklabs.watchtower.enable", "com.centurylinklabs.watchtower.scope")) {
            assertTrue(guideTrackhop.contains(label))
            assertTrue(run.contains("--label $label="))
        }
        assertTrue(guideUpdater.contains("WATCHTOWER_SCOPE: trackhop") && run.contains("WATCHTOWER_SCOPE=trackhop"))
        val schedule = Regex("""WATCHTOWER_SCHEDULE: "([^"]+)"""").find(guideUpdater)?.groupValues?.get(1)
        assertNotNull(schedule)
        assertTrue(compose.contains(schedule!!) && run.contains(schedule))
        // docker run: the first command is Trackhop's, the second the updater's, and only that one has the socket.
        val commands = run.split(Regex("""(?m)^docker run """)).drop(1)
        assertEquals(2, commands.size)
        assertFalse(commands[0].contains("docker.sock"))
        assertTrue(commands[1].contains("--name trackhop-updater") && commands[1].contains("docker.sock"))
        // The updater is reached by its name and its port in the address the guide gives to Settings.
        assertTrue(part.contains("--name trackhop-updater") && guide.contains("http://trackhop-updater:8080"))
    }

    @Test fun theGuideNamesTheTextsTheServerSays() {
        val guide = repoFile("docs/guide/docker.md")?.readText()?.replace("\r\n", "\n") ?: return
        val one = guide.substringAfter("\n### Update with one click\n").substringBefore("\n### If your system updates apps itself\n")
        // The page, the card and the guide agree on the names of what is pressed and where.
        assertTrue(one.contains(UpdaterTexts.UPDATE_NOW) && one.contains(UpdaterTexts.SUMMARY_NEW))
        assertTrue(one.contains("trackhop update --now") && one.contains("POST /api/v1/updates/now"))
        // The sections the server's links (#update, #update-automatically, #update-with-one-click) go to.
        for (title in listOf("## Update", "### Update automatically", "### Update with one click")) assertTrue("no $title in the guide", guide.contains("\n$title\n"))
        // The troubleshooting table of the guide says what the server says.
        for (said in listOf("cannot reach the updater", "refused the token (HTTP 401)", "has no update call at this address (HTTP 404)", "did not answer in time", "busy with another update")) {
            assertTrue("the guide does not say '$said'", one.contains(said))
        }
        assertTrue(UpdaterTexts.refused(401).contains("refused the token (HTTP 401)"))
        assertTrue(UpdaterTexts.noApi(404).contains("has no update call at this address (HTTP 404)"))
        assertTrue(UpdaterTexts.TIMEOUT.contains("did not answer in time"))
        assertTrue(UpdaterTexts.busy(30).contains("busy with another update"))
        assertTrue(UpdaterTexts.unreachable("http://x:1").contains("cannot reach the updater"))
    }
}
