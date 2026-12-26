@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.lang.management

import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr

/** The processor's time of the thread that asks, in ns: other programs do not count in it. */
object ManagementFactory {
    fun getThreadMXBean() = this
    val currentThreadCpuTime: Long get() = memScoped {
        val t = alloc<platform.posix.timespec>()
        platform.posix.clock_gettime(platform.posix.CLOCK_THREAD_CPUTIME_ID.convert(), t.ptr)
        t.tv_sec * 1_000_000_000L + t.tv_nsec
    }
}
