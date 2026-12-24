@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlin.reflect.KClass
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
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
object Monitor {
    private val mutex = nativeHeap.alloc<pthread_mutex_t>().also { m ->
        val kind = nativeHeap.alloc<pthread_mutexattr_t>()
        pthread_mutexattr_init(kind.ptr)
        pthread_mutexattr_settype(kind.ptr, PTHREAD_MUTEX_RECURSIVE.convert())
        pthread_mutex_init(m.ptr, kind.ptr)
    }
    fun enter() { pthread_mutex_lock(mutex.ptr) }
    fun exit() { pthread_mutex_unlock(mutex.ptr) }
}

/** [block] with nobody else in a `synchronized` of the engine: for the code outside this module. */
fun alone(block: () -> Unit) { Monitor.enter(); try { block() } finally { Monitor.exit() } }

/** What the engine asks of a Java class: its name, and a file packed next to it. */
class JvmClass<out T>(private val k: KClass<*>) {
    val simpleName: String get() = k.simpleName.orEmpty()
    fun isInstance(x: Any?): Boolean = k.isInstance(x)
    val name: String get() = k.qualifiedName.orEmpty()
    val classLoader: java.lang.ClassLoader get() = java.lang.ClassLoader
    fun getResource(path: String): java.io.File? = resource(path.trimStart('/'))?.takeIf { it.isFile }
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

/** A date by a pattern (yyyy MM MMM MMMM dd EEE HH mm ss 'text'), written with the names of [language] and read with the English ones. */
internal object Dates {
    class Parts(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int)
    fun parts(ms: Long): Parts = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).let { z ->
        val d = z.toLocalDate(); val t = z.toLocalTime()
        Parts(d.year, d.monthValue, d.dayOfMonth, t.hour, t.minute, t.second)
    }
    private val PIECE = Regex("'([^']*)'|([A-Za-z])\\2*")
    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    private fun names(days: Boolean, short: Boolean, language: String): List<String> =
        if (language.isEmpty() || language.startsWith("en")) (if (days) DAYS else MONTHS).map { if (short) it.take(3) else it } else calendarNames(days, short, language)
    fun dayName(d: Int, short: Boolean, language: String): String = names(true, short, language)[d]

    fun format(pattern: String, p: Parts, language: String = "en"): String = PIECE.replace(pattern) { m ->
        val letters = m.value
        fun number(n: Int) = n.toString().padStart(letters.length, '0')
        when (letters[0]) {
            '\'' -> m.groupValues[1]
            'y' -> number(p.year).let { if (letters.length == 2) it.takeLast(2) else it }
            'M' -> if (letters.length > 2) names(false, letters.length == 3, language)[p.month - 1] else number(p.month)
            'd' -> number(p.day)
            'E' -> names(true, letters.length < 4, language)[java.time.LocalDate.of(p.year, p.month, p.day).dayOfWeek.ordinal]
            'H' -> number(p.hour)
            'm' -> number(p.minute)
            's' -> number(p.second)
            else -> daScrivere("dates by the pattern $pattern")
        }
    }

    fun read(text: String, pattern: String): Parts {
        val found = HashMap<Char, String>()
        var at = 0; var last = 0
        fun plain(s: String) { if (!text.startsWith(s, at)) throw java.time.format.DateTimeParseException("not a date by $pattern: $text"); at += s.length }
        for (m in PIECE.findAll(pattern)) {
            plain(pattern.substring(last, m.range.first)); last = m.range.last + 1
            val k = m.value[0]
            if (k == '\'') { plain(m.groupValues[1]); continue }
            val word = m.value.length > 2 && k in "ME"
            val most = if (word) 9 else maxOf(m.value.length, 2)
            val v = text.drop(at).take(most).takeWhile { if (word) it.isLetter() else it in '0'..'9' }
            if (v.isEmpty()) throw java.time.format.DateTimeParseException("not a date by $pattern: $text")
            found[k] = if (word && k == 'M') (MONTHS.indexOfFirst { if (m.value.length > 3) it == v else it.take(3) == v } + 1).toString() else v
            at += v.length
        }
        plain(pattern.substring(last))
        if (at != text.length) throw java.time.format.DateTimeParseException("not a date by $pattern: $text")
        fun n(k: Char) = found[k]?.toIntOrNull() ?: 0
        return Parts(n('y'), n('M'), n('d'), n('H'), n('m'), n('s'))
    }
}
