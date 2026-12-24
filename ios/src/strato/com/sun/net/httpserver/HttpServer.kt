@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

// The JDK's own small web server, whose names the server's pages are written with, on the system's sockets. It listens on
// 127.0.0.1 whatever it is asked: on a phone nobody else may reach it.
package com.sun.net.httpserver

import com.xlollx.songport.ios.Sockets
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_REUSEADDR
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socklen_tVar

class Headers {
    private val all = ArrayList<Pair<String, String>>()
    fun add(name: String, value: String) { all += clean(name) to clean(value) }
    operator fun set(name: String, value: String) { all.removeAll { it.first.equals(name, true) }; add(name, value) }
    fun getFirst(name: String): String? = all.firstOrNull { it.first.equals(name, true) }?.second
    operator fun get(name: String): List<String>? = all.filter { it.first.equals(name, true) }.map { it.second }.ifEmpty { null }
    fun containsKey(name: String): Boolean = all.any { it.first.equals(name, true) }
    internal fun list(): List<Pair<String, String>> = all
    /** A line break inside a header would write another one: refused, as the JDK does. */
    private fun clean(s: String): String = s.also { if ('\r' in it || '\n' in it) throw IllegalArgumentException("line break in a header") }
}

/** An address asked for. For Kotlin the JDK's texts may or may not be null: here a part that is missing is an empty text. */
class RequestUri(private val whole: String) {
    private val u = java.net.URI(whole)
    val path: String = u.path.orEmpty(); val rawPath: String = u.rawPath.orEmpty()
    val query: String = u.query.orEmpty(); val rawQuery: String = u.rawQuery.orEmpty()
    override fun toString() = whole
}

fun interface HttpHandler { fun handle(ex: HttpExchange) }

class HttpExchange internal constructor(private val fd: Int, val requestMethod: String, target: String, val requestHeaders: Headers, early: ByteArray, private val port: Int) {
    val requestURI = RequestUri(target)
    val responseHeaders: Headers = Headers()
    val remoteAddress = InetSocketAddress(InetAddress.getLoopbackAddress(), 0)
    val localAddress = InetSocketAddress(InetAddress.getLoopbackAddress(), port)
    val requestBody: InputStream = Body(fd, early, requestHeaders.getFirst("Content-Length")?.trim()?.toLongOrNull() ?: 0)
    val responseBody: OutputStream = Answer()
    internal var code = 0
    private var left = 0L
    private var chunked = false
    private var closed = false

    /** [size] as the JDK: -1 no body, 0 a body of unknown length, else its length. */
    fun sendResponseHeaders(c: Int, size: Long) {
        if (code != 0) throw IOException("headers already sent")
        code = c
        chunked = size == 0L
        left = if (size < 0) 0 else size
        val head = buildString {
            append("HTTP/1.1 ").append(c).append(' ').append(if (c in 200..399) "OK" else "Error").append("\r\n")
            for ((k, v) in responseHeaders.list()) if (!k.equals("Content-Length", true) && !k.equals("Connection", true)) append(k).append(": ").append(v).append("\r\n")
            if (chunked) append("Transfer-Encoding: chunked\r\n") else if (c != 204 && c != 304) append("Content-Length: ").append(left).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        Sockets.write(fd, head.encodeToByteArray(), WAIT)
    }
    fun close() {
        if (closed) return
        closed = true
        runCatching { responseBody.close() }
        Sockets.finish(fd)
    }

    private inner class Answer : OutputStream() {
        private var ended = false
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(bytes: ByteArray, at: Int, length: Int) {
            if (length == 0 || requestMethod.equals("HEAD", true)) return
            val piece = if (at == 0 && length == bytes.size) bytes else bytes.copyOfRange(at, at + length)
            if (chunked) { Sockets.write(fd, "${length.toString(16)}\r\n".encodeToByteArray() + piece + CRLF, WAIT); return }
            if (length > left) throw IOException("too many bytes to write")
            Sockets.write(fd, piece, WAIT); left -= length
        }
        override fun close() { if (!ended) { ended = true; if (chunked && code != 0 && !requestMethod.equals("HEAD", true)) Sockets.write(fd, "0\r\n\r\n".encodeToByteArray(), WAIT) } }
    }

    /** What follows the headers, read from the connection as it is asked for: a big file never stands whole in memory. */
    private class Body(private val fd: Int, private val early: ByteArray, size: Long) : InputStream() {
        private var left = size
        private var at = 0
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
        override fun read(into: ByteArray, at: Int, length: Int): Int {
            if (length == 0) return 0
            if (left <= 0) return -1
            val want = minOf(length.toLong(), left).toInt()
            if (this.at < early.size) {
                val n = minOf(want, early.size - this.at)
                early.copyInto(into, at, this.at, this.at + n); this.at += n; left -= n; return n
            }
            val b = ByteArray(minOf(want, 64 * 1024))
            val n = Sockets.read(fd, b, WAIT)
            if (n < 0) throw IOException("the request ended early")
            b.copyInto(into, at, 0, n); left -= n
            return n
        }
    }
    internal companion object { const val WAIT = 60_000L; val CRLF = "\r\n".encodeToByteArray() }
}

private fun swapped(p: Int) = ((p and 0xFF) shl 8) or (p shr 8 and 0xFF)

class HttpServer private constructor(private val wanted: Int) {
    private val doors = ArrayList<Pair<String, HttpHandler>>()
    private var fd = -1
    private var door: kotlin.native.concurrent.Worker? = null
    var executor: java.util.concurrent.ExecutorService? = null
    var address: InetSocketAddress
        private set
    init { platform.posix.signal(platform.posix.SIGPIPE, platform.posix.SIG_IGN); address = InetSocketAddress(InetAddress.getLoopbackAddress(), listen(wanted)) }

    private fun listen(port: Int): Int = memScoped {
        val s = platform.posix.socket(AF_INET, SOCK_STREAM.convert(), 0)
        val yes = alloc<IntVar>(); yes.value = 1
        platform.posix.setsockopt(s, SOL_SOCKET, SO_REUSEADDR, yes.ptr, sizeOf<IntVar>().convert())
        val a = alloc<sockaddr_in>()
        platform.posix.memset(a.ptr, 0, sizeOf<sockaddr_in>().convert())
        a.sin_family = AF_INET.convert(); a.sin_port = swapped(port).convert(); a.sin_addr.s_addr = 0x0100007Fu
        if (platform.posix.bind(s, a.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) != 0 || platform.posix.listen(s, 64) != 0) {
            Sockets.close(s); throw java.net.BindException("Address already in use: $port")
        }
        val n = alloc<socklen_tVar>(); n.value = sizeOf<sockaddr_in>().convert()
        platform.posix.getsockname(s, a.ptr.reinterpret<sockaddr>(), n.ptr)
        fd = s
        swapped(a.sin_port.toInt())
    }

    fun createContext(path: String, h: HttpHandler) { doors += path to h }
    fun removeContext(path: String) { doors.removeAll { it.first == path } }

    @OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
    fun start() {
        val mine = fd
        door = kotlin.native.concurrent.Worker.start(name = "pages").also { w ->
            w.executeAfter(0) {
                while (fd == mine) {
                    if (!Sockets.ready(mine, platform.posix.POLLIN.toInt(), 200)) continue
                    val c = platform.posix.accept(mine, null, null)
                    if (c < 0) { if (fd == mine) platform.posix.usleep(20_000u); continue }
                    val e = executor
                    if (e == null) serve(c) else runCatching { e.execute { serve(c) } }.onFailure { Sockets.close(c) }
                }
                Sockets.close(mine)
            }
        }
    }

    /**
     * iOS takes the listening socket away from an app it suspends, without a word. Called when the app comes back: the
     * same port, listened on again. A BindException when another program has it by now.
     */
    fun listenAgain() { stop(0); listen(address.port); start() }

    @OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
    fun stop(seconds: Int) { val w = door ?: return; door = null; fd = -1; w.requestTermination().result }

    private fun serve(c: Int) {
        try {
            var got = ByteArray(0); val b = ByteArray(16 * 1024); var end = -1
            while (end < 0) {
                val n = Sockets.read(c, b, 15_000); if (n <= 0) return Sockets.close(c)
                val from = (got.size - 3).coerceAtLeast(0)
                got += b.copyOf(n)
                for (i in from..got.size - 4) if (got[i] == CR && got[i + 1] == LF && got[i + 2] == CR && got[i + 3] == LF) { end = i; break }
                if (end < 0 && got.size > 256 * 1024) return Sockets.close(c)
            }
            val lines = got.decodeToString(0, end).split("\r\n")
            val first = lines[0].split(' ')
            if (first.size < 3) return Sockets.close(c)
            val headers = Headers().also { h -> lines.drop(1).filter { ':' in it }.forEach { h.add(it.substringBefore(':'), it.substringAfter(':').trim()) } }
            val ex = HttpExchange(c, first[0], first[1], headers, got.copyOfRange(end + 4, got.size), address.port)
            val h = doors.filter { ex.requestURI.rawPath.startsWith(it.first) }.maxByOrNull { it.first.length }?.second
            try {
                if (h == null) ex.sendResponseHeaders(404, -1) else h.handle(ex)
            } finally { ex.close() }
        } catch (e: Throwable) { Sockets.close(c) }
    }

    companion object {
        private const val CR: Byte = 13; private const val LF: Byte = 10
        fun create(at: InetSocketAddress, waiting: Int) = HttpServer(at.port)
        /** [port] when nobody listens on it, else another one that is free now. */
        fun free(port: Int): Int = try { tried(port) } catch (e: java.net.BindException) { tried(0) }
        private fun tried(port: Int): Int = HttpServer(port).run { Sockets.close(fd); address.port }
    }
}
