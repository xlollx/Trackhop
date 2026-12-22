package java.nio

/** The part of ByteBuffer the engine's file reader uses. */
class ByteBuffer private constructor(private val bytes: ByteArray) {
    private var pos = 0
    private var lim = bytes.size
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
    }
}

class CharBuffer private constructor(private val chars: CharArray, private var pos: Int, private var lim: Int) {
    fun position(): Int = pos
    fun position(at: Int): CharBuffer { pos = at; return this }
    fun remaining(): Int = lim - pos
    fun flip(): CharBuffer { lim = pos; pos = 0; return this }
    fun get(at: Int): Char = chars[pos + at]
    fun put(c: Char): CharBuffer { chars[pos++] = c; return this }
    override fun toString(): String = chars.concatToString(pos, lim)
    companion object {
        fun allocate(n: Int): CharBuffer = CharBuffer(CharArray(n), 0, n)
        fun wrap(chars: CharArray, at: Int, length: Int): CharBuffer = CharBuffer(chars, at, at + length)
    }
}
