@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.util.zip

import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion
import kotlinx.cinterop.toKString

class CRC32 {
    private var c = -1
    fun update(bytes: ByteArray) = update(bytes, 0, bytes.size)
    fun update(bytes: ByteArray, at: Int, length: Int) { for (i in at until at + length) { c = c xor (bytes[i].toInt() and 0xFF); repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 } } }
    val value: Long get() = c.inv().toLong() and 0xFFFFFFFFL
}

class ZipException(message: String? = null) : java.io.IOException(message)

/** zlib of the system; 31 = the widest window (15) with gzip's header and checksum (16). */
class GZIPInputStream(private val input: java.io.InputStream) : java.io.InputStream() {
    private val z = nativeHeap.alloc<z_stream>().also { it.zalloc = null; it.zfree = null; it.opaque = null; it.next_in = null; it.avail_in = 0u }
    private val packed = ByteArray(16 * 1024)
    private var from = 0
    private var to = 0
    private var ended = false
    private var open = true
    init { if (inflateInit2_(z.ptr, 31, zlibVersion()!!.toKString(), sizeOf<z_stream>().convert()) != Z_OK) throw ZipException("zlib") }
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        while (!ended) {
            if (from == to) { from = 0; to = input.read(packed, 0, packed.size); if (to <= 0) { to = 0; throw java.io.EOFException("gzip data cut short") } }
            val made = packed.usePinned { p -> into.usePinned { o ->
                z.next_in = p.addressOf(from).reinterpret<UByteVar>(); z.avail_in = (to - from).convert()
                z.next_out = o.addressOf(at).reinterpret<UByteVar>(); z.avail_out = length.convert()
                val r = inflate(z.ptr, Z_NO_FLUSH)
                if (r == Z_STREAM_END) ended = true else if (r != Z_OK && r != Z_BUF_ERROR) throw ZipException("not gzip data")
                from = to - z.avail_in.toInt()
                length - z.avail_out.toInt()
            } }
            if (made > 0) return made
        }
        return -1
    }
    override fun close() { if (open) { open = false; inflateEnd(z.ptr); nativeHeap.free(z.ptr); input.close() } }
}
class GZIPOutputStream(private val out: java.io.OutputStream) : java.io.OutputStream() {
    private val z = nativeHeap.alloc<z_stream>().also { it.zalloc = null; it.zfree = null; it.opaque = null }
    private val packed = ByteArray(16 * 1024)
    private var open = true
    init { if (deflateInit2_(z.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, 31, 8, Z_DEFAULT_STRATEGY, zlibVersion()!!.toKString(), sizeOf<z_stream>().convert()) != Z_OK) throw ZipException("zlib") }
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(bytes: ByteArray, at: Int, length: Int) { if (length > 0) pack(bytes, at, length, Z_NO_FLUSH) }
    private fun pack(bytes: ByteArray, at: Int, length: Int, how: Int) = bytes.usePinned { p ->
        z.next_in = p.addressOf(at).reinterpret<UByteVar>(); z.avail_in = length.convert()
        do {
            val made = packed.usePinned { o ->
                z.next_out = o.addressOf(0).reinterpret<UByteVar>(); z.avail_out = packed.size.convert()
                deflate(z.ptr, how)
                packed.size - z.avail_out.toInt()
            }
            out.write(packed, 0, made)
        } while (made == packed.size)
    }
    override fun close() { if (open) { open = false; try { pack(ByteArray(1), 0, 0, Z_FINISH) } finally { deflateEnd(z.ptr); nativeHeap.free(z.ptr); out.close() } } }
}
