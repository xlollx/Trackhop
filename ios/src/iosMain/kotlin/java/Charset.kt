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
        "ISO-8859-1" -> ByteArray(s.length) { i -> (if (s[i].code < 256) s[i].code else '?'.code).toByte() }
        else -> daScrivere("writing $name")
    }
    fun decode(b: ByteArray, at: Int = 0, length: Int = b.size): String = when (name) {
        "UTF-8" -> b.decodeToString(at, at + length)
        "UTF-16LE" -> CharArray(length / 2) { i -> ((b[at + 2 * i].toInt() and 0xFF) or ((b[at + 2 * i + 1].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "UTF-16BE" -> CharArray(length / 2) { i -> ((b[at + 2 * i + 1].toInt() and 0xFF) or ((b[at + 2 * i].toInt() and 0xFF) shl 8)).toChar() }.concatToString()
        "ISO-8859-1" -> CharArray(length) { i -> (b[at + i].toInt() and 0xFF).toChar() }.concatToString()
        else -> daScrivere("reading $name")
    }
    fun newDecoder(): CharsetDecoder = CharsetDecoder(this)
    companion object { fun forName(name: String): Charset = Charset(name.uppercase()) }
}

object Charsets {
    val UTF_8 = Charset.forName("UTF-8")
    val UTF_16LE = Charset.forName("UTF-16LE")
    val UTF_16BE = Charset.forName("UTF-16BE")
    val ISO_8859_1 = Charset.forName("ISO-8859-1")
}

class CharsetDecoder(private val set: Charset) {
    fun onMalformedInput(what: CodingErrorAction): CharsetDecoder = this
    fun onUnmappableCharacter(what: CodingErrorAction): CharsetDecoder = this
    /** The whole buffer at once; bytes that are not in this encoding are an error. */
    fun decode(bytes: ByteBuffer): CharBuffer {
        val b = bytes.array().copyOfRange(bytes.position(), bytes.position() + bytes.remaining())
        val s = try { if (set.name == "UTF-8") b.decodeToString(throwOnInvalidSequence = true) else set.decode(b) } catch (e: kotlin.text.CharacterCodingException) { throw CharacterCodingException() }
        return CharBuffer.wrap(s.toCharArray(), 0, s.length)
    }
    fun decode(bytes: ByteBuffer, into: CharBuffer, last: Boolean): CoderResult = daScrivere("reading a file's text piece by piece")
}
