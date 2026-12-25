package java.nio.charset

import com.xlollx.songport.ios.Iconv
import java.nio.ByteBuffer
import java.nio.CharBuffer

class CharacterCodingException : java.io.IOException("malformed input")
class CodingErrorAction private constructor() { companion object { val REPLACE = CodingErrorAction(); val REPORT = CodingErrorAction() } }
class CoderResult(val isOverflow: Boolean, val isError: Boolean)

class UnsupportedCharsetException(name: String) : IllegalArgumentException(name)

class Charset private constructor(val name: String) {
    fun name(): String = name
    override fun equals(other: Any?): Boolean = other is Charset && other.name == name
    override fun hashCode(): Int = name.hashCode()
    override fun toString(): String = name
    fun encode(s: String): ByteArray = when (name) {
        "UTF-8" -> s.encodeToByteArray()
        "UTF-16LE" -> ByteArray(s.length * 2) { i -> (if (i % 2 == 0) s[i / 2].code else s[i / 2].code shr 8).toByte() }
        "UTF-16BE" -> ByteArray(s.length * 2) { i -> (if (i % 2 == 1) s[i / 2].code else s[i / 2].code shr 8).toByte() }
        "US-ASCII" -> ByteArray(s.length) { i -> (if (s[i].code < 128) s[i].code else '?'.code).toByte() }
        "ISO-8859-1" -> ByteArray(s.length) { i -> (if (s[i].code < 256) s[i].code else '?'.code).toByte() }
        "WINDOWS-1252" -> ByteArray(s.length) { i -> val c = s[i]; (if (c.code < 0x80 || c.code in 0xA0..0xFF) c.code else CP1252.indexOf(c).let { if (it < 0 || c == '\uFFFD') '?'.code else 0x80 + it }).toByte() }
        else -> Iconv.encode(name, s)
    }
    fun decode(b: ByteArray, at: Int = 0, length: Int = b.size): String = when (name) {
        "UTF-8" -> b.decodeToString(at, at + length)
        "UTF-16LE" -> CharArray(length / 2) { i -> ((b[at + 2 * i].toInt() and 0xFF) or ((b[at + 2 * i + 1].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "UTF-16BE" -> CharArray(length / 2) { i -> ((b[at + 2 * i + 1].toInt() and 0xFF) or ((b[at + 2 * i].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "US-ASCII" -> CharArray(length) { i -> b[at + i].toInt().let { if (it >= 0) it.toChar() else '\uFFFD' } }.concatToString()
        "ISO-8859-1" -> CharArray(length) { i -> (b[at + i].toInt() and 0xFF).toChar() }.concatToString()
        "WINDOWS-1252" -> CharArray(length) { i -> (b[at + i].toInt() and 0xFF).let { if (it in 0x80..0x9F) CP1252[it - 0x80] else it.toChar() } }.concatToString()
        else -> CharArray(length + 1).let { c -> val into = CharBuffer.wrap(c, 0, c.size); newDecoder().onMalformedInput(CodingErrorAction.REPLACE).decode(ByteBuffer.wrap(b, at, length), into, true); c.concatToString(0, into.position()) }
    }
    fun newDecoder(): CharsetDecoder = CharsetDecoder(this)
    companion object {
        /** Windows-1252 from 0x80 to 0x9F; the five it leaves empty are the replacement character, as Java reads them. */
        private const val CP1252 = "\u20AC\uFFFD\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\uFFFD\u017D\uFFFD\uFFFD\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\uFFFD\u017E\u0178"
        private val HERE = setOf("UTF-8", "UTF-16LE", "UTF-16BE", "US-ASCII", "ISO-8859-1", "WINDOWS-1252")
        private fun plain(name: String) = name.uppercase().let { when (it) { "UTF8" -> "UTF-8"; "ASCII" -> "US-ASCII"; "LATIN1", "ISO8859-1", "ISO_8859-1" -> "ISO-8859-1"; "CP1252" -> "WINDOWS-1252"; else -> it } }
        fun isSupported(name: String): Boolean = plain(name).let { it in HERE || Iconv.knows(it) }
        fun forName(name: String): Charset = if (isSupported(name)) Charset(plain(name)) else throw UnsupportedCharsetException(name)
    }
}

object Charsets {
    val UTF_8 = Charset.forName("UTF-8")
    val US_ASCII = Charset.forName("US-ASCII")
    val UTF_16LE = Charset.forName("UTF-16LE")
    val UTF_16BE = Charset.forName("UTF-16BE")
    val ISO_8859_1 = Charset.forName("ISO-8859-1")
}

class CharsetDecoder(private val set: Charset) {
    private var strict = true
    fun onMalformedInput(what: CodingErrorAction): CharsetDecoder { strict = what === CodingErrorAction.REPORT; return this }
    fun onUnmappableCharacter(what: CodingErrorAction): CharsetDecoder = this
    /** The whole buffer at once; bytes that are not in this encoding are an error. */
    fun decode(bytes: ByteBuffer): CharBuffer {
        val b = bytes.array().copyOfRange(bytes.position(), bytes.position() + bytes.remaining())
        val s = try { if (set.name == "UTF-8") b.decodeToString(throwOnInvalidSequence = true) else set.decode(b) } catch (e: kotlin.text.CharacterCodingException) { throw CharacterCodingException() }
        return CharBuffer.wrap(s.toCharArray(), 0, s.length)
    }
    /** One character after another until the bytes or the room end; a character cut at the end stays for the next call. */
    fun decode(bytes: ByteBuffer, into: CharBuffer, last: Boolean): CoderResult {
        if (set.name == "UTF-8") return utf8(bytes, into, last)
        if (!set.name.startsWith("UTF-16") && set.name != "US-ASCII" && set.name != "ISO-8859-1" && set.name != "WINDOWS-1252") return Iconv.decode(set.name, bytes, into, last, strict)
        val b = bytes.array(); val plain = !set.name.startsWith("UTF-16")
        while (bytes.hasRemaining()) {
            // Plain letters, nearly all of nearly every file, are themselves.
            if (plain) {
                var at = bytes.position(); val end = at + minOf(bytes.remaining(), into.remaining())
                while (at < end && b[at] >= 0) into.put(b[at++].toInt().toChar())
                bytes.position(at)
                if (!bytes.hasRemaining()) break
            }
            val i = bytes.position(); val left = bytes.remaining(); 
            val n = if (plain) 1 else 2
            val good = minOf(n, left)
            if (good == left && left < n && !last) return CoderResult(isOverflow = false, isError = false)
            val text = if (good == n) set.decode(b, i, n) else null
            if (text == null && strict) return CoderResult(isOverflow = false, isError = true)
            val s = text ?: "\uFFFD"
            if (into.remaining() < s.length) return CoderResult(isOverflow = true, isError = false)
            s.forEach { into.put(it) }
            bytes.position(i + if (text != null) n else good)
        }
        return CoderResult(isOverflow = false, isError = false)
    }

    /** By hand: a large file in Chinese has millions of letters, and an object for each is minutes. */
    private fun utf8(bytes: ByteBuffer, into: CharBuffer, last: Boolean): CoderResult {
        val b = bytes.array(); var at = bytes.position(); val end = bytes.limit()
        fun over(r: CoderResult): CoderResult { bytes.position(at); return r }
        while (at < end) {
            if (!into.hasRemaining()) return over(CoderResult(isOverflow = true, isError = false))
            val c = b[at].toInt()
            if (c >= 0) { into.put(c.toChar()); at++; continue }
            val first = c and 0xFF
            val n = when (first) { in 0xC2..0xDF -> 2; in 0xE0..0xEF -> 3; in 0xF0..0xF4 -> 4; else -> 1 }
            var v = if (n == 1) -1 else first and (0x7F shr n)
            var k = 1
            while (v >= 0 && k < n && at + k < end) {
                val d = b[at + k].toInt() and 0xFF
                // Its second byte says also whether it is written longer than it needs, half of a pair, or past the last letter there is.
                val from = if (k > 1) 0x80 else when (first) { 0xE0 -> 0xA0; 0xF0 -> 0x90; else -> 0x80 }
                val to = if (k > 1) 0xBF else when (first) { 0xED -> 0x9F; 0xF4 -> 0x8F; else -> 0xBF }
                if (d < from || d > to) { v = -1; break }
                v = (v shl 6) or (d and 0x3F); k++
            }
            if (v >= 0 && k < n && !last) return over(CoderResult(isOverflow = false, isError = false))
            if (v < 0 || k < n) {
                if (strict) return over(CoderResult(isOverflow = false, isError = true))
                into.put('\uFFFD'); at += k; continue
            }
            if (v > 0xFFFF) {
                if (into.remaining() < 2) return over(CoderResult(isOverflow = true, isError = false))
                into.put(((v - 0x10000) shr 10).plus(0xD800).toChar()); into.put(((v - 0x10000) and 0x3FF).plus(0xDC00).toChar())
            } else into.put(v.toChar())
            at += n
        }
        return over(CoderResult(isOverflow = false, isError = false))
    }
}
