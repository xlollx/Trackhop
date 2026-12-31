@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios.prova

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socklen_tVar

/** Listens and never accepts, its queue already full. */
class FullServer {
    private val fd = platform.posix.socket(platform.posix.AF_INET, platform.posix.SOCK_STREAM.convert(), 0)
    val port: Int = memScoped {
        val a = alloc<sockaddr_in>(); platform.posix.memset(a.ptr, 0, sizeOf<sockaddr_in>().convert())
        a.sin_family = platform.posix.AF_INET.convert(); a.sin_addr.s_addr = 0x0100007Fu
        check(platform.posix.bind(fd, a.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) == 0)
        check(platform.posix.listen(fd, 0) == 0)
        val n = alloc<socklen_tVar>(); n.value = sizeOf<sockaddr_in>().convert()
        platform.posix.getsockname(fd, a.ptr.reinterpret<sockaddr>(), n.ptr)
        val p = a.sin_port.toInt(); ((p and 0xFF) shl 8) or (p shr 8)
    }
    private val waiting = ArrayList<Int>()
    init { for (i in 1..4) try { waiting += com.xlollx.songport.ios.Sockets.connect("127.0.0.1", port, 200) } catch (e: java.io.IOException) { break } }
    fun close() { waiting.forEach { platform.posix.close(it) }; platform.posix.close(fd) }
}
