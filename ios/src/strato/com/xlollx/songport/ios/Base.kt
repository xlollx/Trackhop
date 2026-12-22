@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlin.reflect.KClass
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.posix.PTHREAD_MUTEX_RECURSIVE
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_mutexattr_init
import platform.posix.pthread_mutexattr_settype
import platform.posix.pthread_mutexattr_t

/**
 * A body still to be written (IP1: network; IP2: files, time, ciphers, text). The signature is there so that the engine's
 * files can be compiled and measured; called, it fails out loud. `grep -c daScrivere` is what is left.
 */
internal fun daScrivere(what: String): Nothing = throw NotImplementedError("iPhone: $what is not written yet")

/**
 * `synchronized(x)` of the JVM, which has a lock in every object: here one lock for all of them, that the
 * thread holding it can take again. Correct (whoever is inside is alone) and slower where many wait.
 */
@PublishedApi internal object Monitor {
    private val mutex = nativeHeap.alloc<pthread_mutex_t>().also { m ->
        val kind = nativeHeap.alloc<pthread_mutexattr_t>()
        pthread_mutexattr_init(kind.ptr)
        pthread_mutexattr_settype(kind.ptr, PTHREAD_MUTEX_RECURSIVE.convert())
        pthread_mutex_init(m.ptr, kind.ptr)
    }
    fun enter() { pthread_mutex_lock(mutex.ptr) }
    fun exit() { pthread_mutex_unlock(mutex.ptr) }
}

/** What the engine asks of a Java class: its name, and a file packed next to it. */
class JvmClass(private val k: KClass<*>) {
    val simpleName: String get() = k.simpleName.orEmpty()
    val name: String get() = k.qualifiedName.orEmpty()
    fun getResourceAsStream(path: String): java.io.InputStream? = resource(path.trimStart('/'))?.takeIf { it.isFile }?.inputStream()
}

/** `String.format`, as far as the engine uses it: %s %d %x %f with width, zeros and decimals, %%. */
object Formats {
    private val SPEC = Regex("%(?:(\\d+)\\$)?([-0,+ ]*)(\\d+)?(?:\\.(\\d+))?([sdxXfc%])")
    fun format(text: String, args: Array<out Any?>): String {
        var next = 0
        return SPEC.replace(text) { m ->
            val (at, flags, width, digits, kind) = m.destructured
            if (kind == "%") return@replace "%"
            val v = args[if (at.isEmpty()) next++ else at.toInt() - 1]
            val s = when (kind) {
                "d" -> v.toString()
                "x", "X" -> when (v) {
                    is Byte -> v.toUByte().toString(16)
                    is Int -> v.toUInt().toString(16)
                    is Long -> v.toULong().toString(16)
                    else -> v.toString()
                }.let { if (kind == "X") it.uppercase() else it }
                "f" -> decimals((v as Number).toDouble(), if (digits.isEmpty()) 6 else digits.toInt())
                else -> v.toString()
            }
            val w = if (width.isEmpty()) 0 else width.toInt()
            when {
                '-' in flags -> s.padEnd(w)
                '0' in flags && s.startsWith("-") -> "-" + s.drop(1).padStart(w - 1, '0')
                '0' in flags -> s.padStart(w, '0')
                else -> s.padStart(w)
            }
        }
    }
    private fun decimals(v: Double, n: Int): String {
        var unit = 1L; repeat(n) { unit *= 10 }
        val r = kotlin.math.round(kotlin.math.abs(v) * unit).toLong()
        return (if (v < 0 && r != 0L) "-" else "") + (r / unit) + if (n == 0) "" else "." + (r % unit).toString().padStart(n, '0')
    }
}

fun codePointAt(s: String, i: Int): Int {
    val c = s[i]
    return if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00) else c.code
}

fun codePointsOf(s: String): IntArray {
    val out = ArrayList<Int>(s.length); var i = 0
    while (i < s.length) { val cp = codePointAt(s, i); out += cp; i += if (cp > 0xFFFF) 2 else 1 }
    return out.toIntArray()
}

/** A date by a pattern of digits (yyyy MM dd HH mm ss) in the phone's time zone; one with names in it is still to write. */
internal object Dates {
    class Parts(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int)
    fun parts(ms: Long): Parts = kotlinx.cinterop.memScoped {
        val t = alloc<platform.posix.time_tVar>(); t.value = ms.floorDiv(1000L).convert()
        val l = alloc<platform.posix.tm>()
        platform.posix.localtime_r(t.ptr, l.ptr)
        Parts(l.tm_year + 1900, l.tm_mon + 1, l.tm_mday, l.tm_hour, l.tm_min, l.tm_sec)
    }
    private val PIECE = Regex("'([^']*)'|([A-Za-z])\\2*")
    fun format(pattern: String, p: Parts): String = PIECE.replace(pattern) { m ->
        val letters = m.value
        when (letters[0]) {
            '\'' -> m.groupValues[1]
            'y' -> p.year.toString().padStart(letters.length, '0').let { if (letters.length == 2) it.takeLast(2) else it }
            'M' -> if (letters.length > 2) daScrivere("dates by the pattern $pattern (NSDateFormatter)") else p.month.toString().padStart(letters.length, '0')
            'd' -> p.day.toString().padStart(letters.length, '0')
            'H' -> p.hour.toString().padStart(letters.length, '0')
            'm' -> p.minute.toString().padStart(letters.length, '0')
            's' -> p.second.toString().padStart(letters.length, '0')
            else -> daScrivere("dates by the pattern $pattern (NSDateFormatter)")
        }
    }
}
