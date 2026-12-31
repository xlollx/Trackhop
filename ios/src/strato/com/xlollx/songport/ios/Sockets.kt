@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import java.io.IOException
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.ECONNREFUSED
import platform.posix.EHOSTUNREACH
import platform.posix.EINPROGRESS
import platform.posix.ENETUNREACH
import platform.posix.ETIMEDOUT
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.addrinfo
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.getsockopt
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.strerror

/** The system's sockets, the same calls on an iPhone and on Linux. */
object Sockets {
    /** What the DNS says of [host], as raw addresses. */
    fun look(host: String): List<ByteArray> = found(host, 0) { a ->
        when (a.ai_family) {
            AF_INET -> a.ai_addr!!.reinterpret<ByteVar>().plus(4)!!.readBytes(4)
            AF_INET6 -> a.ai_addr!!.reinterpret<ByteVar>().plus(8)!!.readBytes(16)
            else -> null
        }
    }

    private fun <T : Any> found(host: String, port: Int, take: (addrinfo) -> T?): List<T> = memScoped {
        val hints = alloc<addrinfo>()
        platform.posix.memset(hints.ptr, 0, sizeOf<addrinfo>().convert())
        hints.ai_socktype = SOCK_STREAM.convert()
        val first = alloc<CPointerVar<addrinfo>>()
        if (getaddrinfo(host, port.toString(), hints.ptr, first.ptr) != 0) throw java.net.UnknownHostException("Unable to resolve host \"$host\"")
        try {
            generateSequence(first.value) { it.pointed.ai_next }.mapNotNull { take(it.pointed) }.toList()
        } finally { freeaddrinfo(first.value) }
    }

    /**
     * A connection to [host], within [ms] for all its addresses together (0: the system's own time): the socket. Refused,
     * no route, no such name and no answer in time are the exceptions the JVM has for them.
     */
    fun connect(host: String, port: Int, ms: Long): Int {
        val start = java.lang.System.nanoTime()
        var why: IOException? = null
        val open = found(host, port) { a ->
            if (why is Opened) return@found null
            val fd = socket(a.ai_family, a.ai_socktype, a.ai_protocol)
            if (fd < 0) return@found null
            val flags = fcntl(fd, F_GETFL, 0)
            fcntl(fd, F_SETFL, flags or O_NONBLOCK)
            var e = if (platform.posix.connect(fd, a.ai_addr, a.ai_addrlen) == 0) 0 else errno
            if (e == EINPROGRESS) {
                val left = if (ms == 0L) -1 else (ms - (java.lang.System.nanoTime() - start) / 1_000_000).coerceAtLeast(0)
                e = if (ready(fd, POLLOUT.toInt(), left)) error(fd) else ETIMEDOUT
            }
            if (e == 0) { fcntl(fd, F_SETFL, flags); why = Opened(); return@found fd }
            platform.posix.close(fd)
            val text = "Failed to connect to $host:$port"
            why = when (e) {
                ECONNREFUSED -> java.net.ConnectException("$text: connection refused")
                ETIMEDOUT -> java.net.SocketTimeoutException("connect timed out")
                EHOSTUNREACH, ENETUNREACH -> java.net.NoRouteToHostException("$text: no route to host")
                else -> java.net.ConnectException("$text: ${strerror(e)?.toKString()}")
            }
            null
        }
        return open.firstOrNull() ?: throw why ?: java.net.ConnectException("Failed to connect to $host:$port")
    }
    private class Opened : IOException()

    /** Waits until [fd] can be read or written ([what]); false when [ms] pass first (-1: no limit). */
    fun ready(fd: Int, what: Int, ms: Long): Boolean = memScoped {
        val p = alloc<pollfd>(); p.fd = fd; p.events = what.convert(); p.revents = 0
        val end = java.lang.System.nanoTime() + ms * 1_000_000
        while (true) {
            val left = if (ms < 0) -1 else ((end - java.lang.System.nanoTime() + 999_999) / 1_000_000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            val n = poll(p.ptr, 1u.convert(), left)
            if (n > 0) return@memScoped true
            if (n == 0) return@memScoped false
            if (errno != platform.posix.EINTR) return@memScoped true // The read or write that follows says what is wrong.
        }
        @Suppress("UNREACHABLE_CODE") false
    }

    private fun error(fd: Int): Int = memScoped {
        val e = alloc<IntVar>(); val n = alloc<socklen_tVar>(); n.value = sizeOf<IntVar>().convert()
        getsockopt(fd, SOL_SOCKET, SO_ERROR, e.ptr, n.ptr); e.value
    }

    /** Bytes read into [b]; -1 at the end of the stream. Nothing for [ms] (0: no limit): a timeout. */
    fun read(fd: Int, b: ByteArray, ms: Long): Int {
        if (!ready(fd, POLLIN.toInt(), if (ms == 0L) -1 else ms)) throw java.net.SocketTimeoutException("timeout")
        val n = b.usePinned { platform.posix.recv(fd, it.addressOf(0), b.size.convert(), 0) }.toInt()
        if (n < 0) throw java.net.SocketException(strerror(errno)?.toKString())
        return if (n == 0) -1 else n
    }

    fun write(fd: Int, b: ByteArray, ms: Long) {
        var at = 0
        while (at < b.size) {
            if (!ready(fd, POLLOUT.toInt(), if (ms == 0L) -1 else ms)) throw java.net.SocketTimeoutException("timeout")
            val n = b.usePinned { platform.posix.send(fd, it.addressOf(at), (b.size - at).convert(), 0) }.toInt()
            if (n < 0) throw java.net.SocketException(strerror(errno)?.toKString())
            at += n
        }
    }
    fun close(fd: Int) { platform.posix.close(fd) }

    /** Listens on this phone's own address only: the socket and its port ([port] 0: any that is free). */
    fun listen(port: Int, waiting: Int): Pair<Int, Int> = memScoped {
        fun swapped(n: Int) = (n and 0xFF shl 8) or (n shr 8 and 0xFF)
        val s = socket(AF_INET, SOCK_STREAM.convert(), 0)
        val yes = alloc<IntVar>(); yes.value = 1
        platform.posix.setsockopt(s, SOL_SOCKET, platform.posix.SO_REUSEADDR, yes.ptr, sizeOf<IntVar>().convert())
        val a = alloc<sockaddr_in>()
        platform.posix.memset(a.ptr, 0, sizeOf<sockaddr_in>().convert())
        a.sin_family = AF_INET.convert(); a.sin_port = swapped(port).convert(); a.sin_addr.s_addr = 0x0100007Fu
        if (platform.posix.bind(s, a.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) != 0 || platform.posix.listen(s, waiting) != 0) {
            close(s); throw java.net.BindException("Address already in use: $port")
        }
        val n = alloc<socklen_tVar>(); n.value = sizeOf<sockaddr_in>().convert()
        platform.posix.getsockname(s, a.ptr.reinterpret<sockaddr>(), n.ptr)
        s to swapped(a.sin_port.toInt())
    }
    /** Closed so that the other side reads the whole answer first: what it still sends is let through and dropped, for a moment. */
    fun finish(fd: Int) {
        platform.posix.shutdown(fd, platform.posix.SHUT_WR)
        val b = ByteArray(16 * 1024); val end = java.lang.System.nanoTime() + 500_000_000
        runCatching { while (java.lang.System.nanoTime() < end && read(fd, b, 200) > 0) Unit }
        close(fd)
    }

    private val answered = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * NSURLSession has no time limit for the connection alone, and the engine needs one: an address at home answers in
     * [ms] or the other one is tried ([com.xlollx.songport.net.ServerAddresses]). So a connection is opened and closed
     * first, nothing sent on it. An address that answered in the last half minute is not tried again.
     */
    fun probe(host: String, port: Int, ms: Long) {
        val now = java.lang.System.nanoTime() / 1_000_000; val key = "$host:$port"
        if (answered[key]?.let { now - it < 30_000 } == true) return
        answered.remove(key)
        close(connect(host, port, ms))
        answered[key] = now
    }
    /** [host] failed after all: asked again the next time. */
    fun forget(host: String, port: Int) { answered.remove("$host:$port") }
}

/**
 * [url] with nothing in it that Apple's URL does not take: given one such letter ("filter[query]=a%20b" has two) it writes the
 * whole address again, and what was written already twice ("a%2520b"): TIDAL was asked for songs nobody has.
 */
fun strict(url: String): String {
    val path = url.indexOf('/', url.indexOf("://") + 3).let { if (it < 0) url.length else it }
    return url.substring(0, path) + buildString {
        for ((i, c) in url.substring(path).withIndex()) {
            val hex = c == '%' && url.length >= path + i + 3 && url.substring(path + i + 1, path + i + 3).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            if (c in "[]{}|\\^`\"<> " || c == '%' && !hex) append('%').append(c.code.toString(16).uppercase()) else append(c)
        }
    }
}

/**
 * An error of NSURLSession (NSURLErrorDomain) on [host] as the exception OkHttp has for it, with OkHttp's own words: the
 * engine reads them too ([com.xlollx.songport.net.NetError]), and the system's are in the phone's language. Here, not in
 * src/ios, so that Linux can test it.
 */
fun failure(code: Long, host: String): IOException = when (code) {
    -1001L -> java.net.SocketTimeoutException("timeout") // Not known whether anything was sent: never "connect …".
    -1003L, -1006L -> java.net.UnknownHostException("Unable to resolve host \"$host\"")
    // No network at all: on Android the name does not resolve.
    -1009L, -1018L, -1019L, -1020L -> java.net.UnknownHostException("Unable to resolve host \"$host\": no internet connection")
    -1004L -> java.net.ConnectException("Failed to connect to $host")
    -1005L -> IOException("unexpected end of stream on $host")
    -1007L, -1010L -> java.net.ProtocolException("Too many redirects")
    -1201L, -1202L, -1203L, -1204L -> "the certificate of $host is refused ($code)".let { javax.net.ssl.SSLHandshakeException(it, java.security.cert.CertificateException(it)) } // As Java: nothing was sent, and why is in the cause.
    -1200L, -1205L, -1206L -> javax.net.ssl.SSLHandshakeException("the secure connection to $host failed ($code)")
    -1022L -> java.net.ProtocolException("the app may not use http here (App Transport Security)")
    else -> IOException("the request to $host failed ($code)")
}
