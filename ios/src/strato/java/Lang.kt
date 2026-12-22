package java.lang

import com.xlollx.songport.ios.daScrivere
import kotlin.time.TimeSource

object System {
    private val start = TimeSource.Monotonic.markNow()
    fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
    private val properties = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun getProperty(name: String): String? = properties[name]
    fun setProperty(name: String, value: String): String? = properties.put(name, value)
    fun arraycopy(from: Any, at: Int, to: Any, toAt: Int, length: Int): Unit = when (from) {
        is ByteArray -> { from.copyInto(to as ByteArray, toAt, at, at + length); Unit }
        is CharArray -> { from.copyInto(to as CharArray, toAt, at, at + length); Unit }
        else -> daScrivere("arraycopy of this array")
    }
}

/** Only what makes the engine's executors: see [java.util.concurrent.Executors]. */
class Thread(val body: () -> Unit, val name: String = "") {
    var isDaemon: Boolean = false
    companion object {
        fun sleep(ms: Long) { platform.posix.usleep((ms * 1000).toUInt()) }
    }
}

class InterruptedException(message: String? = null) : Exception(message)

object Math {
    fun floorMod(a: Int, b: Int): Int = a.mod(b)
    fun floorMod(a: Long, b: Long): Long = a.mod(b)
    fun floorDiv(a: Int, b: Int): Int = a.floorDiv(b)
    fun floorDiv(a: Long, b: Long): Long = a.floorDiv(b)
    fun round(v: Double): Long = kotlin.math.floor(v + 0.5).toLong()
}

object Integer {
    fun toHexString(v: Int): String = v.toUInt().toString(16)
}

object Character {
    /** A property, so that `Character.UnicodeScript.HAN` is still written the same through an alias. */
    val UnicodeScript get() = Scripts
    fun isHighSurrogate(c: Char): Boolean = c.isHighSurrogate()
    fun isLowSurrogate(c: Char): Boolean = c.isLowSurrogate()
    fun isSurrogate(c: Char): Boolean = c.isSurrogate()
    fun isLetterOrDigit(c: Char): Boolean = c.isLetterOrDigit()
    fun isValidCodePoint(cp: Int): Boolean = cp in 0..0x10FFFF
    fun charCount(cp: Int): Int = if (cp > 0xFFFF) 2 else 1
    fun toChars(cp: Int): CharArray = if (cp <= 0xFFFF) charArrayOf(cp.toChar())
        else charArrayOf(((cp - 0x10000) shr 10).plus(0xD800).toChar(), ((cp - 0x10000) and 0x3FF).plus(0xDC00).toChar())
}

enum class Script { LATIN, GREEK, CYRILLIC, ARABIC, HEBREW, THAI, DEVANAGARI, HAN, HIRAGANA, KATAKANA, HANGUL, COMMON }

/** The writing system of a character, by its Unicode block (the ones the engine asks for). */
object Scripts {
    val LATIN = Script.LATIN; val GREEK = Script.GREEK; val CYRILLIC = Script.CYRILLIC; val ARABIC = Script.ARABIC
    val HEBREW = Script.HEBREW; val THAI = Script.THAI; val DEVANAGARI = Script.DEVANAGARI; val HAN = Script.HAN
    val HIRAGANA = Script.HIRAGANA; val KATAKANA = Script.KATAKANA; val HANGUL = Script.HANGUL
    fun of(cp: Int): Script = when (cp) {
        in 0x370..0x3FF, in 0x1F00..0x1FFF -> Script.GREEK
        in 0x400..0x52F, in 0x1C80..0x1C8F, in 0x2DE0..0x2DFF, in 0xA640..0xA69F -> Script.CYRILLIC
        in 0x591..0x5F4 -> Script.HEBREW
        in 0x600..0x6FF, in 0x750..0x77F, in 0x8A0..0x8FF, in 0xFB50..0xFDFF, in 0xFE70..0xFEFC -> Script.ARABIC
        in 0x900..0x97F -> Script.DEVANAGARI
        in 0xE01..0xE5B -> Script.THAI
        in 0x3041..0x309F -> Script.HIRAGANA
        in 0x30A1..0x30FF, in 0x31F0..0x31FF, in 0xFF66..0xFF9D -> Script.KATAKANA
        in 0x1100..0x11FF, in 0x3131..0x318E, in 0xAC00..0xD7A3 -> Script.HANGUL
        0x3005, 0x3007, in 0x2E80..0x2FD5, in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xF900..0xFAFF, in 0x20000..0x3FFFF -> Script.HAN
        in 0x41..0x5A, in 0x61..0x7A, 0xAA, 0xBA, in 0xC0..0xD6, in 0xD8..0xF6, in 0xF8..0x2B8, in 0x1E00..0x1EFF -> Script.LATIN
        else -> Script.COMMON
    }
}
