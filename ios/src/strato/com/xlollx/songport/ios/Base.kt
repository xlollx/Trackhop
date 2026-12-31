@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlin.native.identityHashCode
import kotlin.reflect.KClass

/**
 * A body still to be written (IP1: network; IP2: files, time, ciphers, text). The signature is there so that the engine's
 * files can be compiled and measured; called, it fails out loud. `grep -c daScrivere` is what is left.
 */
internal fun daScrivere(what: String): Nothing = throw NotImplementedError("iPhone: $what is not written yet")

/** A lock of its own for what the layer keeps, that the thread holding it can take again. */
typealias Lock = kotlinx.atomicfu.locks.ReentrantLock
fun newLock(): Lock = kotlinx.atomicfu.locks.reentrantLock()
inline fun <R> Lock.alone(block: () -> R): R { lock(); try { return block() } finally { unlock() } }

/**
 * `synchronized(x)` of the JVM, which has a lock in every object. Here an object has one only while somebody holds it or
 * waits for it, in a table by identity. One lock for all of them (as it was at first) is not the same thing: who held one
 * while it asked a server something stopped every page of the app, and for good when the answer needed another.
 */
object Monitor {
    private class Held { val lock = newLock(); var users = 0 }
    private class Same(private val o: Any) {
        override fun hashCode() = o.identityHashCode()
        override fun equals(other: Any?) = other is Same && other.o === o
    }
    private val gate = newLock()
    private val held = HashMap<Same, Held>()
    private val spare = ArrayList<Held>()

    fun enter(on: Any) {
        val h = gate.alone { held.getOrPut(Same(on)) { spare.removeLastOrNull() ?: Held() }.also { it.users++ } }
        h.lock.lock()
    }
    fun exit(on: Any) = gate.alone {
        val same = Same(on); val h = held.getValue(same)
        h.lock.unlock()
        if (--h.users == 0) { held.remove(same); if (spare.size < 32) spare += h }
    }
    inline fun <R> alone(on: Any, block: () -> R): R { enter(on); try { return block() } finally { exit(on) } }
}

/** What the engine asks of a Java class: its name, and a file packed next to it. */
class JvmClass<out T>(private val k: KClass<*>) {
    val simpleName: String get() = k.simpleName.orEmpty()
    fun isInstance(x: Any?): Boolean = k.isInstance(x)
    val name: String get() = k.qualifiedName.orEmpty()
    val classLoader: java.lang.ClassLoader get() = java.lang.ClassLoader
    fun getResource(path: String): java.io.File? = resource(path.trimStart('/'))?.takeIf { it.exists() }
    fun getResourceAsStream(path: String): java.io.InputStream? = resource(path.trimStart('/'))?.takeIf { it.isFile }?.inputStream()
}

/** `String.format`, as far as the engine uses it: %s %d %x %f with width, zeros and decimals, %%. */
object Formats {
    /** 1234567.8 as 1,234,567.8: Java writes it as each country does, the engine asks for it in English. */
    private fun thousands(n: String): String {
        val sign = if (n.startsWith("-")) "-" else ""; val whole = n.removePrefix("-").substringBefore('.')
        return sign + whole.reversed().chunked(3).joinToString(",").reversed() + n.removePrefix("-").removePrefix(whole)
    }
    private val SPEC = Regex("%(?:(\\d+)\\$)?([-0,+ ]*)(\\d+)?(?:\\.(\\d+))?([sdxXfc%])")
    fun format(text: String, args: Array<out Any?>): String = format(text, args, null)
    /** [locale]: whose separators the numbers have, as Java writes them; null for the English ones. */
    fun format(text: String, args: Array<out Any?>, locale: java.util.Locale?): String {
        fun own(s: String): String = when (locale?.language) {
            "it", "de", "es", "pt", "tr" -> s.map { if (it == ',') '.' else if (it == '.') ',' else it }.joinToString("")
            "fr" -> s.map { if (it == ',') '\u202F' else if (it == '.') ',' else it }.joinToString("")
            "ru", "pl" -> s.map { if (it == ',') '\u00A0' else if (it == '.') ',' else it }.joinToString("")
            else -> s
        }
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
            }.let { if (',' in flags) thousands(it) else it }.let { if (kind == "d" && ',' in flags || kind == "f") own(it) else it }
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
    fun monthName(m: Int, short: Boolean, language: String): String = names(false, short, language)[m]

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
