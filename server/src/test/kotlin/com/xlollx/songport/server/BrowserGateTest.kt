package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * What the container's browser can reach, and who can reach the container: the internet and nothing
 * else on one side ([BrowserGate]), one Trackhop on the other ([BrowserAgent]).
 */
class BrowserGateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val open = ArrayList<AutoCloseable>()
    @After fun close() = open.forEach { runCatching { it.close() } }

    private val names = mapOf(
        "music.example" to listOf("93.184.216.34"), "home.example" to listOf("192.168.1.10"), "both.example" to listOf("93.184.216.34", "10.0.0.5"),
        "meta.example" to listOf("169.254.169.254"), "six.example" to listOf("::1"), "mapped.example" to listOf("::ffff:192.168.1.10"), "cg.example" to listOf("100.64.1.1"),
        "trackhop.example" to listOf("93.184.216.99"), "alias.example" to listOf("93.184.216.99"), "zero.example" to listOf("0.0.0.0"),
        // A device of the home has an address of the internet's kind with IPv6, and answers whoever is at home.
        "router.example" to listOf("2a02:db8:1234:5600::1"), "two.example" to listOf("2a02:db8:1234:5600::1", "93.184.216.34"),
    )
    private val went = ArrayList<InetSocketAddress>()

    /** An outside world of one server that says what it was asked. */
    private val world = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).also { s ->
        open += s
        Thread({
            while (!s.isClosed) runCatching {
                s.accept().use { c ->
                    val head = HttpHead.read(c.getInputStream()) ?: return@use
                    val body = "${head.method} ${head.target} host=${head.header("Host")} proxy=${head.header("Proxy-Connection")}"
                    c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()); c.getOutputStream().flush()
                }
            }
        }, "world").apply { isDaemon = true }.start()
    }

    private fun gate(start: StartPage? = null) = BrowserGate(
        setOf("trackhop.example"), { start },
        resolve = { n -> names[n]?.map { InetAddress.getByName(it) } ?: if (n[0].isDigit() || ':' in n) listOf(InetAddress.getByName(n)) else throw java.net.UnknownHostException(n) },
        connect = { a -> went += a; Socket(InetAddress.getLoopbackAddress(), world.localPort) },
    )

    private fun ask(g: BrowserGate, request: String): String = ByteArrayOutputStream().also { g.serve(ByteArrayInputStream(request.toByteArray()), it) }.toString()

    @Test fun `a page of the internet is reached, at the very address that was checked`() {
        val a = ask(gate(), "GET http://music.example/a?b=1 HTTP/1.1\r\nHost: wrong.example\r\nProxy-Connection: keep-alive\r\n\r\n")
        assertTrue(a, a.startsWith("HTTP/1.1 200") && a.endsWith("GET /a?b=1 host=music.example proxy=null"))
        assertEquals("93.184.216.34", went.single().address.hostAddress)
        assertTrue(ask(gate(), "CONNECT music.example:443 HTTP/1.1\r\n\r\nGET / HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 200 Connection established"))
        assertEquals(443, went.last().port)
    }

    @Test fun `the home network, this machine and Trackhop itself are not, by any name or number`() {
        val g = gate()
        val inside = listOf("home.example", "both.example", "meta.example", "six.example", "mapped.example", "cg.example", "zero.example", "trackhop.example", "TRACKHOP.example.", "alias.example",
            "localhost", "x.localhost", "127.0.0.1", "192.168.1.1", "10.1.2.3", "172.17.0.2", "169.254.169.254", "0.0.0.0", "[::1]", "[fd00::1]", "[fe80::1]", "nowhere.example")
        for (h in inside) {
            assertTrue(h, ask(g, "CONNECT $h:443 HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
            assertTrue(h, ask(g, "GET http://$h/ HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
        }
        // Nor another service of an address outside.
        for (port in listOf(22, 25, 8080, 9333, 0)) assertTrue("$port", ask(g, "CONNECT music.example:$port HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
        for (bad in listOf("GET /etc/passwd HTTP/1.1\r\n\r\n", "GET file:///etc/passwd HTTP/1.1\r\n\r\n", "GET ftp://music.example/ HTTP/1.1\r\n\r\n")) assertTrue(bad, ask(g, bad).startsWith("HTTP/1.1 403"))
        assertTrue(went.isEmpty())
        assertTrue(g.refused >= inside.size * 2)
    }

    @Test fun `no IPv6 address is reached, for one may be a device at home`() {
        val g = gate()
        for (h in listOf("router.example", "[2a02:db8:1234:5600::1]", "[2606:4700:4700::1111]", "[64:ff9b::808:808]", "[2002:808:808::1]")) {
            assertTrue(h, ask(g, "CONNECT $h:443 HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
            assertTrue(h, ask(g, "GET http://$h/ HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
        }
        assertTrue(went.toString(), went.isEmpty())
        // A name with both goes by the other one, also when that one does not answer.
        assertTrue(ask(g, "CONNECT two.example:443 HTTP/1.1\r\n\r\nGET / HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 200"))
        assertTrue(went.toString(), went.all { it.address is java.net.Inet4Address })
        went.clear()
        ask(BrowserGate(emptySet(), { null }, resolve = { names["two.example"]!!.map { InetAddress.getByName(it) } }, connect = { a -> went += a; throw java.net.ConnectException() }), "CONNECT two.example:443 HTTP/1.1\r\n\r\n")
        assertEquals(listOf("93.184.216.34"), went.map { it.address.hostAddress })
    }

    @Test fun `the start page is answered by the gate, and only while a window is opening`() {
        val page = StartPage("https://music.example/login")
        assertTrue(ask(gate(page), "GET ${page.url} HTTP/1.1\r\nUser-Agent: Mozilla/5.0 One\r\n\r\n").startsWith("HTTP/1.1 302"))
        assertEquals("Mozilla/5.0 One", page.identity(1)?.userAgent)
        assertTrue(ask(gate(null), "GET ${page.url} HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
    }

    // ------------------------------------------------------------------ the container's one port

    private fun agent(key: String? = null) = BrowserAgent(BrowserLauncher(File("/nowhere/chromium"), tmp.newFolder("profiles"), "Linux"), tmp.newFolder("home"), listOf("/nowhere/display"), key, log = {})
        .start(InetAddress.getLoopbackAddress(), 0).also { open += it }
    private fun place(a: BrowserAgent, key: String) = RemoteBrowser("127.0.0.1:${a.port}", key) { start -> BrowserGate(emptySet(), start) }
    private val one = "1".repeat(50)
    private val other = "2".repeat(50)

    private fun refusal(work: () -> Any?): String? = try { work(); null } catch (e: BrowserException) { e.text }

    @Test fun `the first Trackhop that comes is the only one it knows`() {
        val a = agent()
        assertNull(refusal { place(a, one).forget("aaaaaaaaaaaaaaaaaaaaaaaa") })
        assertEquals("browser_error_key", refusal { place(a, other).forget("aaaaaaaaaaaaaaaaaaaaaaaa") })
        assertEquals("a short key is none", "browser_error_key", refusal { place(a, "x").forget("p") })
        assertNull(refusal { place(a, one).forget("p") })
        // What is kept of the key does not say it.
        assertFalse(tmp.root.walk().filter { it.isFile }.any { one in it.readText(Charsets.ISO_8859_1) })
    }

    @Test fun `a key given to it is the only one from the start`() {
        val a = agent(key = one)
        assertEquals("browser_error_key", refusal { place(a, other).forget("p") })
        assertNull(refusal { place(a, one).forget("p") })
    }

    @Test fun `it says whether Chromium's own protection is on`() {
        val a = agent(key = one)
        val hello = Socket(InetAddress.getLoopbackAddress(), a.port).use { s -> s.soTimeout = 5_000; s.getOutputStream().write("{\"key\":\"$one\",\"op\":\"hello\"}\n".toByteArray()); s.getInputStream().readBytes().decodeToString() }
        assertTrue(hello, "\"sandbox\":true" in hello)
        // Told to do without it, it says that, to Trackhop too.
        val b = BrowserAgent(BrowserLauncher(File("/nowhere/chromium"), tmp.newFolder(), "Linux", listOf("--no-sandbox")), tmp.newFolder(), listOf("/nowhere/display"), one, log = {}).start(InetAddress.getLoopbackAddress(), 0).also { open += it }
        val said = java.util.concurrent.LinkedBlockingQueue<String>()
        place(b, one).let { p -> assertNull(p.sandboxed); p.greet(said::add); assertTrue(said.poll(10, java.util.concurrent.TimeUnit.SECONDS)!!.contains("sandbox: OFF")); assertEquals(false, p.sandboxed) }
        place(a, one).let { p -> p.greet(said::add); assertTrue(said.poll(10, java.util.concurrent.TimeUnit.SECONDS)!!.contains("sandbox: on")); assertEquals(true, p.sandboxed) }
    }

    @Test fun `what is not asked properly is not answered`() {
        val a = agent(key = one)
        fun say(line: String): String = Socket(InetAddress.getLoopbackAddress(), a.port).use { s -> s.soTimeout = 3_000; s.getOutputStream().write((line + "\n").toByteArray()); s.getInputStream().readBytes().decodeToString() }
        assertEquals("", say("GET / HTTP/1.1"))
        assertFalse("ok" in say("""{"op":"window","profile":"p"}"""))
        assertTrue("error" in say("""{"key":"$one","op":"shell"}"""))
        // A door for a window that is not this caller's is never handed over.
        assertTrue("error" in say("""{"key":"$one","op":"gate"}"""))
        // The folder of all the profiles is nobody's profile.
        for (name in listOf("", "..", "a/b", ".")) assertTrue(name, "error" in say("""{"key":"$one","op":"forget","profile":"$name"}"""))
        assertTrue("error" in say("""{"key":"$one","op":"forget"}"""))
        // A browser that is not there is said, and nothing hangs.
        assertEquals("browser_error_start", refusal { place(a, one).window("p", WindowStart("https://music.example/")) })
        assertEquals("browser_error_container", refusal { RemoteBrowser("127.0.0.1:1", one) { start -> BrowserGate(emptySet(), start) }.window("p", WindowStart("https://music.example/")) })
    }
}
