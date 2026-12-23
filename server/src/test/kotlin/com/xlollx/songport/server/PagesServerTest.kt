package com.xlollx.songport.server

import com.sun.net.httpserver.HttpHandler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** How long a client may keep a thread waiting (PagesServer.kt): silence is cut, slowness and Trackhop's own work are not. */
class PagesServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val opened = mutableListOf<() -> Unit>()
    @Before fun setUp() { installServerConnectors() }
    @After fun tearDown() { opened.forEach { runCatching { it() } } }

    private fun serve(threads: Int, limits: PagesLimits, waiting: Int = Int.MAX_VALUE, handler: HttpHandler): Int {
        val pool = PagesPool(threads, waiting, limits)
        val s = PagesPool.server(InetSocketAddress("127.0.0.1", 0), pool, handler).apply { start() }
        opened += { s.stop(0); pool.shutdownNow() }
        return s.address.port
    }

    private fun open(port: Int) = Socket("127.0.0.1", port).apply { soTimeout = 30_000; opened += { close() } }
    private fun Socket.say(text: String) = getOutputStream().run { write(text.toByteArray()); flush() }
    /** What is left to read: "" when the connection was closed without an answer. */
    private fun Socket.rest(): String = runCatching { String(getInputStream().readBytes()) }.getOrDefault("")
    private fun get(port: Int, path: String = "/") = open(port).run { say("GET $path HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n"); rest() }
    private fun ok(body: String = "ok") = HttpHandler { ex -> ex.use { val b = body.toByteArray(); it.sendResponseHeaders(200, b.size.toLong()); it.responseBody.write(b) } }
    private inline fun com.sun.net.httpserver.HttpExchange.use(block: (com.sun.net.httpserver.HttpExchange) -> Unit) = try { block(this) } finally { close() }
    private fun ms(block: () -> Unit) = System.nanoTime().let { block(); (System.nanoTime() - it) / 1_000_000 }

    @Test fun eightUnfinishedRequestsAndTheNinthIsAnswered() {
        val port = serve(8, PagesLimits(requestMs = 5_000, crowdedMs = 400, lookMs = 50), handler = ok())
        val stuck = List(8) { open(port).apply { say("GET / HTTP/1.1\r\nHost: x") } }
        Thread.sleep(200)
        assertTrue(ms { assertTrue(get(port).endsWith("ok")) } < 4_000)
        // Nobody else waits: the rest go by the ordinary limit.
        assertTrue(ms { stuck.forEach { assertEquals("", it.rest()) } } < 9_000)
    }

    @Test fun aFormHalfSentIsCutAndNeverActedOn() {
        val done = CopyOnWriteArrayList<String>(); val failed = CopyOnWriteArrayList<String>()
        val port = serve(2, PagesLimits(requestMs = 400, uploadMs = 400, lookMs = 50)) { ex ->
            ex.use { runCatching { it.requestBody.readBytes() }.onSuccess { b -> done += String(b) }.onFailure { e -> failed += "${e.javaClass.simpleName} ${Thread.currentThread().isInterrupted}" }; it.sendResponseHeaders(200, -1) }
        }
        val s = open(port).apply { say("POST / HTTP/1.1\r\nHost: x\r\nContent-Length: 100\r\n\r\naction=") }
        // A drop now and then does not make a small form last for ever.
        val drops = Thread { runCatching { repeat(40) { Thread.sleep(100); s.say("a") } } }.apply { start() }
        assertEquals("", s.rest()); drops.join()
        val big = open(port).apply { say("POST / HTTP/1.1\r\nHost: x\r\nContent-Length: 5000000\r\n\r\naction=") }
        assertEquals("", big.rest())
        val until = System.currentTimeMillis() + 5_000
        while (failed.size < 2 && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue(done.toString(), done.isEmpty()); assertEquals(2, failed.size); assertTrue(failed.toString(), failed.none { it.endsWith("true") })
        // The threads are good for the next ones, with no interrupt left on them.
        repeat(4) { assertTrue(get(port).startsWith("HTTP/1.1 200")) }
    }

    /** The last byte arrives in the very moment of the cut: the read ends well, and the connection must still be closed. */
    @Test fun aCutInTheSameMomentAsTheLastByteStillClosesTheConnection() {
        val closed = java.util.concurrent.CompletableFuture<Boolean>(); val read = java.util.concurrent.CompletableFuture<Result<Int>>()
        class Stand : com.sun.net.httpserver.HttpExchange() {
            val h = com.sun.net.httpserver.Headers()
            override fun getRequestHeaders() = h
            override fun getResponseHeaders() = h
            override fun getRequestURI() = java.net.URI("/")
            override fun getRequestMethod() = "POST"
            override fun getHttpContext(): com.sun.net.httpserver.HttpContext? = null
            override fun close() { closed.complete(Thread.currentThread().isInterrupted) }
            /** Takes no notice of the interrupt, as a read that was just ending. */
            override fun getRequestBody() = object : InputStream() { override fun read(): Int { val end = System.nanoTime() + 600_000_000L; while (System.nanoTime() < end) Thread.onSpinWait(); return 1 } }
            override fun getResponseBody(): java.io.OutputStream = java.io.ByteArrayOutputStream()
            override fun sendResponseHeaders(code: Int, length: Long) = Unit
            override fun getRemoteAddress(): InetSocketAddress? = null
            override fun getResponseCode() = -1
            override fun getLocalAddress(): InetSocketAddress? = null
            override fun getProtocol() = "HTTP/1.1"
            override fun getAttribute(name: String?): Any? = null
            override fun setAttribute(name: String?, value: Any?) = Unit
            override fun setStreams(i: InputStream?, o: java.io.OutputStream?) = Unit
            override fun getPrincipal(): com.sun.net.httpserver.HttpPrincipal? = null
        }
        val pool = PagesPool(1, limits = PagesLimits(requestMs = 100, uploadMs = 100, lookMs = 20)); opened += { pool.shutdownNow() }
        pool.execute { pool.timed { ex -> read.complete(runCatching { ex.requestBody.read() }); ex.close() }.handle(Stand()) }
        assertTrue("what came with the cut is not used", read.get(10, java.util.concurrent.TimeUnit.SECONDS).isFailure)
        assertTrue("closed, and with the interrupt on: a wait in there ends at once", closed.get(10, java.util.concurrent.TimeUnit.SECONDS))
        assertFalse("and the thread is clean for the next", pool.submit(java.util.concurrent.Callable { Thread.currentThread().isInterrupted }).get())
    }

    @Test fun aSlowUploadASlowReaderAndASlowServiceAreNotCut() {
        val limits = PagesLimits(requestMs = 1_000, uploadMs = 1_000, answerMs = 1_000, crowdedMs = 100, crowdedAnswerMs = 300, lookMs = 50)
        val big = ByteArray(20_000_000) { it.toByte() }
        val port = serve(4, limits) { ex ->
            ex.use {
                when (ex.requestURI.path) {
                    "/up" -> { val n = it.requestBody.readBytes().size.toString().toByteArray(); it.sendResponseHeaders(200, n.size.toLong()); it.responseBody.write(n) }
                    "/down" -> { it.sendResponseHeaders(200, big.size.toLong()); it.responseBody.write(big) }
                    "/slow" -> { Thread.sleep(1_800); it.sendResponseHeaders(200, 4); it.responseBody.write("done".toByteArray()) }
                }
            }
        }
        val up = Thread { open(port).run {
            say("POST /up HTTP/1.1\r\nHost: x\r\nConnection: close\r\nContent-Length: ${big.size}\r\n\r\n")
            for (at in big.indices step 500_000) { getOutputStream().write(big, at, 500_000); Thread.sleep(60) }
            assertTrue(rest().endsWith("20000000"))
        } }
        val errors = CopyOnWriteArrayList<Throwable>()
        up.setUncaughtExceptionHandler { _, e -> errors += e }; up.start()
        assertTrue(ms { assertTrue(get(port, "/slow").endsWith("done")) } >= 1_800)
        // Read with pauses, for longer in all than the limit.
        var read = 0
        val took = ms { open(port).run {
            say("GET /down HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
            val buf = ByteArray(200_000); while (true) { val n = getInputStream().readNBytes(buf, 0, buf.size); if (n <= 0) break; read += n; Thread.sleep(20) }
        } }
        assertTrue("$took", took > 1_500); assertTrue("$read", read > big.size)
        up.join(); assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test fun whoDoesNotReadTheAnswerIsCut() {
        val ended = CopyOnWriteArrayList<Boolean>()
        val port = serve(1, PagesLimits(answerMs = 600, crowdedAnswerMs = 300, lookMs = 50)) { ex ->
            ex.use { if (ex.requestURI.path == "/") { it.sendResponseHeaders(200, -1) } else { it.sendResponseHeaders(200, 50_000_000); ended += runCatching { it.responseBody.write(ByteArray(50_000_000)) }.isSuccess } }
        }
        open(port).say("GET /big HTTP/1.1\r\nHost: x\r\n\r\n")
        Thread.sleep(100)
        assertTrue(ms { assertTrue(get(port).startsWith("HTTP/1.1 200")) } < 5_000)
        assertEquals(listOf(false), ended.toList())
    }

    @Test fun pastTheQueueConnectionsAreClosedAndAPauseBetweenPagesIsNoWait() {
        val port = serve(1, PagesLimits(requestMs = 300, lookMs = 50), waiting = 2) { ex -> ex.use { Thread.sleep(700); it.sendResponseHeaders(200, 2); it.responseBody.write("ok".toByteArray()) } }
        val many = List(8) { open(port).apply { say("GET / HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n") } }
        assertEquals(3, many.map { it.rest() }.count { it.endsWith("ok") })
        // One connection kept open, a pause longer than the limit, another request on it.
        val s = open(port)
        repeat(2) { s.say("GET / HTTP/1.1\r\nHost: x\r\n\r\n"); val b = StringBuilder(); while (!b.endsWith("ok")) b.append(s.getInputStream().read().toChar()); Thread.sleep(900) }
    }

    @Test fun aBodyPutBackByAHandlerIsRead() {
        val port = serve(1, PagesLimits()) { ex -> ex.use { val b = it.requestBody.readBytes(); it.setStreams(ByteArrayInputStream(b + b), null); val r = it.requestBody.readBytes(); it.sendResponseHeaders(200, r.size.toLong()); it.responseBody.write(r) } }
        assertTrue(open(port).run { say("POST / HTTP/1.1\r\nHost: x\r\nConnection: close\r\nContent-Length: 2\r\n\r\nab"); rest() }.endsWith("abab"))
    }

    /** The real pages under limits a thousandth of a slow line's: a library of 15 MB sent slowly, an assistant's call, the pages in the meantime. */
    @Test fun aServerTakesASlowLibraryAndAnswersAssistantsMeanwhile() {
        val env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1")
        val web = Web(env, Runner(env), Auth(env), "sekret", "9.9.9", Html.Edition.SERVER)
        val port = serve(3, PagesLimits(requestMs = 2_000, uploadMs = 2_000, answerMs = 2_000, crowdedMs = 1_000, lookMs = 50), handler = web.handler())
        val auth = "Authorization: Basic " + Base64.getEncoder().encodeToString("x:sekret".toByteArray())
        val rows = ("Title,Artist\n" + (1..400_000).joinToString("\n") { "Song number $it,Somebody" }).toByteArray()
        val body = "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"slow.csv\"\r\nContent-Type: text/csv\r\n\r\n".toByteArray() + rows + "\r\n--b--\r\n".toByteArray()
        val s = open(port)
        s.say("POST /files HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n$auth\r\nContent-Type: multipart/form-data; boundary=b\r\nConnection: close\r\nContent-Length: ${body.size}\r\n\r\n")
        val other = CopyOnWriteArrayList<String>()
        ByteArrayInputStream(body).let { i: InputStream ->
            while (true) {
                val piece = i.readNBytes(500_000); if (piece.isEmpty()) break
                s.getOutputStream().write(piece); Thread.sleep(150)
                val rpc = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""
                other += open(port).run { say("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nAccept: application/json, text/event-stream\r\nContent-Type: application/json\r\nConnection: close\r\nContent-Length: ${rpc.length}\r\n\r\n$rpc"); rest() }.substringBefore("\r\n")
                other += open(port).run { say("GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n$auth\r\nConnection: close\r\n\r\n"); rest() }.substringBefore("\r\n")
            }
        }
        val answer = s.rest()
        assertTrue(answer.take(300), answer.startsWith("HTTP/1.1 303")); assertFalse(answer.take(300), answer.contains("err="))
        assertTrue(other.toSet().toString(), other.all { it.isNotEmpty() } && other.count { it == "HTTP/1.1 200 OK" } >= other.size / 2)
    }
}
