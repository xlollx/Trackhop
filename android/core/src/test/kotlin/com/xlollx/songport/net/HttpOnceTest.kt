package com.xlollx.songport.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * What reaches a server when a connection fails after the request was sent: a write once, a read again.
 * OkHttp sends either again by itself on a connection it had already used, below everything Trackhop
 * decides about repeating a write. A plain socket server, to cut the line at the right moment.
 */
class HttpOnceTest {
    /** The request lines received, in order. */
    private val received = CopyOnWriteArrayList<String>()
    /** What to do with a request, by its line: answer it, cut the line without a word, or keep it waiting. */
    private enum class Does { ANSWER, ANSWER_AND_CLOSE, CUT, HANG }
    @Volatile private var does: (String) -> Does = { Does.ANSWER }
    private val hung = CountDownLatch(1)
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${server.localPort}"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { return@thread }
                thread(isDaemon = true) { runCatching { serve(s) } }
            }
        }
    }

    private fun serve(s: Socket) = s.use {
        val r = s.getInputStream().buffered()
        fun line(): String? {
            val b = StringBuilder()
            while (true) { val c = r.read(); if (c < 0) return null; if (c == '\n'.code) return b.toString().trimEnd('\r'); b.append(c.toChar()) }
        }
        while (true) {
            val first = line() ?: return@use
            var length = 0
            while (true) { val h = line() ?: return@use; if (h.isEmpty()) break; if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toInt() }
            repeat(length) { r.read() }
            received += first.substringBeforeLast(' ')
            when (does(first)) {
                Does.CUT -> return@use
                Does.HANG -> { hung.countDown(); Thread.sleep(8_000); return@use }
                else -> s.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray()); flush() }
            }
            if (does(first) == Does.ANSWER_AND_CLOSE) return@use
        }
    }

    @After fun stop() = server.close()

    private fun count(what: String) = received.count { it.startsWith(what) }

    @Test fun aPostWhoseAnswerIsLostArrivesOnce() = runBlocking {
        // A connection already used: the one OkHttp repeats a request on by itself.
        Http.send("POST", "$base/first", body = Http.jsonBody("{}"))
        does = { if ("/add" in it && count("POST /add") == 1) Does.CUT else Does.ANSWER }
        val r = runCatching { Http.send("POST", "$base/add", body = Http.jsonBody("{}")) }
        assertEquals("$received", 1, count("POST /add"))
        // The failure as it was, for whoever tells the connection from the service.
        assertTrue("${r.exceptionOrNull()}", r.exceptionOrNull() is IOException && r.exceptionOrNull() !is java.net.ProtocolException)
    }

    /** Subsonic's writes go as GET, and nothing in the request says it is a write but the caller. */
    @Test fun aGetThatWritesArrivesOnce() = runBlocking {
        Http.send("GET", "$base/rest/ping")
        does = { if ("updatePlaylist" in it && count("GET /rest/updatePlaylist") == 1) Does.CUT else Does.ANSWER }
        assertTrue(runCatching { Http.send("GET", "$base/rest/updatePlaylist", retryServerErrors = false, once = true) }.isFailure)
        assertEquals("$received", 1, count("GET /rest/updatePlaylist"))
    }

    @Test fun aReadIsStillAskedAgain() = runBlocking {
        Http.send("GET", "$base/rest/ping")
        does = { if ("getPlaylist" in it && count("GET /rest/getPlaylist") == 1) Does.CUT else Does.ANSWER }
        assertEquals(200, Http.send("GET", "$base/rest/getPlaylist").code)
        assertEquals("$received", 2, count("GET /rest/getPlaylist"))
    }

    /** A server that closes a connection left idle without saying so: a write after it goes out on a new one, once. */
    @Test fun aWriteDoesNotTakeAConnectionTheServerClosed() = runBlocking {
        does = { Does.ANSWER_AND_CLOSE }
        Http.send("POST", "$base/one", body = Http.jsonBody("{}"))
        delay(300)
        assertEquals(200, Http.send("POST", "$base/two", body = Http.jsonBody("{}")).code)
        delay(300)
        assertEquals(200, Http.send("GET", "$base/three", retryServerErrors = false, once = true).code)
        assertEquals(1, count("POST /two"))
    }

    /** Nothing was sent yet: another address of the host is still tried, for a write too. */
    @Test fun aWriteStillFindsTheAddressThatAnswers() = runBlocking {
        // "localhost" is ::1 and 127.0.0.1 where both exist; the server listens on the second alone.
        assertEquals(200, Http.send("POST", base.replace("127.0.0.1", "localhost") + "/x", body = Http.jsonBody("{}")).code)
    }

    /** One call never lasts longer than this, however slowly the service sends (a byte now and then kept a run going for good). */
    @Test fun everyCallHasALongestTime() {
        assertEquals(Http.MAX_CALL_MIN * 60_000, Http.noRedirects.callTimeoutMillis.toLong())
        assertEquals(Http.MAX_CALL_MIN * 60_000, Http.writes.callTimeoutMillis.toLong())
        assertEquals(NetError.Kind.TIMEOUT, NetError.kind(java.io.InterruptedIOException("timeout")))
    }

    @Test fun aStopDoesNotWaitForASlowRead() = runBlocking {
        does = { Does.HANG }
        val job = launch(Dispatchers.IO) { Http.send("GET", "$base/slow") }
        assertTrue(hung.await(5, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("stopped after $ms ms", ms < 2_000)
        assertTrue(job.isCancelled)
    }

    /** A write under way is let through, so a stop never leaves it half known. */
    @Test fun aStopLetsAWriteEnd() = runBlocking {
        does = { Thread.sleep(700); Does.ANSWER }
        var code = 0
        val job = launch(Dispatchers.IO) { runCatching { Http.send("POST", "$base/add", body = Http.jsonBody("{}")).code }.onSuccess { code = it } }
        while (received.isEmpty()) delay(20)
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        assertTrue((System.nanoTime() - t0) / 1_000_000 >= 300)
        assertEquals(1, count("POST /add"))
        assertFalse(code != 0 && code != 200)
    }
}
