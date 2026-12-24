package com.xlollx.songport.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The envelope of [EncryptedBackup] written and read a piece at a time, in the format it always had: what this
 * writes 2.4.6 opens, and the reverse. Whole in memory, a set-up of 24 MB asked for some 450 MB (its text, its
 * bytes, the sealed bytes, their base64 and the file's text, one beside the other), and in Docker a server out
 * of memory stops.
 *
 * The cipher is AES-256-GCM, as before, but not through the platform's own: opening, Java's keeps the whole text
 * until the tag at the end says whether the password was right, and Android's keeps it sealing too. GCM is AES in
 * counter mode, which both do a piece at a time, and a sum over the sealed bytes ([Tag]). So the sealed bytes
 * wait on disk, as they are in the file, and are gone through twice: once for the tag, giving nothing out, and
 * once to read. [EncryptedPiecesTest] holds this against the platform's.
 */
internal object EncryptedPieces {
    const val TAG_BYTES = 16
    private const val PIECE = 64 * 1024

    /** An envelope is a few lines beside its ciphertext: more than this before it, and the file is something else. */
    private const val MAX_HEAD = 1_000_000

    /** AES in counter mode from the block [at]: the same sum seals and opens, and of zeros it makes AES of [at] itself. */
    private fun counter(key: ByteArray, at: ByteArray): Cipher =
        Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(at)) }

    /** The blocks GCM counts: the nonce, then [n]. The first seals the tag, the text starts at the second. */
    private fun block(nonce: ByteArray, n: Int): ByteArray = nonce.copyOf(16).also { it[15] = n.toByte() }

    /** What [write] gives, sealed, in base64 to [out] (left open). */
    fun seal(out: OutputStream, key: ByteArray, nonce: ByteArray, aad: ByteArray, write: (OutputStream) -> Unit) {
        val cipher = counter(key, block(nonce, 2))
        val tag = Tag(key, nonce, aad)
        // Its end is not that of [out].
        val base64 = Base64.getEncoder().wrap(object : BufferedOutputStream(out, PIECE) { override fun close() = flush() })
        fun put(sealed: ByteArray?) { if (sealed != null) { tag.add(sealed, 0, sealed.size); base64.write(sealed) } }
        val sealing = BufferedOutputStream(object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) = put(cipher.update(b, off, len))
        }, PIECE)
        write(sealing)
        sealing.flush()
        put(cipher.doFinal())
        base64.write(tag.end())
        // Its last letters, with the padding.
        base64.close()
    }

    /** Whether the tag at the end of [sealed] ([size] bytes with it) is the one its bytes have with [key]. */
    fun matches(sealed: () -> InputStream, size: Long, key: ByteArray, nonce: ByteArray, aad: ByteArray): Boolean {
        val tag = Tag(key, nonce, aad)
        sealed().use { s ->
            val text = First(s, size - TAG_BYTES)
            val piece = ByteArray(PIECE)
            while (true) { val n = text.read(piece); if (n < 0) break; tag.add(piece, 0, n) }
            return MessageDigest.isEqual(tag.end(), s.readBytes())
        }
    }

    /** The text of [sealed]. Only after [matches]: nothing here says whether the key was the right one. */
    fun text(sealed: () -> InputStream, size: Long, key: ByteArray, nonce: ByteArray): InputStream =
        BufferedInputStream(CipherInputStream(First(sealed(), size - TAG_BYTES), counter(key, block(nonce, 2))), PIECE)

    /**
     * GCM's tag (NIST SP 800-38D): a sum over [aad], the sealed bytes and their lengths, each block multiplied by
     * AES(0) in GF(2^128), four bits at a time from a table (Shoup's), then sealed with the count of 1.
     */
    internal class Tag(key: ByteArray, nonce: ByteArray, aad: ByteArray) {
        private val mask = counter(key, block(nonce, 1)).doFinal(ByteArray(16))
        private val high = LongArray(16)
        private val low = LongArray(16)
        private var yh = 0L
        private var yl = 0L
        private val part = ByteArray(16)
        private var held = 0
        private var bytes = 0L
        private val aadBits = aad.size * 8L

        init {
            val h = counter(key, ByteArray(16)).doFinal(ByteArray(16))
            var vh = long(h, 0)
            var vl = long(h, 8)
            high[8] = vh; low[8] = vl
            for (i in intArrayOf(4, 2, 1)) {
                val carry = if (vl and 1L != 0L) 0xe1L shl 56 else 0L
                vl = (vh shl 63) or (vl ushr 1)
                vh = (vh ushr 1) xor carry
                high[i] = vh; low[i] = vl
            }
            for (i in intArrayOf(2, 4, 8)) for (j in 1 until i) { high[i + j] = high[i] xor high[j]; low[i + j] = low[i] xor low[j] }
            sum(aad, 0, aad.size); fill()
        }

        fun add(b: ByteArray, off: Int, len: Int) { bytes += len; sum(b, off, len) }

        fun end(): ByteArray {
            fill()
            multiply(aadBits, bytes * 8)
            return ByteArray(TAG_BYTES) { i -> ((if (i < 8) yh ushr (56 - 8 * i) else yl ushr (120 - 8 * i)).toInt() xor mask[i].toInt()).toByte() }
        }

        private fun sum(b: ByteArray, off: Int, len: Int) {
            var at = off
            val end = off + len
            while (at < end) {
                if (held == 0 && end - at >= 16) { multiply(long(b, at), long(b, at + 8)); at += 16; continue }
                part[held++] = b[at++]
                if (held == 16) { held = 0; multiply(long(part, 0), long(part, 8)) }
            }
        }

        /** A last block that is not whole goes with zeros. */
        private fun fill() { if (held > 0) { part.fill(0, held); held = 0; multiply(long(part, 0), long(part, 8)) } }

        private fun multiply(xh: Long, xl: Long) {
            val h = yh xor xh
            val l = yl xor xl
            var zh = 0L
            var zl = 0L
            for (i in 0 until 32) {
                val four = ((if (i < 16) l ushr (4 * i) else h ushr (4 * i - 64)) and 15).toInt()
                val rest = (zl and 15).toInt()
                zl = ((zh shl 60) or (zl ushr 4)) xor low[four]
                zh = (zh ushr 4) xor (REST[rest] shl 48) xor high[four]
            }
            yh = zh; yl = zl
        }

        private fun long(b: ByteArray, at: Int): Long {
            var v = 0L
            for (i in at until at + 8) v = (v shl 8) or (b[i].toLong() and 0xff)
            return v
        }
    }

    /** What the four bits pushed out of a product add back at its top. */
    private val REST = longArrayOf(0x0000, 0x1c20, 0x3840, 0x2460, 0x7080, 0x6ca0, 0x48c0, 0x54e0, 0xe100, 0xfd20, 0xd940, 0xc560, 0x9180, 0x8da0, 0xa9c0, 0xb5e0)

    /** The first [left] bytes of [s]. */
    private class First(private val s: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else s.read().also { if (it >= 0) left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            return s.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it > 0) left -= it }
        }
        override fun close() = s.close()
    }

    // ------------------------------------------------------------------ the file

    /** The file ends too early, or its ciphertext is not base64; [head] is what came before. */
    class NotWhole(val head: String) : IOException()

    /**
     * Goes through a JSON object, [input] from its start: the text of its [field] goes to [out], out of base64;
     * the rest is given back as it is, with [field] empty. Null when a text of the object says that it is not
     * such a file ([other], of its name and the text), or when there is far too much of the rest.
     */
    fun split(input: InputStream, field: String, out: OutputStream, other: (String, String) -> Boolean): String? {
        val inp = BufferedInputStream(input, PIECE)
        val head = ByteArrayOutputStream()
        fun cut() = NotWhole(head.toString("UTF-8"))
        var depth = 0
        var key = ""
        var value = false
        var last = ByteArrayOutputStream()
        while (true) {
            val c = inp.read()
            if (c < 0) { if (depth != 0) throw cut(); break }
            if (head.size() > MAX_HEAD) return null
            head.write(c)
            when (c.toChar()) {
                '{', '[' -> { depth++; value = false }
                '}', ']' -> depth--
                ':' -> if (depth == 1) { key = last.toString("UTF-8"); value = true }
                ',' -> if (depth == 1) value = false
                '"' -> if (depth == 1 && value && key == field) {
                    val letters = Letters(inp)
                    try { Base64.getDecoder().wrap(letters).copyTo(out, PIECE) } catch (e: IOException) { throw cut() } catch (e: IllegalArgumentException) { throw cut() }
                    // The decoder stops at the padding: after it, only the closing quote.
                    if (letters.read() >= 0 || !letters.ended) throw cut()
                    head.write('"'.code)
                } else {
                    last = ByteArrayOutputStream()
                    while (true) {
                        val s = inp.read()
                        if (s < 0) throw cut()
                        head.write(s)
                        if (head.size() > MAX_HEAD) return null
                        if (s == '"'.code) break
                        last.write(s)
                        if (s == '\\'.code) { val e = inp.read(); if (e < 0) throw cut(); head.write(e); last.write(e) }
                    }
                    if (depth == 1 && value && other(key, last.toString("UTF-8"))) return null
                }
            }
        }
        return head.toString("UTF-8")
    }

    /** The letters of a JSON string, from after its first quote to its last ([ended]); "\/" is how some write "/". */
    private class Letters(private val s: InputStream) : InputStream() {
        var ended = false
        override fun read(): Int {
            while (!ended) when (val c = s.read()) { '\\'.code -> Unit; '"'.code -> ended = true; else -> return c }
            return -1
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var n = 0
            while (n < len) { val c = read(); if (c < 0) break; b[off + n++] = c.toByte() }
            return if (n == 0 && len > 0) -1 else n
        }
    }

    /** Bytes that wait on disk ([dir]), or in memory without one; gone when closed. */
    class Bytes(dir: File?) : Closeable {
        private val file = dir?.let { it.mkdirs(); File.createTempFile("sealed-", ".part", it) }
        private val memory = if (file == null) ByteArrayOutputStream() else null
        var size = 0L
            private set

        fun write(fill: (OutputStream) -> Unit) {
            if (memory != null) { fill(memory); size = memory.size().toLong(); return }
            BufferedOutputStream(file!!.outputStream(), PIECE).use(fill)
            size = file.length()
        }

        fun open(): InputStream = file?.inputStream() ?: memory!!.toByteArray().inputStream()
        override fun close() { file?.delete() }
    }
}
