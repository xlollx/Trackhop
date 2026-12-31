// The two local servers the engine's tests use (OkHttp's MockWebServer, the JDK's HttpServer), on one small one made of
// sockets: the tests stay as they are.
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)

package com.xlollx.songport.ios.prova

import com.xlollx.songport.ios.Sockets
import kotlin.native.concurrent.Worker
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

class Asked(val method: String, val target: String, val headers: List<Pair<String, String>>, val body: ByteArray, val host: String)
/** [body] null: the connection closes with no answer. */
class Given(val code: Int, val headers: List<Pair<String, String>>, val body: ByteArray?)

private fun swapped(p: Int) = ((p and 0xFF) shl 8) or (p shr 8 and 0xFF)

/** Answers each connection once and closes it; one at a time when [inTurn]. Both 127.0.0.1 and "localhost" reach it. */
class SmallServer(wanted: Int, private val inTurn: Boolean, private val answer: (Asked) -> Given) {
    private val fd = platform.posix.socket(AF_INET, SOCK_STREAM.convert(), 0)
    val port: Int
    private val open = java.util.concurrent.atomic.AtomicBoolean(true)
    init {
        platform.posix.signal(platform.posix.SIGPIPE, platform.posix.SIG_IGN)
        port = memScoped {
            val yes = alloc<IntVar>(); yes.value = 1
            platform.posix.setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, yes.ptr, sizeOf<IntVar>().convert())
            val a = alloc<sockaddr_in>()
            platform.posix.memset(a.ptr, 0, sizeOf<sockaddr_in>().convert())
            a.sin_family = AF_INET.convert(); a.sin_port = swapped(wanted).convert(); a.sin_addr.s_addr = 0x0100007Fu
            check(platform.posix.bind(fd, a.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) == 0) { "bind" }
            val n = alloc<socklen_tVar>(); n.value = sizeOf<sockaddr_in>().convert()
            platform.posix.getsockname(fd, a.ptr.reinterpret<sockaddr>(), n.ptr)
            swapped(a.sin_port.toInt())
        }
        check(platform.posix.listen(fd, 64) == 0) { "listen" }
    }
    private val door = Worker.start()

    fun start() {
        door.executeAfter(0) {
            while (open.get()) {
                if (!Sockets.ready(fd, platform.posix.POLLIN.toInt(), 20)) continue
                val c = platform.posix.accept(fd, null, null)
                if (c < 0) continue
                if (inTurn) serve(c) else Worker.start().run { executeAfter(0) { serve(c) }; requestTermination() }
            }
            Sockets.close(fd)
        }
    }
    fun stop() { if (open.compareAndSet(true, false)) door.requestTermination().result }

    private fun serve(c: Int) {
        try {
            var got = ByteArray(0); val b = ByteArray(16 * 1024)
            fun more(): Boolean { val n = Sockets.read(c, b, 5_000); if (n > 0) got += b.copyOf(n); return n > 0 }
            fun cut(): Int { for (i in 0..got.size - 4) if (got[i] == CR && got[i + 1] == LF && got[i + 2] == CR && got[i + 3] == LF) return i; return -1 }
            while (cut() < 0) if (!more()) return
            val lines = got.decodeToString(0, cut()).split("\r\n"); val from = cut() + 4
            val headers = lines.drop(1).map { it.substringBefore(':') to it.substringAfter(':').trim() }
            fun header(n: String) = headers.firstOrNull { it.first.equals(n, true) }?.second
            val size = header("Content-Length")?.toInt() ?: 0
            while (got.size < from + size) if (!more()) return
            val (method, target) = lines[0].split(' ')
            val r = answer(Asked(method, target, headers, got.copyOfRange(from, from + size), header("Host") ?: "127.0.0.1:$port"))
            val body = r.body ?: return
            val head = "HTTP/1.1 ${r.code} OK\r\n" + r.headers.filter { !it.first.equals("Content-Length", true) }.joinToString("") { "${it.first}: ${it.second}\r\n" } + "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            Sockets.write(c, head.encodeToByteArray() + if (method == "HEAD") ByteArray(0) else body, 5_000)
        } catch (e: Throwable) { println("test server: $e") } finally { Sockets.close(c) }
    }
    private companion object { const val CR: Byte = 13; const val LF: Byte = 10 }
}
