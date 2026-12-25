package okio

/** What the engine takes of OkHttp's streams: a body read whole, a few bytes at a time. */
open class Buffer : BufferedSink, BufferedSource {
    private var held = ByteArray(0)
    val size: Long get() = held.size.toLong()
    override val buffer: Buffer get() = this
    override fun write(b: ByteArray): BufferedSink { held += b; return this }
    override fun read(into: Buffer, n: Long): Long {
        if (held.isEmpty()) return -1
        val k = minOf(n, size).toInt(); into.write(held.copyOf(k)); held = held.copyOfRange(k, held.size); return k.toLong()
    }
    override fun inputStream(): java.io.InputStream = java.io.ByteArrayInputStream(readByteArray())
    override fun request(n: Long): Boolean = held.size >= n
    override fun exhausted(): Boolean = held.isEmpty()
    override fun readUtf8(): String = readUtf8(size)
    override fun readUtf8(n: Long): String = held.decodeToString(0, n.toInt()).also { held = held.copyOfRange(n.toInt(), held.size) }
    override fun readByteArray(): ByteArray = held.also { held = ByteArray(0) }
    override fun indexOf(b: Byte, from: Long, to: Long): Long { for (i in from.toInt() until minOf(to, size).toInt()) if (held[i] == b) return i.toLong(); return -1 }
    override fun skip(n: Long) { held = held.copyOfRange(n.toInt(), held.size) }
    override fun readUtf8Line(): String? {
        if (held.isEmpty()) return null
        val i = held.indexOf('\n'.code.toByte())
        val line = held.decodeToString(0, if (i < 0) held.size else i).removeSuffix("\r")
        held = if (i < 0) ByteArray(0) else held.copyOfRange(i + 1, held.size)
        return line
    }
    fun snapshot(n: Int = held.size): ByteString = ByteString(held.copyOf(n))
    fun clone(): Buffer = Buffer().also { it.held = held }
    override fun close() {}
}
class ByteString internal constructor(private val b: ByteArray) { fun utf8(): String = b.decodeToString(); fun toByteArray(): ByteArray = b.copyOf() }
interface BufferedSink { fun write(b: ByteArray): BufferedSink }
interface BufferedSource : AutoCloseable {
    val buffer: Buffer
    fun request(n: Long): Boolean
    fun exhausted(): Boolean
    fun readUtf8(): String
    fun readUtf8(n: Long): String
    fun readByteArray(): ByteArray
    fun readUtf8Line(): String?
    fun indexOf(b: Byte, from: Long, to: Long): Long
    fun skip(n: Long)
    fun read(into: Buffer, n: Long): Long
    fun inputStream(): java.io.InputStream
}
