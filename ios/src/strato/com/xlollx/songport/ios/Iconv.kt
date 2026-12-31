@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CoderResult
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.E2BIG
import platform.posix.EINVAL
import platform.posix.errno
import platform.posix.size_tVar

/** The encodings of old files (Cyrillic, Greek, Japanese, …), by the converter that every Unix has. Java's names first, then those iconv knows them by. */
internal object Iconv {
    private fun known(name: String) = when (name) { "WINDOWS-31J" -> "CP932"; "WINDOWS-949", "X-WINDOWS-949" -> "CP949"; else -> if (name.startsWith("WINDOWS-")) "CP" + name.drop(8) else name }
    private fun <R> open(to: String, from: String, use: (platform.iconv.iconv_t) -> R): R? {
        val c = platform.iconv.iconv_open(to, from)
        // (iconv_t) -1
        if (c == null || c.toLong() == -1L) return null
        try { return use(c) } finally { platform.iconv.iconv_close(c) }
    }
    fun knows(name: String): Boolean = name.isNotEmpty() && open("UTF-16LE", known(name)) { true } == true

    /** As many letters as [into] has room for; a letter cut at the end of [bytes] stays there, unless it is the [last] of all. */
    fun decode(name: String, bytes: ByteBuffer, into: CharBuffer, last: Boolean, strict: Boolean): CoderResult = open("UTF-16LE", known(name)) { c ->
        val raw = bytes.array(); var how: CoderResult? = null
        while (how == null) {
            if (!bytes.hasRemaining()) { how = CoderResult(isOverflow = false, isError = false); break }
            if (!into.hasRemaining()) { how = CoderResult(isOverflow = true, isError = false); break }
            var why = 0
            memScoped {
                val from = alloc<CPointerVar<ByteVar>>(); val left = alloc<size_tVar>(); val to = alloc<CPointerVar<ByteVar>>(); val room = alloc<size_tVar>()
                left.value = bytes.remaining().convert(); room.value = (into.remaining() * 2).convert()
                raw.usePinned { r -> into.room.usePinned { o ->
                    from.value = r.addressOf(bytes.position()); to.value = o.addressOf(into.position()).reinterpret()
                    if (platform.iconv.iconv(c, from.ptr, left.ptr, to.ptr, room.ptr).toLong() == -1L) why = errno
                } }
                bytes.position(bytes.limit() - left.value.toInt()); into.position(into.position() + into.remaining() - room.value.toInt() / 2)
            }
            how = when {
                why == 0 -> null
                why == E2BIG -> CoderResult(isOverflow = true, isError = false)
                why == EINVAL && !last -> CoderResult(isOverflow = false, isError = false)
                strict -> CoderResult(isOverflow = false, isError = true)
                else -> { bytes.position(bytes.position() + 1); into.put('\uFFFD'); null }
            }
        }
        how
    } ?: throw java.nio.charset.UnsupportedCharsetException(name)

    /** What the encoding has not is "?", as Java writes it. */
    fun encode(name: String, text: String): ByteArray = open(known(name), "UTF-16LE") { c ->
        val out = java.io.ByteArrayOutputStream(text.length * 2); val chars = text.toCharArray(); var at = 0; val piece = ByteArray(8192)
        while (at < chars.size) memScoped {
            val from = alloc<CPointerVar<ByteVar>>(); val left = alloc<size_tVar>(); val to = alloc<CPointerVar<ByteVar>>(); val room = alloc<size_tVar>()
            left.value = ((chars.size - at) * 2).convert(); room.value = piece.size.convert(); var why = 0
            chars.usePinned { r -> piece.usePinned { o ->
                from.value = r.addressOf(at).reinterpret(); to.value = o.addressOf(0)
                if (platform.iconv.iconv(c, from.ptr, left.ptr, to.ptr, room.ptr).toLong() == -1L) why = errno
            } }
            out.write(piece, 0, piece.size - room.value.toInt()); at = chars.size - left.value.toInt() / 2
            if (why != 0 && why != E2BIG) { at += if (chars[at].isHighSurrogate()) 2 else 1; out.write('?'.code) }
        }
        out.toByteArray()
    } ?: throw java.nio.charset.UnsupportedCharsetException(name)
}
