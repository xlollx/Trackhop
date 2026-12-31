@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.util.zip

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflateInit2_
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

private fun stream() = nativeHeap.alloc<z_stream>().also { it.zalloc = null; it.zfree = null; it.opaque = null; it.next_in = null; it.avail_in = 0u }

/** Both are for a whole text already in memory: what they are given once is all there is. */
class Deflater(level: Int, nowrap: Boolean) {
    private val z = stream()
    private var input = ByteArray(0); private var at = 0; private var ended = false
    init { if (deflateInit2_(z.ptr, level, Z_DEFLATED, if (nowrap) -15 else 15, 8, Z_DEFAULT_STRATEGY, zlibVersion()!!.toKString(), sizeOf<z_stream>().convert()) != Z_OK) throw ZipException("zlib") }
    fun setInput(b: ByteArray) { input = b; at = 0 }
    fun finish() = Unit
    fun finished(): Boolean = ended
    fun deflate(into: ByteArray): Int = (if (input.isEmpty()) ByteArray(1) else input).usePinned { p -> into.usePinned { o ->
        z.next_in = p.addressOf(minOf(at, p.get().size - 1)).reinterpret<UByteVar>(); z.avail_in = (input.size - at).convert()
        z.next_out = o.addressOf(0).reinterpret<UByteVar>(); z.avail_out = into.size.convert()
        if (platform.zlib.deflate(z.ptr, Z_FINISH) == Z_STREAM_END) ended = true
        at = input.size - z.avail_in.toInt()
        into.size - z.avail_out.toInt()
    } }
    fun end() { platform.zlib.deflateEnd(z.ptr); nativeHeap.free(z.ptr) }
    companion object { const val BEST_COMPRESSION = 9; const val DEFAULT_COMPRESSION = -1 }
}
class DataFormatException(message: String?) : Exception(message)
class Inflater(nowrap: Boolean) {
    private val z = stream()
    private var input = ByteArray(0); private var at = 0; private var ended = false
    init { if (inflateInit2_(z.ptr, if (nowrap) -15 else 15, zlibVersion()!!.toKString(), sizeOf<z_stream>().convert()) != Z_OK) throw ZipException("zlib") }
    fun setInput(b: ByteArray) = setInput(b, 0, b.size)
    fun setInput(b: ByteArray, from: Int, length: Int) { input = b.copyOfRange(from, from + length); at = 0 }
    fun needsInput(): Boolean = at >= input.size
    fun needsDictionary(): Boolean = false
    fun finished(): Boolean = ended
    /** What was given and not taken: the bytes after the end of the packed data. */
    val remaining: Int get() = input.size - at
    fun inflate(into: ByteArray): Int = inflate(into, 0, into.size)
    fun inflate(into: ByteArray, off: Int, length: Int): Int {
        if (ended || needsInput() || length == 0) return 0
        return input.usePinned { p -> into.usePinned { o ->
            z.next_in = p.addressOf(at).reinterpret<UByteVar>(); z.avail_in = (input.size - at).convert()
            z.next_out = o.addressOf(off).reinterpret<UByteVar>(); z.avail_out = length.convert()
            val r = platform.zlib.inflate(z.ptr, Z_NO_FLUSH)
            if (r == Z_STREAM_END) ended = true else if (r != Z_OK && r != Z_BUF_ERROR) throw DataFormatException("not deflate data")
            at = input.size - z.avail_in.toInt()
            length - z.avail_out.toInt()
        } }
    }
    fun end() { platform.zlib.inflateEnd(z.ptr); nativeHeap.free(z.ptr) }
}

class ZipEntry(val name: String) {
    val isDirectory: Boolean get() = name.endsWith("/")
    var size: Long = -1; internal set
    /** In ms, -1 when nobody said. A zip keeps it to two seconds, by the clock on the wall. */
    var time: Long = -1
    internal var clock: Pair<Int, Int>
        get() = if (time < 0) 0 to 0x21 else java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().let { t ->
            if (t.year < 1980) 0 to 0x21 else ((t.hour shl 11) or (t.minute shl 5) or (t.second / 2)) to (((t.year - 1980) shl 9) or (t.monthValue shl 5) or t.dayOfMonth)
        }
        set(v) {
            val (h, d) = v
            time = runCatching { java.time.LocalDateTime.of((d shr 9) + 1980, (d shr 5) and 15, d and 31, h shr 11, (h shr 5) and 63).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() + (h and 31) * 2000L }.getOrDefault(-1)
        }
}

/** An archive read from its start to its end, one file after the other. */
open class ZipInputStream(private val input: InputStream) : InputStream() {
    private var how = -1 // 0 stored, 8 deflated.
    private var left = 0L
    private var sizesFollow = false
    private var unpack: Inflater? = null
    /** Read from [input] and not used yet: the end of a packed file is known only after it is passed. */
    private var spare = ByteArray(0)
    private var first = true
    private fun raw(b: ByteArray, at: Int, length: Int): Int {
        if (spare.isNotEmpty()) { val n = minOf(length, spare.size); spare.copyInto(b, at, 0, n); spare = spare.copyOfRange(n, spare.size); return n }
        return input.read(b, at, length)
    }
    private fun exactly(n: Int): ByteArray? { val b = ByteArray(n); var at = 0; while (at < n) { val k = raw(b, at, n - at); if (k < 0) return if (at == 0) null else throw java.io.EOFException("zip cut short"); at += k }; return b }
    private fun ByteArray.n16(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.n32(at: Int) = (n16(at).toLong() or (n16(at + 2).toLong() shl 16))

    val nextEntry: ZipEntry? get() {
        closeEntry()
        val sign = exactly(4) ?: return null
        if (sign.n32(0) != 0x04034B50L) { if (first) spare = sign + spare; how = -1; return null } // The list of files at the end: nothing more to read here.
        first = false
        val h = exactly(26) ?: throw java.io.EOFException("zip cut short")
        val flags = h.n16(2); how = h.n16(4); left = h.n32(14)
        if (flags and 1 != 0) throw ZipException("encrypted ZIP entry not supported")
        sizesFollow = flags and 8 != 0
        val name = exactly(h.n16(22))?.decodeToString().orEmpty(); if (h.n16(24) > 0) exactly(h.n16(24))
        when (how) { 8 -> unpack = Inflater(true); 0 -> if (sizesFollow && left == 0L) throw ZipException("only DEFLATED entries can have EXT descriptor"); else -> throw ZipException("unsupported compression method") }
        return ZipEntry(name).also { it.clock = h.n16(6) to h.n16(8); if (!sizesFollow) it.size = h.n32(18) }
    }
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        if (how == 0) { if (left == 0L) return -1; val n = raw(into, at, minOf(length.toLong(), left).toInt()); if (n < 0) throw java.io.EOFException("zip cut short"); left -= n; return n }
        val z = unpack ?: return -1
        val b = ByteArray(16 * 1024)
        while (true) {
            if (z.finished()) return -1
            if (z.needsInput()) { val n = raw(b, 0, b.size); if (n < 0) throw java.io.EOFException("Unexpected end of ZLIB input stream"); z.setInput(b, 0, n); spareOf = b.copyOf(n) }
            val made = try { z.inflate(into, at, length) } catch (e: DataFormatException) { throw ZipException(e.message) }
            if (z.finished() && z.remaining > 0) spare = spareOf.copyOfRange(spareOf.size - z.remaining, spareOf.size) + spare
            if (made > 0) return made
        }
    }
    private var spareOf = ByteArray(0)
    fun closeEntry() {
        if (how < 0) return
        val b = ByteArray(8192); while (read(b, 0, b.size) >= 0) Unit
        unpack?.end(); val packed = unpack != null; unpack = null; how = -1
        // After a file whose sizes were not known at its start: its checksum and sizes, with or without their own mark.
        if (packed && sizesFollow) { val d = exactly(12) ?: throw java.io.EOFException("zip cut short"); if (d.n32(0) == 0x08074B50L) exactly(4) }
    }
    override fun close() { unpack?.end(); unpack = null; how = -1; input.close() }
}

class ZipOutputStream(private val out: OutputStream) : OutputStream() {
    private class Done(val name: ByteArray, val clock: Pair<Int, Int>, val crc: Long, val packed: Int, val size: Int, val at: Long)
    private val all = ArrayList<Done>(); private var n = 0L
    private var name: String? = null; private var clock = 0 to 0x21; private var held = ByteArrayOutputStream(); private var note = ByteArray(0)
    fun setComment(c: String?) { note = c.orEmpty().encodeToByteArray() }
    fun putNextEntry(e: ZipEntry) { closeEntry(); name = e.name; clock = e.clock; held = ByteArrayOutputStream() }
    override fun write(b: Int) = held.write(b)
    override fun write(bytes: ByteArray, at: Int, length: Int) = held.write(bytes, at, length)
    private fun put(b: ByteArray) { out.write(b); n += b.size }
    private fun le(vararg parts: Pair<Long, Int>): ByteArray = ByteArrayOutputStream().also { o -> for ((v, k) in parts) repeat(k) { o.write((v shr (8 * it)).toInt() and 0xFF) } }.toByteArray()
    fun closeEntry() {
        val title = (name ?: return).encodeToByteArray(); name = null
        val whole = held.toByteArray(); val crc = CRC32().also { it.update(whole) }.value
        val packed = ByteArrayOutputStream().also { o -> val d = Deflater(Deflater.DEFAULT_COMPRESSION, true); d.setInput(whole); val b = ByteArray(16 * 1024); while (!d.finished()) o.write(b, 0, d.deflate(b)); d.end() }.toByteArray()
        all += Done(title, clock, crc, packed.size, whole.size, n)
        // 0x0800: the name is UTF-8. Without a date, ZIP's first one: 1 January 1980.
        put(le(0x04034B50L to 4, 20L to 2, 0x0800L to 2, 8L to 2, clock.first.toLong() to 2, clock.second.toLong() to 2, crc to 4, packed.size.toLong() to 4, whole.size.toLong() to 4, title.size.toLong() to 2, 0L to 2)); put(title); put(packed)
    }
    fun finish() {
        closeEntry(); val from = n
        for (d in all) { put(le(0x02014B50L to 4, 20L to 2, 20L to 2, 0x0800L to 2, 8L to 2, d.clock.first.toLong() to 2, d.clock.second.toLong() to 2, d.crc to 4, d.packed.toLong() to 4, d.size.toLong() to 4, d.name.size.toLong() to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 4, d.at to 4)); put(d.name) }
        put(le(0x06054B50L to 4, 0L to 2, 0L to 2, all.size.toLong() to 2, all.size.toLong() to 2, (n - from) to 4, from to 4, note.size.toLong() to 2)); put(note)
    }
    private var open = true
    override fun close() { if (open) { open = false; finish(); out.close() } }
}
