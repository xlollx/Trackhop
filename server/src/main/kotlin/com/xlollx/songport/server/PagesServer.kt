package com.xlollx.songport.server

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpContext
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpPrincipal
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * How long a client may keep one of the threads that answer the pages. Java's server reads a request, and
 * writes its answer, on such a thread and waits for ever by default: a handful of connections that send
 * half a request and stop leave nobody to answer the others, with no password needed. Its own limits
 * (sun.net.httpserver.maxReqTime and maxRspTime) count the whole upload and Trackhop's own work too, and
 * would cut a backup sent over a slow line or a slow service's page. So the waiting is counted here, and
 * only the client's: what Trackhop does in between has no limit.
 */
internal class PagesLimits(
    /** For a request's head, and for a small form after it: all of it. */
    val requestMs: Long = 30_000,
    /** An upload may last as long as it needs while at least [UPLOAD_STEP] arrive in this time. */
    val uploadMs: Long = 30_000,
    /** For the client to take each [ANSWER_STEP] of an answer. */
    val answerMs: Long = 300_000,
    /** With every thread taken and others waiting, an unfinished request gets no longer than this… */
    val crowdedMs: Long = 5_000,
    /** …and an answer nobody takes no longer than this. */
    val crowdedAnswerMs: Long = 30_000,
    /** How often the waits are looked at. */
    val lookMs: Long = 1_000,
) {
    companion object {
        const val SMALL_FORM = 16_384L
        const val UPLOAD_STEP = 65_536
        const val ANSWER_STEP = 65_536
    }
}

/**
 * The threads that answer the pages: up to [max] at once (a page that waits for a slow service holds one),
 * up to [waiting] requests waiting for one, the connections past that closed; idle threads end after a minute.
 */
internal class PagesPool(max: Int, waiting: Int = Int.MAX_VALUE, private val limits: PagesLimits = PagesLimits()) :
    ThreadPoolExecutor(max, max, 60, TimeUnit.SECONDS, LinkedBlockingQueue(waiting)) {

    private enum class Doing { NOTHING, HEAD, FORM, UPLOAD, ANSWER, WORK }

    /** What one thread waits for, and since when. Every change and the cut itself are under its lock: work is never cut, only waiting. */
    private inner class Turn {
        private val thread = Thread.currentThread()
        private var doing = Doing.NOTHING
        private var since = 0L
        /** Waited so far for this piece, before the wait that is on now. */
        private var before = 0L
        private var got = 0
        private var cut = false

        @Synchronized fun start() { doing = Doing.HEAD; since = now(); before = 0; got = 0; cut = false }
        @Synchronized fun end() { doing = Doing.NOTHING; if (cut) Thread.interrupted() }

        /** The request's head is here: Trackhop's turn. */
        @Synchronized fun work() { alive(); doing = Doing.WORK; fresh() }

        /** A cut never reaches Trackhop's own work: it is an error of the connection, here, with the interrupt taken back. */
        private fun alive() { if (cut) { Thread.interrupted(); throw IOException("the client was too slow") } }

        /** One read or write of the client's: [step] bytes make a piece, and a new piece has its time again. */
        fun <T> waiting(what: Doing, step: Int, size: (T) -> Int, block: () -> T): T {
            synchronized(this) { alive(); doing = what; since = now() }
            val done = try { block() } catch (e: Throwable) {
                synchronized(this) { alive(); doing = Doing.WORK }
                throw e
            }
            synchronized(this) {
                alive()
                before += now() - since
                got += size(done)
                if (got >= step) fresh()
                doing = Doing.WORK
            }
            return done
        }

        /**
         * The end of the exchange, always reached. After a cut the interrupt is on again: Java's close reads
         * what the client still had to send, and that wait too must end at once, with the connection closed.
         */
        fun closing(block: () -> Unit) {
            if (synchronized(this) { cut }) {
                Thread.currentThread().interrupt()
                try { runCatching(block) } finally { Thread.interrupted() }
            } else runCatching { fresh(); waiting(Doing.FORM, 1, { 1 }, block) }
        }

        /** Between a request's end and an answer, a new count. */
        @Synchronized fun fresh() { before = 0; got = 0 }

        @Synchronized fun late(crowded: Boolean): Boolean {
            if (cut) return false
            val waited = before + now() - since
            val may = when (doing) {
                Doing.HEAD, Doing.FORM -> if (crowded) limits.crowdedMs else limits.requestMs
                Doing.UPLOAD -> limits.uploadMs
                Doing.ANSWER -> if (crowded) limits.crowdedAnswerMs else limits.answerMs
                Doing.NOTHING, Doing.WORK -> return false
            }
            if (waited < may) return false
            cut = true
            // The thread waits in a read or a write of its connection: interrupted there, Java closes the connection.
            thread.interrupt()
            return true
        }
    }

    private val turns = ConcurrentHashMap<Thread, Turn>()
    private fun now() = System.nanoTime() / 1_000_000
    private fun turn() = turns[Thread.currentThread()]

    init { allowCoreThreadTimeOut(true); Clock.watch(this, limits.lookMs) }

    override fun beforeExecute(t: Thread, r: Runnable) { turns.getOrPut(t) { Turn() }.start() }
    override fun afterExecute(r: Runnable, t: Throwable?) { turns[Thread.currentThread()]?.end() }

    /** The connections that keep a thread waiting too long are closed. */
    private fun look() {
        turns.keys.removeIf { !it.isAlive }
        var crowd = queue.size
        turns.values.forEach { it.late(crowded = false) }
        if (crowd > 0) for (t in turns.values) { if (crowd <= 0) break; if (t.late(crowded = true)) crowd-- }
    }

    /** [handler] with its time counted: for [HttpServer.createContext] of a server whose executor is this. */
    fun timed(handler: HttpHandler): HttpHandler = HttpHandler { ex ->
        val t = turn() ?: return@HttpHandler handler.handle(ex)
        t.work()
        handler.handle(TimedExchange(ex, t))
    }

    private inner class TimedExchange(private val ex: HttpExchange, private val turn: Turn) : PassedExchange(ex) {
        private var body: InputStream? = null
        private var answer: OutputStream? = null
        override fun getRequestBody(): InputStream = body ?: run {
            val length = ex.requestHeaders.getFirst("Content-Length")?.trim()?.toLongOrNull()
            val small = length != null && length <= PagesLimits.SMALL_FORM
            In(ex.requestBody, if (small) Doing.FORM else Doing.UPLOAD, if (small) Int.MAX_VALUE else PagesLimits.UPLOAD_STEP).also { body = it }
        }
        override fun getResponseBody(): OutputStream = answer ?: Out(ex.responseBody).also { answer = it }
        /** What a handler puts in their place (a body read already, MultiUser.kt) is nobody's wait. */
        override fun setStreams(i: InputStream?, o: OutputStream?) { if (i != null) body = i; if (o != null) answer = o }
        // Both may read what the client still had to send, before the connection is given back.
        override fun sendResponseHeaders(code: Int, length: Long) { turn.fresh(); turn.waiting(Doing.FORM, 1, { 1 }) { ex.sendResponseHeaders(code, length) } }
        override fun close() = turn.closing { ex.close() }

        private inner class In(val from: InputStream, val what: Doing, val step: Int) : InputStream() {
            override fun read(): Int = turn.waiting(what, step, { 1 }) { from.read() }
            override fun read(b: ByteArray, off: Int, len: Int): Int = turn.waiting(what, step, { maxOf(0, it) }) { from.read(b, off, len) }
            override fun available(): Int = from.available()
            override fun close() = turn.waiting(what, step, { 0 }) { from.close() }
        }

        private inner class Out(val to: OutputStream) : OutputStream() {
            override fun write(b: Int) = turn.waiting(Doing.ANSWER, 1, { 1 }) { to.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                var at = off
                val end = off + len
                while (at < end) {
                    val n = minOf(PagesLimits.ANSWER_STEP, end - at)
                    turn.waiting(Doing.ANSWER, 1, { 1 }) { to.write(b, at, n) }
                    at += n
                }
            }
            override fun flush() = turn.waiting(Doing.ANSWER, 1, { 1 }) { to.flush() }
            override fun close() = turn.waiting(Doing.ANSWER, 1, { 1 }) { to.close() }
        }
    }

    /** One small thread looks at every pool of the process; the pools that ended are let go. */
    private object Clock {
        private val pools = ConcurrentHashMap.newKeySet<PagesPool>()
        private var thread: Thread? = null
        @Volatile private var everyMs = 1_000L

        @Synchronized fun watch(p: PagesPool, ms: Long) {
            pools += p
            everyMs = minOf(everyMs, ms)
            if (thread?.isAlive == true) return
            thread = Thread({
                while (true) {
                    runCatching { Thread.sleep(everyMs) }
                    pools.removeIf { it.isShutdown }
                    pools.forEach { runCatching { it.look() } }
                }
            }, "pages-limits").apply { isDaemon = true; start() }
        }
    }

    companion object {
        /** A server for the pages on [address], its threads and its [handler] in place, not started. */
        fun server(address: InetSocketAddress, pool: PagesPool, handler: HttpHandler): HttpServer {
            // Read once, by the first server of the process. Far above any real use: a flood ends here, not at the computer's open files.
            if (System.getProperty(MAX_CONNECTIONS) == null) System.setProperty(MAX_CONNECTIONS, "1000")
            return HttpServer.create(address, 0).apply { executor = pool; createContext("/", pool.timed(handler)) }
        }
        private const val MAX_CONNECTIONS = "jdk.httpserver.maxConnections"
    }
}

/** An exchange that passes everything on to [ex], for the ones that change one thing. */
internal abstract class PassedExchange(private val ex: HttpExchange) : HttpExchange() {
    override fun getRequestHeaders(): Headers = ex.requestHeaders
    override fun getResponseHeaders(): Headers = ex.responseHeaders
    override fun getRequestURI(): URI = ex.requestURI
    override fun getRequestMethod(): String = ex.requestMethod
    override fun getHttpContext(): HttpContext = ex.httpContext
    override fun close() = ex.close()
    override fun getRequestBody(): InputStream = ex.requestBody
    override fun getResponseBody(): OutputStream = ex.responseBody
    override fun sendResponseHeaders(code: Int, length: Long) = ex.sendResponseHeaders(code, length)
    override fun getRemoteAddress(): InetSocketAddress? = ex.remoteAddress
    override fun getResponseCode(): Int = ex.responseCode
    override fun getLocalAddress(): InetSocketAddress = ex.localAddress
    override fun getProtocol(): String = ex.protocol
    override fun getAttribute(name: String): Any? = ex.getAttribute(name)
    override fun setAttribute(name: String, value: Any?) = ex.setAttribute(name, value)
    override fun setStreams(i: InputStream?, o: OutputStream?) = ex.setStreams(i, o)
    override fun getPrincipal(): HttpPrincipal? = ex.principal
}
