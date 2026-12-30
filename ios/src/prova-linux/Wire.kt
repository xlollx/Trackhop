@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package okhttp3

import com.xlollx.songport.ios.Sockets
import java.io.ByteArrayOutputStream
import java.io.IOException

/** HTTP/1.1 on the system's sockets, one connection for each call. Only to run the engine's tests here: no https, not in the app. */
internal val wire: Wire = object : Wire {
    // A server that closes while we write is an error to report, not a signal that ends the program.
    init { platform.posix.signal(platform.posix.SIGPIPE, platform.posix.SIG_IGN) }

    /** A radio's answer: one connection, HTTP/1.0, the body as it comes. */
    override fun listen(request: Request, limits: Limits): Response {
        val url = request.url
        if (url.isHttps) throw IOException("the trial on Linux has no https")
        val fd = Sockets.connect(url.host, url.port, limits.connect)
        try {
            Sockets.write(fd, ("GET ${url.encodedPath}${url.encodedQuery?.let { "?$it" }.orEmpty()} HTTP/1.0\r\nHost: ${url.host}:${url.port}\r\n" + request.headers.joinToString("") { (k, v) -> "$k: $v\r\n" } + "\r\n").encodeToByteArray(), limits.write)
            val input = Input { b -> Sockets.read(fd, b, limits.read) }
            val status = (input.line() ?: throw IOException("unexpected end of stream")).split(' ', limit = 3)
            val headers = Headers.Builder().apply { while (true) { val l = input.line() ?: break; if (l.isEmpty()) break; add(l.substringBefore(':'), l.substringAfter(':')) } }.build()
            return Response(request, status[1].toInt(), headers, ResponseBody(okio.Buffer(), object : java.io.InputStream() {
                private var open = true
                override fun read(): Int = input.next()
                override fun close() { if (open) { open = false; Sockets.close(fd) } }
            }))
        } catch (e: IOException) { Sockets.close(fd); throw e }
    }

    override fun send(request: Request, body: ByteArray?, limits: Limits): Response {
        val url = request.url
        if (url.isHttps) throw IOException("the trial on Linux has no https")
        val fd = Sockets.connect(url.host, url.port, limits.connect)
        try {
            val own = request.headers
            val zip = own["Accept-Encoding"] == null && own["Range"] == null
            Sockets.write(fd, buildString {
                append(request.method).append(' ').append(url.encodedPath); url.encodedQuery?.let { append('?').append(it) }; append(" HTTP/1.1\r\n")
                if (own["Host"] == null) append("Host: ").append(if (':' in url.host) "[${url.host}]" else url.host).append(if (url.port == 80) "" else ":${url.port}").append("\r\n")
                if (body != null) append("Content-Length: ${body.size}\r\n")
                for ((k, v) in own) if (!k.equals("Content-Length", true)) append(k).append(": ").append(v).append("\r\n")
                if (zip) append("Accept-Encoding: gzip\r\n")
                append("Connection: close\r\n\r\n")
            }.encodeToByteArray() + (body ?: ByteArray(0)), limits.write)
            val end = if (limits.call == 0L) Long.MAX_VALUE else System.nanoTime() / 1_000_000 + limits.call
            val input = Input { b ->
                val left = end - System.nanoTime() / 1_000_000
                if (left <= 0) throw java.io.InterruptedIOException("timeout")
                Sockets.read(fd, b, if (limits.read == 0L && end == Long.MAX_VALUE) 0 else minOf(limits.read.takeIf { it > 0 } ?: left, left))
            }
            var status: List<String>; var headers: Headers
            do {
                status = (input.line() ?: throw IOException("unexpected end of stream")).split(' ', limit = 3)
                if (!status[0].startsWith("HTTP/1.")) throw java.net.ProtocolException("Unexpected status line")
                headers = Headers.Builder().apply { while (true) { val l = input.line() ?: throw IOException("unexpected end of stream"); if (l.isEmpty()) break; add(l.substringBefore(':'), l.substringAfter(':')) } }.build()
            } while (status[1].startsWith("1"))
            val code = status[1].toInt()
            val size = headers["Content-Length"]?.toIntOrNull()
            var bytes = when {
                request.method == "HEAD" || code == 204 || code == 304 -> ByteArray(0)
                headers["Transfer-Encoding"].equals("chunked", true) -> ByteArrayOutputStream().also { out ->
                    while (true) { val n = (input.line() ?: throw IOException("unexpected end of stream")).substringBefore(';').trim().toInt(16); if (n == 0) break; out.write(input.exactly(n)); input.line() }
                }.toByteArray()
                size != null -> input.exactly(size)
                else -> input.rest()
            }
            if (zip && headers["Content-Encoding"].equals("gzip", true)) {
                if (bytes.isNotEmpty()) bytes = java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(bytes)).use { it.readBytes() }
                headers = headers.newBuilder().removeAll("Content-Encoding").removeAll("Content-Length").build()
            }
            return Response(request, code, headers, ResponseBody(okio.Buffer().also { it.write(bytes) }))
        } finally { Sockets.close(fd) }
    }
}

private typealias System = java.lang.System

/** The bytes of a connection, by lines or by count. */
private class Input(private val more: (ByteArray) -> Int) {
    private val b = ByteArray(16 * 1024); private var at = 0; private var to = 0
    fun next(): Int { if (at == to) { at = 0; to = more(b).coerceAtLeast(0); if (to == 0) return -1 }; return b[at++].toInt() and 0xFF }
    fun line(): String? { val o = ByteArrayOutputStream(); while (true) { val c = next(); if (c < 0) return if (o.size() == 0) null else o.toByteArray().decodeToString(); if (c == '\n'.code) return o.toByteArray().decodeToString().removeSuffix("\r"); o.write(c) } }
    fun exactly(n: Int): ByteArray { val o = ByteArrayOutputStream(n); while (o.size() < n) { if (at == to) { val c = next(); if (c < 0) throw IOException("unexpected end of stream"); at-- }; val k = minOf(to - at, n - o.size()); o.write(b, at, k); at += k }; return o.toByteArray() }
    fun rest(): ByteArray { val o = ByteArrayOutputStream(); while (true) { if (at == to) { if (next() < 0) return o.toByteArray(); at-- }; o.write(b, at, to - at); at = to } }
}
