package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ytmbridge.AmazonClient
import com.xlollx.songport.ytmbridge.BridgeNet
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue

/**
 * Amazon Music on Desktop and Docker: when its hidden page is opened, what is shown to Amazon there and
 * only there, what the user is told before, and that a refusal is not tried again. The browser is a
 * pretend one that speaks the protocol; the client and the script are the app's, tested in :bridge.
 */
class AmazonWebServerTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Bytes from one side to the other, whichever threads write them. */
    private class Wire {
        private val q = LinkedBlockingQueue<ByteArray>()
        val out = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) { if (len > 0) q.add(b.copyOfRange(off, off + len)) }
            override fun close() { q.add(ByteArray(0)) }
        }
        val input = object : InputStream() {
            private var now = ByteArray(0); private var at = 0
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at >= now.size) { now = q.take(); at = 0; if (now.isEmpty()) { q.add(now); return -1 } }
                val n = minOf(len, now.size - at)
                now.copyInto(b, off, at, at + n); at += n
                return n
            }
        }
    }

    private val chrome = mapOf(
        "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36",
        "sec-ch-ua" to "\"Chromium\";v=\"158\", \"Not)A;Brand\";v=\"24\"", "sec-ch-ua-mobile" to "?0", "sec-ch-ua-platform" to "\"Linux\"", "Accept-Language" to "it-IT,it;q=0.9",
    )
    private val said = JsonPrimitive("""{"csrf-token":"page-csrf","csrf-rnd":"1","csrf-ts":"2","x-api-key":"k"}""")

    private inner class Pretend(override val linux: Boolean) : BrowserPlace {
        val commands: MutableList<JsonObject> = Collections.synchronizedList(ArrayList())
        @Volatile var opened = 0
        @Volatile var running = 0
        var jar = listOf(
            BrowserCookie("at-acbit", "Atza|" + "x".repeat(40), ".amazon.it"), BrowserCookie("session-id", "262-1", ".amazon.it"),
            BrowserCookie("shop-only", "1", "www.amazon.it"), BrowserCookie("other", "1", ".example.com"),
        )
        /** Where the player's address ends, and what its page says there. */
        var page: (String) -> Pair<String, List<String>> = { it to listOf("""["headers",$said,${JsonPrimitive(chrome["User-Agent"])},"music.amazon.it"]""") }
        /** What the page's own call gets; null: no page to call from. */
        var answer: String? = null
        override val name = "pretend"
        override val shown = false
        override fun version() = "158"
        override fun window(profile: String, start: WindowStart): PlainWindow {
            asks(start.url)
            return object : PlainWindow { override var open = true; override fun close() { open = false } }
        }
        override fun read(profile: String) = session()
        override fun driven(profile: String, start: WindowStart): BrowserSession { opened++; return session() }
        override fun forget(profile: String) { assertEquals("a profile goes only once its browser is closed", 0, running) }
        override fun startPage(next: String?) = StartPage(next).also { it.listenHere() }

        /** The browser asks for Trackhop's own first page. */
        private fun asks(url: String) = Socket("127.0.0.1", URI(url).port).use { s ->
            s.getOutputStream().write(("GET ${URI(url).path} HTTP/1.1\r\n" + chrome.entries.joinToString("") { "${it.key}: ${it.value}\r\n" } + "\r\n").toByteArray())
            s.getInputStream().readBytes()
        }

        private fun session(): BrowserSession {
            val there = Wire(); val back = Wire()
            running++
            fun send(o: JsonObject) { back.out.write(o.toString().toByteArray() + 0) }
            fun event(method: String, vararg p: Pair<String, Any?>) = send(jsonOf("method" to method, "params" to jsonOf(*p), "sessionId" to "s"))
            Thread({
                val m = java.io.ByteArrayOutputStream()
                while (true) {
                    val c = there.input.read()
                    if (c < 0) break
                    if (c != 0) { m.write(c); continue }
                    val o = Json.parseToJsonElement(m.toString(Charsets.UTF_8)).jsonObject; m.reset()
                    commands += o
                    val p = o.obj("params")!!
                    val result = when (o.text("method")) {
                        "Target.getTargets" -> jsonOf("targetInfos" to JsonArray(listOf(jsonOf("type" to "page", "targetId" to "t"))))
                        "Target.attachToTarget" -> jsonOf("sessionId" to "s")
                        "Browser.getVersion" -> jsonOf("product" to "Chrome/158.0.8127.88")
                        "Storage.getCookies" -> jsonOf("cookies" to JsonArray(jar.map { it.toJson() }))
                        "Page.navigate" -> p.text("url")!!.let { url ->
                            if (url.startsWith("http://127.0.0.1")) asks(url) else page(url).let { (at, words) ->
                                event("Page.frameNavigated", "frame" to jsonOf("url" to at))
                                words.forEach { w -> event("Runtime.bindingCalled", "name" to "trackhopAmazon", "payload" to w) }
                            }
                            jsonOf("frameId" to "f")
                        }
                        "Runtime.evaluate" -> {
                            val id = Regex("__amzCall\\(\"(q\\d+)\"").find(p.text("expression")!!)?.groupValues?.get(1)
                            answer?.let { event("Runtime.bindingCalled", "name" to "trackhopAmazon", "payload" to JsonArray(listOf(JsonPrimitive("result"), JsonPrimitive(id), JsonPrimitive(200), JsonPrimitive(it))).toString()) }
                            jsonOf("result" to jsonOf("value" to (answer != null)))
                        }
                        else -> Cdp.EMPTY
                    }
                    send(jsonOf("id" to o["id"], "result" to result))
                }
            }, "pretend-browser").apply { isDaemon = true }.start()
            return BrowserSession(Cdp.pipe(back.input, there.out)) { running-- }
        }
        fun sent(method: String) = synchronized(commands) { commands.filter { it.text("method") == method } }.map { it.obj("params")!! }
    }

    private val asked: MutableList<Request> = Collections.synchronizedList(ArrayList())
    private var marketplace = "APJ6JRA9NG5V4"
    /** Amazon takes the library's calls from Trackhop. */
    private var accepts = true
    private val library = """{"data":{"user":{"playlists":{"edges":[{"node":{"id":"pl-1","title":"Mine","trackCount":2}}],"pageInfo":{"hasNextPage":false}}}}}"""
    private val p = AmazonWebServerProvider()
    private val servers = ArrayList<HttpServer>()

    private fun env() = ServerEnv(tmp.newFolder(), Strings.load(null), "http://localhost:8080")

    @Before fun start() {
        BridgeNet.interceptor = Interceptor { chain ->
            val r = chain.request(); asked += r
            val (code, body) = when {
                r.url.host.startsWith("music.amazon.") -> 200 to """<script>amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1","customerName":"Someone","marketplaceId":"$marketplace","deviceId":"137","deviceType":"A16","csrf":{"token":"t=","ts":1700000000,"rnd":"42"}};</script>"""
                !accepts -> 403 to """{"message":"made-up refusal"}"""
                else -> 200 to library
            }
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("made-up").body(body.toResponseBody("application/json".toMediaType())).build()
        }
        AmazonClient.forgetConfig()
        installServerConnectors()
    }
    @After fun stop() { BridgeNet.interceptor = null; BrowserEngine.place = null; BrowserEngine.missing = null; AmazonWebServerProvider.CAPTURE_S = 75; servers.forEach { it.stop(0) } }

    private fun ended(env: ServerEnv, start: EngineSessions.SignIn): String? {
        val end = System.currentTimeMillis() + 20_000
        while (start.running) { assertTrue("the sign-in ends", System.currentTimeMillis() < end); Thread.sleep(20) }
        assertEquals("nothing of a sign-in stays open", 0, (BrowserEngine.place as Pretend).running)
        return EngineSessions.takeEnded(env, p.id)!!.message
    }
    private fun signIn(env: ServerEnv, store: String? = "music.amazon.it"): String? =
        ended(env, EngineSessions.start(env, p, WindowStart(""), p.site(env, store))!!.also { it.finish(true) })
    private fun signedIn(env: ServerEnv) = assertNull(signIn(env))
    private fun fails(call: suspend () -> Unit): String = try { runBlocking { call() }; throw AssertionError("it worked") } catch (e: ProviderException) { e.message.orEmpty() }

    @Test fun thePlayersPageIsKnownByNameNotByAnyCountrysDomain() {
        val asks = AmazonPage.script(false, "music.amazon.it").lines().single { "location.host" in it && "return" in it }
        assertTrue(asks, "\"music.amazon.it\"" in asks && "\"music.amazon.co.uk\"" in asks && asks.endsWith("].indexOf(location.host) < 0) return;"))
        assertFalse(asks, "a-z" in asks)
    }

    @Test fun `a sign-in is kept once the player started and the library answered, and nothing about the browser is touched where Amazon supports it`() {
        val env = env()
        val b = Pretend(linux = false).also { BrowserEngine.place = it }
        signedIn(env)
        assertEquals("Someone", p.accountName(env))
        assertEquals(listOf("Mine"), runBlocking { p.playlists(env) }.map { it.name }.filter { it == "Mine" })
        val kept = env.tokens.get(p.id)!!
        assertEquals("what the player's site is sent, and nothing of the shop or of others", "at-acbit=Atza|${"x".repeat(40)}; session-id=262-1", kept.accessToken)
        assertEquals(chrome["User-Agent"], kept.extra[BrowserIdentity.UA])
        assertEquals("the sign-in opens on Amazon's own form for that store", "https://music.amazon.it/forceSignIn?useHorizonte=true", p.site(env, "music.amazon.it").loginUrl)
        val script = b.sent("Page.addScriptToEvaluateOnNewDocument").single().text("source")!!
        assertFalse("Win32" in script || "MediaSource" in script)
        assertTrue(b.sent("Emulation.setUserAgentOverride").isEmpty())
        assertEquals(1, b.opened)
        assertTrue(asked.isNotEmpty() && asked.all { it.header("User-Agent") == chrome["User-Agent"] && it.header("sec-ch-ua-platform") == "\"Linux\"" })
        // The session is written once, where sessions are.
        assertFalse(env.dataDir.walk().filter { it.isFile && it.name != "tokens.json" }.any { "Atza" in it.readText() || "page-csrf" in it.readText() })
        assertNull("no notice where there is nothing to say", AmazonNotice.accepted(env))
        p.disconnect(env)
        assertFalse(p.isConnected(env))
    }

    @Test fun `on Linux nothing is opened before the user has read the notice, and Windows is shown in that page alone`() {
        val env = env()
        val b = Pretend(linux = true).also { BrowserEngine.place = it }
        assertTrue(AmazonNotice.asks(env, p))
        assertFalse(EngineSessions.offersSignIn(env, p))
        // An account brought by a backup from another server: this one asks again.
        env.tokens.set(p.id, Tokens(accessToken = "at-acbit=Atza|${"x".repeat(40)}", extra = mapOf("amazon.domain" to "music.amazon.it")))
        assertEquals(env.text("amazon_linux_ask", p.displayName), fails { p.playlists(env) })
        assertEquals(0, b.opened + asked.size)

        AmazonNotice.accept(env)
        assertTrue(EngineSessions.offersSignIn(env, p))
        signedIn(env)
        val windows = b.sent("Emulation.setUserAgentOverride").single()
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36"
        assertEquals("the browser's own version, on another system", ua, windows.text("userAgent"))
        val more = windows.obj("userAgentMetadata")!!
        assertEquals("Windows", more.text("platform"))
        assertEquals("""[{"brand":"Chromium","version":"158.0.8127.88"},{"brand":"Not)A;Brand","version":"24.0.0.0"}]""", more["fullVersionList"].toString())
        assertTrue("Win32" in b.sent("Page.addScriptToEvaluateOnNewDocument").single().text("source")!!)
        assertEquals("only in the player's page", listOf("s"), b.commands.filter { it.text("method") == "Emulation.setUserAgentOverride" }.map { it.text("sessionId") })
        assertTrue("the calls that follow say what the page said", asked.isNotEmpty() && asked.all { it.header("User-Agent") == ua && it.header("sec-ch-ua-platform") == "\"Windows\"" && it.header("sec-ch-ua") == chrome["sec-ch-ua"] })
        assertEquals("what is kept is the browser as it is", chrome["User-Agent"], env.tokens.get(p.id)!!.extra[BrowserIdentity.UA])

        // The answer stays here: not in a backup, not in a report.
        val day = AmazonNotice.accepted(env)!!
        assertEquals(java.time.LocalDate.now().toString(), day)
        assertFalse("amazon_notice" in ConfigBackup.export(env, "test", history = true))
        val report = Diagnostics.report(env, "Trackhop Desktop", "test", 0, names = true)
        assertFalse(report, "notice" in report || "Atza" in report || "page-csrf" in report)
        // Another text is another question.
        env.keyValues("amazon_notice")["version"] = "0"
        assertTrue(AmazonNotice.asks(env, p))
        assertEquals(env.text("amazon_linux_ask", p.displayName), fails { p.playlists(env) })
    }

    @Test fun `what Amazon refuses is said, and not tried again until a new sign-in`() {
        for ((page, why) in listOf<Pair<(String) -> Pair<String, List<String>>, String>>(
            { _: String -> "https://www.amazon.it/ap/signin?openid=1" to emptyList<String>() } to "signed_out",
            { _: String -> "https://www.amazon.it/errors/validateCaptcha?a=1" to emptyList<String>() } to "person",
            { at: String -> at to listOf("""["page","Update Chrome to go on"]""") } to "refused",
        )) {
            val env = env()
            val b = Pretend(linux = false).also { BrowserEngine.place = it }
            accepts = true
            signedIn(env)
            accepts = false
            AmazonWebServerProvider.CAPTURE_S = 2
            b.page = page
            b.opened = 0
            val message = env.text("amazon_stopped_$why")
            assertEquals(why, "Amazon Music: $message", fails { p.playlists(env) })
            assertEquals(why, message, p.stopped(env))
            val calls = asked.size
            assertEquals(why, "Amazon Music: $message", fails { p.playlists(env) })
            assertEquals(why, KeepAlive.State.EXPIRED, runBlocking { p.keepAlive(env) }.state)
            assertEquals("$why: one page, and then nothing", 1, b.opened)
            assertEquals("$why: no call either", calls, asked.size)
            assertEquals(0, b.running)
            // A new sign-in starts over.
            accepts = true
            b.page = Pretend(linux = false).page
            AmazonWebServerProvider.CAPTURE_S = 75
            signedIn(env)
            assertNull(p.stopped(env))
            p.disconnect(env)
        }
    }

    @Test fun `a page that shows nothing is not opened again at every call`() {
        val env = env()
        val b = Pretend(linux = false).also { BrowserEngine.place = it }
        signedIn(env)
        accepts = false; b.page = { it to emptyList() }; b.opened = 0
        AmazonWebServerProvider.CAPTURE_S = 1
        repeat(3) { fails { p.playlists(env) }.let { m -> assertTrue(m, m.startsWith("Amazon Music") && "did not hand over" in m && "Capture traffic" !in m) } }
        assertEquals(1, b.opened)
        assertNull("nothing says the session is over", p.stopped(env))
        assertEquals(KeepAlive.State.FAILED, runBlocking { p.keepAlive(env) }.state)
        // A page that runs and is refused all the same is a no.
        val again = env()
        accepts = true; b.page = Pretend(linux = false).page; AmazonWebServerProvider.CAPTURE_S = 75
        signedIn(again)
        accepts = false; b.answer = """{"errors":[{"message":"made-up","extensions":{"code":"UNAUTHENTICATED"}}]}"""
        assertEquals("Amazon Music: " + again.text("amazon_stopped_signed_out"), fails { p.playlists(again) })
        assertEquals(again.text("amazon_stopped_signed_out"), p.stopped(again))
    }

    @Test fun `a call Amazon takes only from the browser is sent by its page, which stays open for the next one`() {
        val env = env()
        val b = Pretend(linux = false).also { BrowserEngine.place = it }
        signedIn(env)
        accepts = false; b.answer = library; b.opened = 0
        repeat(3) { assertTrue(runBlocking { p.playlists(env) }.any { it.name == "Mine" }) }
        assertEquals(1, b.opened)
        assertEquals("the page stays open for a while", 1, b.running)
        // Signing out closes it first ([Pretend.forget] looks).
        p.disconnect(env)
        assertEquals(0, b.running)
    }

    @Test fun `an account of another store is said, and that store is the next choice`() {
        val env = env()
        BrowserEngine.place = Pretend(linux = false)
        marketplace = "A1PA6795UKMFR9"
        assertEquals("music.amazon.it", p.firstStore(env, "it-IT,it;q=0.9"))
        assertEquals("music.amazon.co.jp", p.firstStore(env, "ja-JP"))
        assertEquals("music.amazon.com", p.firstStore(env, null))
        assertEquals(env.text("amazon_other_store", "amazon.de"), signIn(env))
        assertFalse(p.isConnected(env))
        assertEquals("music.amazon.de", p.firstStore(env, "it-IT,it;q=0.9"))
        assertEquals("only Amazon's own stores", "https://music.amazon.com/", p.site(env, "evil.example").homeUrl)
        // Nobody signed in: said without telling to paste.
        BrowserEngine.place = Pretend(linux = false).apply { jar = jar.drop(1) }
        assertEquals(env.text("browser_error_only", "Amazon Music"), signIn(env))
    }

    @Test fun `the page asks first, offers the stores, and turns it off again`() {
        val env = env()
        Language.choose(env, "en")
        BrowserEngine.place = Pretend(linux = true)
        val server = Web(env, Runner(env), Auth(env), "sekret", "test").start(0).also { servers += it }
        val base = "http://127.0.0.1:${server.address.port}"
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
        val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
        fun send(method: String, path: String, body: String = "") = client.send(HttpRequest.newBuilder(URI("$base/connectors/amazon$path")).header("Authorization", auth).header("Accept-Language", "de-DE,de;q=0.9").apply {
            if (method == "POST") { header("Origin", base); header("Content-Type", "application/x-www-form-urlencoded") }
        }.method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
        val esc = Html::h

        val first = send("GET", "").body()
        assertTrue(first, esc(env.text("amazon_linux_text")) in first && esc(env.text("amazon_linux_accept")) in first)
        assertTrue("the box is the user's to tick", Regex("<input type=\"checkbox\" name=\"understood\" required>").containsMatchIn(first))
        assertFalse("no sign-in and no paste form yet", "browser-signin" in first || "name=\"cookies\"" in first)
        send("POST", "/browser-signin", "store=music.amazon.de")
        assertNull("nor by the address", EngineSessions.signIn(env, "amazon"))
        send("POST", "/amazon-accept")
        assertNull("not without the tick", AmazonNotice.accepted(env))
        send("POST", "/amazon-accept", "understood=on")
        val then = send("GET", "").body()
        assertTrue(then, "browser-signin" in then && "<option value=\"music.amazon.de\" selected>amazon.de</option>" in then)
        assertTrue(esc(env.text("amazon_linux_line", AmazonNotice.accepted(env)!!)) in then)
        assertFalse("name=\"cookies\"" in then)
        env.tokens.set(p.id, Tokens(accessToken = "at-acbit=Atza|${"x".repeat(40)}", extra = mapOf("amazon.domain" to "music.amazon.it", "amazon.stopped" to "refused")))
        assertTrue(esc(env.text("amazon_stopped_refused")) in send("GET", "").body())
        send("POST", "/amazon-off")
        assertFalse(p.isConnected(env))
        assertTrue(AmazonNotice.asks(env, p))

        // No browser: which one is needed, and nothing to paste. The Store's package has no Amazon at all.
        BrowserEngine.place = null; BrowserEngine.missing = "container"
        val none = send("GET", "").body()
        assertTrue(esc(env.text("browser_needs_container", "Amazon Music")) in none)
        assertFalse("name=\"cookies\"" in none)
        installServerConnectors(officialOnly = true)
        assertNull(Providers.byId("amazon"))
        installServerConnectors()
    }
}
