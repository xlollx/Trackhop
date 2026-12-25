package java.nio

/** The part of ByteBuffer the engine's file reader uses. */
enum class ByteOrder { BIG_ENDIAN, LITTLE_ENDIAN }
class ByteBuffer private constructor(private val bytes: ByteArray, private var pos: Int = 0, private var lim: Int = bytes.size) {
    private var little = false
    fun order(o: ByteOrder): ByteBuffer { little = o == ByteOrder.LITTLE_ENDIAN; return this }
    private fun number(at: Int, n: Int): Long { var v = 0L; for (i in 0 until n) v = (v shl 8) or (bytes[if (little) at + n - 1 - i else at + i].toLong() and 0xFF); return v }
    private fun write(at: Int, n: Int, v: Long): ByteBuffer { for (i in 0 until n) bytes[if (little) at + i else at + n - 1 - i] = (v shr (8 * i)).toByte(); return this }
    fun get(): Byte = bytes[pos++]
    /** From the start of the array, wherever the position is, as Java's. */
    fun get(at: Int): Byte = bytes[at]
    /** The same bytes, with a place of its own in them. */
    fun duplicate(): ByteBuffer = ByteBuffer(bytes, pos, lim)
    fun capacity(): Int = bytes.size
    fun get(into: ByteArray): ByteBuffer { bytes.copyInto(into, 0, pos, pos + into.size); pos += into.size; return this }
    val short: Short get() = number(pos, 2).toShort().also { pos += 2 }
    val int: Int get() = number(pos, 4).toInt().also { pos += 4 }
    val long: Long get() = number(pos, 8).also { pos += 8 }
    val float: Float get() = Float.fromBits(int)
    val double: Double get() = Double.fromBits(long)
    fun put(b: Byte): ByteBuffer { bytes[pos++] = b; return this }
    fun put(b: ByteArray): ByteBuffer { b.copyInto(bytes, pos); pos += b.size; return this }
    fun putShort(v: Short): ByteBuffer { write(pos, 2, v.toLong()); pos += 2; return this }
    fun putInt(v: Int): ByteBuffer { write(pos, 4, v.toLong()); pos += 4; return this }
    fun putInt(at: Int, v: Int): ByteBuffer = write(at, 4, v.toLong())
    fun putLong(v: Long): ByteBuffer { write(pos, 8, v); pos += 8; return this }
    fun array(): ByteArray = bytes
    fun position(): Int = pos
    fun position(at: Int): ByteBuffer { pos = at; return this }
    fun limit(): Int = lim
    fun limit(at: Int): ByteBuffer { lim = at; return this }
    fun remaining(): Int = lim - pos
    fun hasRemaining(): Boolean = pos < lim
    fun flip(): ByteBuffer { lim = pos; pos = 0; return this }
    fun compact(): ByteBuffer { bytes.copyInto(bytes, 0, pos, lim); pos = lim - pos; lim = bytes.size; return this }
    companion object {
        fun allocate(n: Int): ByteBuffer = ByteBuffer(ByteArray(n))
        fun wrap(bytes: ByteArray): ByteBuffer = ByteBuffer(bytes)
        fun wrap(bytes: ByteArray, at: Int, length: Int): ByteBuffer = ByteBuffer(bytes, at, at + length)
    }
}

class CharBuffer private constructor(private val chars: CharArray, private var pos: Int, private var lim: Int) {
    fun position(): Int = pos
    fun position(at: Int): CharBuffer { pos = at; return this }
    fun remaining(): Int = lim - pos
    fun hasRemaining(): Boolean = pos < lim
    internal val room: CharArray get() = chars
    fun flip(): CharBuffer { lim = pos; pos = 0; return this }
    /** From the start of the array, wherever the position is, as Java's. */
    fun get(at: Int): Char = chars[at]
    fun put(c: Char): CharBuffer { chars[pos++] = c; return this }
    override fun toString(): String = chars.concatToString(pos, lim)
    companion object {
        fun allocate(n: Int): CharBuffer = CharBuffer(CharArray(n), 0, n)
        fun wrap(chars: CharArray, at: Int, length: Int): CharBuffer = CharBuffer(chars, at, at + length)
    }
}
