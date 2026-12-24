package java.nio.charset

import com.xlollx.songport.ios.daScrivere
import java.nio.ByteBuffer
import java.nio.CharBuffer

class CharacterCodingException : java.io.IOException("malformed input")
class CodingErrorAction private constructor() { companion object { val REPLACE = CodingErrorAction(); val REPORT = CodingErrorAction() } }
class CoderResult(val isOverflow: Boolean, val isError: Boolean)

class Charset private constructor(val name: String) {
    fun name(): String = name
    fun encode(s: String): ByteArray = when (name) {
        "UTF-8" -> s.encodeToByteArray()
        "UTF-16LE" -> ByteArray(s.length * 2) { i -> (if (i % 2 == 0) s[i / 2].code else s[i / 2].code shr 8).toByte() }
        "UTF-16BE" -> ByteArray(s.length * 2) { i -> (if (i % 2 == 1) s[i / 2].code else s[i / 2].code shr 8).toByte() }
        "US-ASCII" -> ByteArray(s.length) { i -> (if (s[i].code < 128) s[i].code else '?'.code).toByte() }
        "ISO-8859-1" -> ByteArray(s.length) { i -> (if (s[i].code < 256) s[i].code else '?'.code).toByte() }
        "WINDOWS-1252" -> ByteArray(s.length) { i -> val c = s[i]; (if (c.code < 0x80 || c.code in 0xA0..0xFF) c.code else CP1252.indexOf(c).let { if (it < 0 || c == '\uFFFD') '?'.code else 0x80 + it }).toByte() }
        else -> daScrivere("writing $name")
    }
    fun decode(b: ByteArray, at: Int = 0, length: Int = b.size): String = when (name) {
        "UTF-8" -> b.decodeToString(at, at + length)
        "UTF-16LE" -> CharArray(length / 2) { i -> ((b[at + 2 * i].toInt() and 0xFF) or ((b[at + 2 * i + 1].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "UTF-16BE" -> CharArray(length / 2) { i -> ((b[at + 2 * i + 1].toInt() and 0xFF) or ((b[at + 2 * i].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "US-ASCII" -> CharArray(length) { i -> b[at + i].toInt().let { if (it >= 0) it.toChar() else '\uFFFD' } }.concatToString()
        "ISO-8859-1" -> CharArray(length) { i -> (b[at + i].toInt() and 0xFF).toChar() }.concatToString()
        "WINDOWS-1252" -> CharArray(length) { i -> (b[at + i].toInt() and 0xFF).let { if (it in 0x80..0x9F) CP1252[it - 0x80] else it.toChar() } }.concatToString()
        else -> daScrivere("reading $name")
    }
    fun newDecoder(): CharsetDecoder = CharsetDecoder(this)
    companion object {
        /** Windows-1252 from 0x80 to 0x9F; the five it leaves empty are the replacement character, as Java reads them. */
        private const val CP1252 = "\u20AC\uFFFD\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\uFFFD\u017D\uFFFD\uFFFD\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\uFFFD\u017E\u0178"
        fun forName(name: String): Charset = Charset(name.uppercase())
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
        val b = bytes.array(); val plain = !set.name.startsWith("UTF-16")
        while (bytes.hasRemaining()) {
            // Plain letters, nearly all of nearly every file, are themselves.
            if (plain) {
                var at = bytes.position(); val end = at + minOf(bytes.remaining(), into.remaining())
                while (at < end && b[at] >= 0) into.put(b[at++].toInt().toChar())
                bytes.position(at)
                if (!bytes.hasRemaining()) break
            }
            val i = bytes.position(); val left = bytes.remaining(); val first = b[i].toInt() and 0xFF
            val n = when (set.name) {
                "UTF-8" -> if (first < 0x80) 1 else if (first in 0xC2..0xDF) 2 else if (first in 0xE0..0xEF) 3 else if (first in 0xF0..0xF4) 4 else 1
                "UTF-16LE", "UTF-16BE" -> 2
                else -> 1
            }
            // What is there of a character cut short: enough to know it is wrong, or to wait for the rest.
            val good = if (set.name == "UTF-8") (1 until n).takeWhile { k -> k < left && (b[i + k].toInt() and 0xC0) == 0x80 }.size + 1 else minOf(n, left)
            if (good == left && left < n && !last) return CoderResult(isOverflow = false, isError = false)
            val text = if (good == n) try { if (set.name == "UTF-8") b.decodeToString(i, i + n, throwOnInvalidSequence = true) else set.decode(b, i, n) } catch (e: kotlin.text.CharacterCodingException) { null } else null
            if (text == null && strict) return CoderResult(isOverflow = false, isError = true)
            val s = text ?: "\uFFFD"
            if (into.remaining() < s.length) return CoderResult(isOverflow = true, isError = false)
            s.forEach { into.put(it) }
            bytes.position(i + if (text != null) n else good)
        }
        return CoderResult(isOverflow = false, isError = false)
    }
}
