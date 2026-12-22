package java.util.zip

import com.xlollx.songport.ios.daScrivere

class CRC32 {
    private var c = -1
    fun update(bytes: ByteArray) { for (b in bytes) { c = c xor (b.toInt() and 0xFF); repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 } } }
    val value: Long get() = c.inv().toLong() and 0xFFFFFFFFL
}
class GZIPInputStream(input: java.io.InputStream) : java.io.InputStream() { override fun read(): Int = daScrivere("gzip (zlib)") }
class GZIPOutputStream(out: java.io.OutputStream) : java.io.OutputStream() { override fun write(b: Int): Unit = daScrivere("gzip (zlib)") }
