package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64
import java.util.Collections

/** The page that shows the container's window: who gets its picture, what of their taps and keys goes through, and what is left behind. */
class BrowserPageTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A display server of a few lines: one grey picture, and the list of what was done to it. */
    private class Display {
        val done: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var closed = false
        private val toClient = PipedOutputStream(); private val fromServer = PipedInputStream(toClient, 1 shl 20)
        private val toServer = PipedOutputStream(); private val fromClient = PipedInputStream(toServer, 1 shl 16)
        val rfb = Rfb(fromServer, toServer) { closed = true; runCatching { toServer.close() }; runCatching { toClient.close() } }
        private val out = java.io.DataOutputStream(toClient)

        init {
            Thread({ runCatching { serve(DataInputStream(fromClient)) } }, "display").apply { isDaemon = true }.start()
            rfb.open()
        }

        private fun serve(i: DataInputStream) {
            out.write("RFB 003.008\n".toByteArray()); out.flush(); i.readFully(ByteArray(12))
            out.write(byteArrayOf(1, 1)); out.flush(); i.readByte()
            out.writeInt(0); out.flush(); i.readByte()
            out.writeShort(W); out.writeShort(H); out.write(ByteArray(16)); out.writeInt(0); out.flush()
            while (true) when (val m = i.readUnsignedByte()) {
                0 -> i.readFully(ByteArray(19))
                2 -> { i.readByte(); i.readFully(ByteArray(4 * i.readUnsignedShort())) }
                3 -> if (i.readUnsignedByte() == 0) { i.readFully(ByteArray(8)); picture() } else i.readFully(ByteArray(8))
                4 -> { val down = i.readUnsignedByte(); i.readShort(); val k = i.readInt(); if (down == 1) done += "key ${Integer.toHexString(k)}" }
                5 -> done += "pointer ${i.readUnsignedByte()} ${i.readUnsignedShort()} ${i.readUnsignedShort()}"
                else -> { done += "message $m"; return }
            }
        }

        private fun picture() {
            out.write(byteArrayOf(0, 0)); out.writeShort(1); out.writeShort(0); out.writeShort(0); out.writeShort(W); out.writeShort(H); out.writeInt(0)
            out.write(ByteArray(W * H * 4) { 0x77 }); out.flush()
        }
    }

    private inner class Container : BrowserPlace {
        val displays: MutableList<Display> = Collections.synchronizedList(ArrayList())
        val starts: MutableList<WindowStart> = Collections.synchronizedList(ArrayList())
        override val name = "browser container"
        override val shown = true
        override fun version() = "1"
        override var sandboxed: Boolean? = true
        override fun window(profile: String, start: WindowStart): PlainWindow {
            starts += start
            val d = Display().also { displays += it }
            return object : PlainWindow {
                override val open get() = !d.rfb.closed
                override val display get() = d.rfb
                override fun close() = d.rfb.close()
            }
        }
        override fun read(profile: String): BrowserSession = throw BrowserException("browser_error_start", "pretend")
        override fun driven(profile: String, start: WindowStart): BrowserSession = throw BrowserException("browser_error_start", "pretend")
        override fun forget(profile: String) {}
        override fun startPage(next: String?) = StartPage(next)
    }

    private val container = Container()
    private val servers = ArrayList<HttpServer>()
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private lateinit var base: String
    private lateinit var env: ServerEnv

    /** One Trackhop of one person. */
    private fun trackhop(): Pair<ServerEnv, String> {
        val e = ServerEnv(tmp.newFolder(), Strings.load(null), "http://127.0.0.1")
        val s = Web(e, Runner(e), Auth(e), "sekret", "test").start(0).also { servers += it }
        return e to "http://127.0.0.1:${s.address.port}"
    }

    @Before fun start() {
        installServerConnectors()
        BrowserEngine.place = container
        trackhop().let { (e, b) -> env = e; base = b }
    }
    @After fun stop() {
        BrowserEngine.place = null
        container.displays.forEach { it.rfb.close() }
        servers.forEach { it.stop(0) }
        EngineSessions.idleMs = 5 * 60_000L; EngineSessions.goneMs = 60_000L
    }

    private fun send(method: String, path: String, body: String? = null, ticket: String? = null, at: String = base, origin: String? = at, signedIn: Boolean = true): HttpResponse<ByteArray> = client.send(
        HttpRequest.newBuilder(URI("$at$path")).apply {
            if (signedIn) header("Authorization", auth)
            ticket?.let { header("X-Trackhop-Window", it) }
            if (method == "POST") { origin?.let { header("Origin", it) }; header("Content-Type", "application/x-www-form-urlencoded") }
        }.method(method, HttpRequest.BodyPublishers.ofString(body.orEmpty())).build(), HttpResponse.BodyHandlers.ofByteArray(),
    )
    private fun text(r: HttpResponse<ByteArray>) = String(r.body())
    private val page = "/connectors/deezer_bridge"
    /** The page of the window opened, and the window asked for, as its script does. */
    private fun take(at: String = base): String {
        assertTrue("the page itself gives nothing away", "bw-box" in text(send("GET", "$page/browser", at = at)))
        return text(send("POST", "$page/browser/take", "", at = at)).also { assertTrue(it, Regex("[0-9a-z]{39,}").matches(it)) }
    }
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }
    private fun input(ticket: String, events: String, at: String = base) = send("POST", "$page/browser/input", "events=" + URLEncoder.encode(events, Charsets.UTF_8), ticket, at).statusCode()

    /** The window open and its page read, as the user's browser would. */
    private fun open(at: String = base): String {
        val go = send("POST", "$page/browser-signin", "language=it-IT&timeZone=Europe%2FRome&width=500&height=800&scale=2", at = at)
        assertEquals(303, go.statusCode())
        assertTrue(go.headers().firstValue("Location").get().endsWith("$page/browser"))
        until("the window opens") { container.displays.isNotEmpty() }
        return take(at)
    }

    @Test fun `the connector's page offers the browser first and keeps pasting folded below`() {
        val html = text(send("GET", page))
        val browser = html.indexOf("$page/browser-signin"); val paste = html.indexOf("name=\"cookies\"")
        assertTrue(html, browser in 1 until paste)
        assertTrue(html.substring(browser, paste).contains("<details"))
        assertTrue(html.contains(env.text("browser_signin_desc_shown", "Deezer").replace("\"", "&quot;")))
        BrowserEngine.turn(env, false)
        val off = text(send("GET", page))
        assertFalse(off.contains("browser-signin"))
        assertTrue("pasting stays, open", off.contains("name=\"cookies\"") && !off.contains(Html.h(env.text("browser_paste_instead"))))
    }

    @Test fun `the window opens with the user's own language, clock and size, and nothing made up`() {
        open()
        val s = container.starts.single()
        assertEquals(listOf("it-IT", "Europe/Rome", 500, 800, 2), listOf(s.language, s.timeZone, s.width, s.height, s.scale))
        send("POST", "$page/browser-close")
        until("closed") { container.displays.all { it.closed } }
        until("ended") { EngineSessions.signIn(env, "deezer_bridge")?.running != true }
        send("GET", page)
        send("POST", "$page/browser-signin", "language=${URLEncoder.encode("it --no-sandbox", Charsets.UTF_8)}&timeZone=..%2F..%2Fetc&width=99999&height=-1&scale=9")
        until("the second") { container.starts.size == 2 }
        val odd = container.starts.last()
        assertEquals(listOf(null, null, 1280, 420, 2), listOf(odd.language, odd.timeZone, odd.width, odd.height, odd.scale))
    }

    @Test fun `only the page that opened the window sees it`() {
        val ticket = open()
        assertEquals("no password, nothing at all", 401, send("GET", "$page/browser/next?v=0", ticket = ticket, signedIn = false).statusCode())
        assertEquals(403, send("GET", "$page/browser/next?v=0").statusCode())
        assertEquals(403, send("GET", "$page/browser/next?v=0", ticket = "0".repeat(39)).statusCode())
        val f = send("GET", "$page/browser/next?v=0", ticket = ticket)
        assertEquals(200, f.statusCode())
        assertEquals("no-store", f.headers().firstValue("Cache-Control").get())
        val cut = f.body().indexOf('\n'.code.toByte())
        val head = Json.parseToJsonElement(String(f.body(), 0, cut)).jsonObject
        assertEquals("$W", head["W"].toString())
        assertEquals("a JPEG", 0xD8.toByte(), f.body()[cut + 2])
        // Another person's Trackhop, another account: the ticket is worth nothing there.
        val (_, theirs) = trackhop()
        assertEquals(403, send("GET", "$page/browser/next?v=0", ticket = ticket, at = theirs).statusCode())
        assertEquals(403, input(ticket, """[{"t":"x"}]""", at = theirs))
        assertEquals(403, send("GET", "/connectors/spotify_bridge/browser/next?v=0", ticket = ticket).statusCode())
        // Opened again elsewhere: the first page loses it.
        val second = take()
        assertNotEquals(ticket, second)
        assertEquals(403, send("GET", "$page/browser/next?v=0", ticket = ticket).statusCode())
        assertEquals(403, input(ticket, """[{"t":"x"}]"""))
        assertEquals(204, input(second, """[{"t":"x"}]"""))
        // And over is over.
        send("POST", "$page/browser-close")
        until("closed") { EngineSessions.signIn(env, "deezer_bridge")?.running != true }
        assertTrue(send("GET", "$page/browser/next?v=0", ticket = second).statusCode() in listOf(403, 410))
    }

    @Test fun `another site cannot open, close or type`() {
        val ticket = open()
        for (a in listOf("browser-signin", "browser-done", "browser-close", "browser/input")) assertEquals(a, 403, send("POST", "$page/$a", "", ticket, origin = "http://evil.example").statusCode())
        assertTrue(EngineSessions.signIn(env, "deezer_bridge")!!.running)
        assertEquals("a link cannot either", 405, send("GET", "$page/browser-signin").statusCode())
    }

    @Test fun `a page that takes the window over sees it at once, and the page before is told`() {
        val first = open()
        var v = 0L
        until("a picture") { send("GET", "$page/browser/next?v=0", ticket = first).let { if (it.statusCode() == 200) v = Regex("\"v\":(\\d+)").find(String(it.body(), Charsets.ISO_8859_1))!!.groupValues[1].toLong(); it.statusCode() == 200 } }
        var before = 0
        val waiting = Thread { before = send("GET", "$page/browser/next?v=${v + 1000}", ticket = first).statusCode() }.apply { start() }
        Thread.sleep(500)
        val second = take()
        val start = System.currentTimeMillis()
        until("the picture") { send("GET", "$page/browser/next?v=0", ticket = second).statusCode() == 200 }
        assertTrue("not after the first one's wait", System.currentTimeMillis() - start < 3_000)
        waiting.join(3_000)
        assertEquals(403, before)
    }

    @Test fun `the page follows the sign-in by itself`() {
        fun state() = String(send("GET", "$page/browser-state").body())
        assertEquals("ended", state())
        open()
        assertEquals("open", state())
        assertTrue("browser-state" in String(send("GET", page).body()))
        send("POST", "$page/browser-close", "")
        assertTrue("already closing on the page that follows", state() != "open")
        until("over") { state() == "ended" }
        assertFalse("browser-state" in String(send("GET", page).body()))
    }

    @Test fun `where Chromium runs without its own protection the page says so before the window opens`() {
        val line = Html.h(env.text("browser_no_sandbox"))
        assertFalse(line in text(send("GET", page)))
        container.sandboxed = false
        val html = text(send("GET", page))
        assertTrue(html.indexOf(line) in 1 until html.indexOf(Html.h(env.text("browser_signin_button")) + "</button>"))
        assertTrue("docker#chromiums-own-sandbox" in html)
    }

    @Test fun `another site cannot take the window over from its user`() {
        val ticket = open()
        assertEquals(403, send("POST", "$page/browser/take", "", origin = "http://evil.example").statusCode())
        // Only opening the page, which a link of another site can do, changes nothing.
        send("GET", "$page/browser")
        assertTrue(EngineSessions.signIn(env, "deezer_bridge")!!.has(ticket))
    }

    @Test fun `the browser comes first, and how to copy a session is folded under it, said once`() {
        val esc = Html::h
        for (id in listOf("apple_bridge", "soundcloud", "deezer_bridge", "ytm", "qobuz_web")) {
            val p = com.xlollx.songport.providers.Providers.byId(id) as CookieConnector
            val body = String(send("GET", "/connectors/$id").body())
            val button = body.indexOf("browser-signin")
            val fold = body.indexOf("<details class=\"card\"><summary>${esc(env.text("browser_paste_instead"))}")
            assertTrue(id, button in 1 until fold)
            assertTrue("$id: the steps are in the fold", body.indexOf("developer tools").let { it == -1 || it > fold } && body.indexOf("How to copy").let { it == -1 || it > fold })
            if (p is AppleWebServerProvider || p is SoundCloudWebServerProvider) assertEquals("$id: one note", 1, body.split(esc(env.text(p.noteName))).size - 1)
        }
        // Without one, the page is what it was: the steps, then the form.
        BrowserEngine.turn(env, false)
        val body = String(send("GET", "/connectors/deezer_bridge").body())
        assertTrue(body.indexOf("developer tools") in 1 until body.indexOf("name=\"cookies\""))
        assertFalse("<details class=\"card\"><summary>${esc(env.text("browser_paste_instead"))}" in body)
        BrowserEngine.turn(env, true)
    }

    @Test fun `no service's page is explained with another one's words`() {
        val deezer = Html.h(tx("web_deezer_without_an_app_id_deezer"))
        val liveOne = Html.h(tx("web_through_its_own_web_player_no", "@").substringAfter('@').take(60))
        for (p in com.xlollx.songport.providers.Providers.all().filterIsInstance<CookieConnector>()) {
            val body = String(send("GET", "/connectors/${p.id}").body())
            assertEquals("${p.id}: Deezer's words", p is DeezerWebServerProvider, deezer in body)
            assertEquals("${p.id}: LiveOne's words", p is LiveOneWebServerProvider, liveOne in body)
            assertTrue("${p.id}: its name", p.familyName in body)
        }
    }

    @Test fun `taps, typing and the keys of a form go through, the browser's own shortcuts do not`() {
        val ticket = open()
        val d = container.displays.single()
        assertEquals(204, input(ticket, """[{"m":[10,20,1]},{"m":[10,20,0]},{"t":"a é"},{"k":"Enter"},{"k":"Shift+Tab"},{"k":"SelectAll"},{"w":[5,6,2]},{"w":[5,6,-1]}]"""))
        until("played") { d.done.size >= 18 }
        // The accented letter is pressed once with Control before the text: the display's keyboard learns it, and nothing is written.
        assertEquals(listOf("pointer 1 10 20", "pointer 0 10 20", "key ffe3", "key e9", "key 61", "key 20", "key e9", "key ff0d", "key ffe1", "key ff09", "key ffe3", "key 61",
            "pointer 16 5 6", "pointer 0 5 6", "pointer 16 5 6", "pointer 0 5 6", "pointer 8 5 6", "pointer 0 5 6"), d.done.toList())
        d.done.clear()
        // Not a language of its own: the unknown is left out, whatever it is.
        assertEquals(204, input(ticket, """[{"k":"F12"},{"k":"Control+t"},{"k":"Meta"},{"k":65307},{"m":[1]},{"m":["a",1,1]},{"x":1},7,{"m":[90000,-5,2]}]"""))
        assertEquals(204, input(ticket, "not json"))
        assertEquals(204, input(ticket, """[{"k":"Tab"}]"""))
        until("the last one") { "key ff09" in d.done }
        assertEquals(listOf("pointer 0 ${W - 1} 0", "key ff09"), d.done.toList())
    }

    @Test fun `nothing typed or shown is left behind`() {
        val ticket = open()
        input(ticket, """[{"t":"my-made-up-password"},{"m":[33,44,1]}]""")
        send("GET", "$page/browser/next?v=0", ticket = ticket)
        until("typed") { container.displays.single().done.size >= 20 }
        send("POST", "$page/browser-close")
        until("ended") { EngineSessions.signIn(env, "deezer_bridge")?.running != true }
        val log = text(send("GET", "/log"))
        for (secret in listOf("my-made-up-password", ticket)) {
            assertFalse(log.contains(secret))
            assertFalse(tmp.root.walk().filter { it.isFile }.any { secret in it.readText(Charsets.ISO_8859_1) })
        }
    }

    @Test fun `a window nobody uses, or whose page is gone, closes by itself`() {
        EngineSessions.goneMs = 300
        open()
        until("closed") { container.displays.single().closed }
        until("said") { EngineSessions.signIn(env, "deezer_bridge")?.running != true }
        assertTrue(text(send("GET", page)).contains(Html.h(env.text("browser_error_time", "Deezer"))))
        assertFalse("said once", text(send("GET", page)).contains(Html.h(env.text("browser_error_time", "Deezer"))))
    }

    @Test fun `the page warns when it is not encrypted, before anything can be typed`() {
        open()
        val html = text(send("GET", "$page/browser"))
        assertTrue(html.contains(Html.h(env.text("browser_http_warning"))))
        assertTrue(html.contains("window.isSecureContext"))
        assertTrue("what is typed on a phone is hidden at first", html.contains("""<input type="password" id="bw-text""""))
    }

    private companion object { const val W = 500; const val H = 420 }
}
