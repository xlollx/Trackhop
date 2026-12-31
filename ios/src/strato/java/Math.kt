package java.math

enum class RoundingMode { DOWN }

class BigDecimal(private val v: Double) {
    constructor(text: String) : this(text.toDouble())
    constructor(n: Int) : this(n.toDouble())
    /** Rounded down, whatever [how] says: the one way there is. What a double loses is far below the last of [digits], of nine at most. */
    fun divide(o: BigDecimal, digits: Int, how: RoundingMode): BigDecimal { var u = 1.0; repeat(digits) { u *= 10 }; return BigDecimal(kotlin.math.floor(v / o.v * u + 2e-7) / u) }
    fun movePointLeft(n: Int): BigDecimal { var u = 1.0; repeat(n) { u *= 10 }; return BigDecimal(v / u) }
    /** The scale is not kept: there are never zeros to take away. */
    fun stripTrailingZeros(): BigDecimal = this
    /** For numbers a person writes (below ten million): beyond that Kotlin writes an exponent. */
    fun toPlainString(): String = v.toString().removeSuffix(".0")
    fun toDouble(): Double = v
}

/** Whole numbers of any size: a sign and digits of 32 bits, the smallest first. For the signatures of shared playlists (Ed25519.kt). */
class BigInteger private constructor(private val sign: Int, private val d: IntArray) : Comparable<BigInteger> {
    constructor(text: String) : this(read(text))
    constructor(sign: Int, bytes: ByteArray) : this(sign, IntArray((bytes.size + 3) / 4) { i -> var v = 0; for (k in 0..3) { val at = bytes.size - 1 - 4 * i - k; if (at >= 0) v = v or ((bytes[at].toInt() and 0xFF) shl (8 * k)) }; v }, 0)
    /** Any number of that many bits, drawn. */
    constructor(bits: Int, drawn: java.security.SecureRandom) : this(1, ByteArray((bits + 7) / 8).also { drawn.nextBytes(it); if (bits % 8 != 0) it[0] = (it[0].toInt() and ((1 shl (bits % 8)) - 1)).toByte() })
    private constructor(o: BigInteger) : this(o.sign, o.d)
    private constructor(sign: Int, digits: IntArray, unused: Int) : this(make(sign, digits))

    fun signum(): Int = sign
    override fun toString(): String = toString(10)
    fun toString(base: Int): String {
        if (sign == 0) return "0"
        val left = d.copyOf(); var top = left.size; val out = StringBuilder()
        while (top > 0) {
            var over = 0L
            for (i in top - 1 downTo 0) { val v = (over shl 32) or (left[i].toLong() and 0xFFFFFFFFL); left[i] = (v / base).toInt(); over = v % base }
            out.append(over.toInt().digitToChar(base))
            while (top > 0 && left[top - 1] == 0) top--
        }
        return (if (sign < 0) "-" else "") + out.reverse().toString().trimStart('0').ifEmpty { "0" }
    }
    fun negate(): BigInteger = BigInteger(-sign, d)
    fun add(o: BigInteger): BigInteger = when {
        sign == 0 -> o
        o.sign == 0 -> this
        sign == o.sign -> make(sign, plus(d, o.d))
        else -> compare(d, o.d).let { c -> if (c == 0) ZERO else if (c > 0) make(sign, minus(d, o.d)) else make(o.sign, minus(o.d, d)) }
    }
    fun subtract(o: BigInteger): BigInteger = add(o.negate())
    fun multiply(o: BigInteger): BigInteger {
        if (sign == 0 || o.sign == 0) return ZERO
        val r = IntArray(d.size + o.d.size)
        for (i in d.indices) { var carry = 0L; val a = d[i].toLong() and M
            for (j in o.d.indices) { val t = a * (o.d[j].toLong() and M) + (r[i + j].toLong() and M) + carry; r[i + j] = t.toInt(); carry = t ushr 32 }
            r[i + o.d.size] = carry.toInt() }
        return make(sign * o.sign, r)
    }
    /** Never negative, as Java's `mod`. */
    fun mod(o: BigInteger): BigInteger { val r = if (d.size > 7 && o.d contentEquals CURVE) folded(o) else BigInteger(if (sign == 0) 0 else 1, d).rest(o); return if (sign < 0 && r.sign != 0) o.subtract(r) else r }
    /**
     * What is left of a division by 2^255 - 19: a signature asks for it thousands of times. The digits past 256 bits count
     * 38 each, since 2^256 is 38 more than twice that number: folded back on the first ones, no division.
     */
    private fun folded(o: BigInteger): BigInteger {
        var a = d
        while (a.size > 8) {
            val r = IntArray(maxOf(8, a.size - 8) + 2); var c = 0L
            for (i in r.indices) { c += (if (i < 8) a[i].toLong() and M else 0L) + (if (i + 8 < a.size) (a[i + 8].toLong() and M) * 38 else 0L); r[i] = c.toInt(); c = c ushr 32 }
            var n = r.size; while (n > 0 && r[n - 1] == 0) n--
            a = r.copyOf(n)
        }
        var left = make(1, a)
        while (compare(left.d, CURVE) >= 0) left = make(1, minus(left.d, CURVE))
        return left
    }
    /** What is left of a division by [o], both positive (Knuth's algorithm D). */
    private fun rest(o: BigInteger): BigInteger {
        if (o.sign <= 0) throw ArithmeticException("modulus not positive")
        if (compare(d, o.d) < 0) return this
        if (o.d.size == 1) { var r = 0L; val v = o.d[0].toLong() and M; for (i in d.indices.reversed()) r = (((r shl 32) or (d[i].toLong() and M)).toULong() % v.toULong()).toLong(); return make(1, intArrayOf(r.toInt())) }
        val s = o.d.last().countLeadingZeroBits(); val v = left(o.d, s).copyOf(o.d.size); val u = left(d, s).let { if (it.size == d.size) it.copyOf(d.size + 1) else it }
        val n = v.size; val top = v[n - 1].toLong() and M; val next = v[n - 2].toLong() and M
        for (j in u.size - n - 1 downTo 0) {
            val two = ((u[j + n].toLong() and M) shl 32) or (u[j + n - 1].toLong() and M)
            var q = (two.toULong() / top.toULong()).toLong(); var r = (two.toULong() % top.toULong()).toLong()
            while (q > M || (q * next).toULong() > ((r shl 32) or (u[j + n - 2].toLong() and M)).toULong()) { q--; r += top; if (r > M) break }
            var borrow = 0L; var carry = 0L
            for (i in 0 until n) { val p = q * (v[i].toLong() and M) + carry; carry = p ushr 32; val t = (u[i + j].toLong() and M) - borrow - (p and M); u[i + j] = t.toInt(); borrow = if (t < 0) 1 else 0 }
            val t = (u[j + n].toLong() and M) - borrow - carry; u[j + n] = t.toInt()
            if (t < 0) { var c = 0L; for (i in 0 until n) { val k = (u[i + j].toLong() and M) + (v[i].toLong() and M) + c; u[i + j] = k.toInt(); c = k ushr 32 }; u[j + n] += c.toInt() }
        }
        return make(1, right(u.copyOf(n), s))
    }
    fun modPow(e: BigInteger, m: BigInteger): BigInteger { var r = ONE.mod(m); val b = mod(m); for (i in e.bitLength() - 1 downTo 0) { r = r.multiply(r).mod(m); if (e.testBit(i)) r = r.multiply(b).mod(m) }; return r }
    /** For a prime [m] only (Fermat), as every one here is. */
    fun modInverse(m: BigInteger): BigInteger { val a = mod(m); if (a.sign == 0) throw ArithmeticException("BigInteger not invertible."); return a.modPow(m.subtract(TWO), m) }
    fun and(o: BigInteger): BigInteger = bits(o) { a, b -> a and b }
    fun or(o: BigInteger): BigInteger = bits(o) { a, b -> a or b }
    private inline fun bits(o: BigInteger, f: (Int, Int) -> Int): BigInteger { check(sign >= 0 && o.sign >= 0); return make(1, IntArray(maxOf(d.size, o.d.size)) { f(d.getOrElse(it) { 0 }, o.d.getOrElse(it) { 0 }) }) }
    fun shiftLeft(n: Int): BigInteger = make(sign, IntArray(n / 32) + left(d, n % 32))
    fun shiftRight(n: Int): BigInteger { check(sign >= 0); return if (n / 32 >= d.size) ZERO else make(1, right(d.copyOfRange(n / 32, d.size), n % 32)) }
    fun testBit(n: Int): Boolean = n / 32 < d.size && (d[n / 32] ushr (n % 32)) and 1 == 1
    fun setBit(n: Int): BigInteger = or(ONE.shiftLeft(n))
    fun clearBit(n: Int): BigInteger = if (testBit(n)) subtract(ONE.shiftLeft(n)) else this
    fun bitLength(): Int = if (d.isEmpty()) 0 else 32 * d.size - d.last().countLeadingZeroBits()
    /** The most important byte first, with room for the sign, as Java's; of a number that is not negative. */
    fun toByteArray(): ByteArray { check(sign >= 0); val n = bitLength() / 8 + 1; return ByteArray(n) { i -> val at = n - 1 - i; if (at / 4 < d.size) (d[at / 4] ushr (8 * (at % 4))).toByte() else 0 } }
    override fun compareTo(other: BigInteger): Int = if (sign != other.sign) sign.compareTo(other.sign) else sign * compare(d, other.d)
    override fun equals(other: Any?): Boolean = other is BigInteger && compareTo(other) == 0
    override fun hashCode(): Int = sign * d.contentHashCode()

    companion object {
        private const val M = 0xFFFFFFFFL
        /** 2^255 - 19. */
        private val CURVE = intArrayOf(-19, -1, -1, -1, -1, -1, -1, 0x7FFFFFFF)
        val ZERO = BigInteger(0, IntArray(0)); val ONE = BigInteger(1, intArrayOf(1)); val TWO = BigInteger(1, intArrayOf(2))
        fun valueOf(v: Long): BigInteger { val a = kotlin.math.abs(v); return make(if (v < 0) -1 else 1, intArrayOf(a.toInt(), (a ushr 32).toInt())) }
        private fun make(sign: Int, digits: IntArray): BigInteger { var n = digits.size; while (n > 0 && digits[n - 1] == 0) n--; return if (n == 0) BigInteger(0, IntArray(0)) else BigInteger(sign, if (n == digits.size) digits else digits.copyOf(n)) }
        private fun read(text: String): BigInteger { var r = BigInteger(0, IntArray(0)); val ten = valueOf(10); for (c in text.removePrefix("-")) r = r.multiply(ten).add(valueOf(c.digitToInt().toLong())); return if (text.startsWith("-")) r.negate() else r }
        private fun compare(a: IntArray, b: IntArray): Int { if (a.size != b.size) return a.size.compareTo(b.size); for (i in a.indices.reversed()) if (a[i] != b[i]) return a[i].toUInt().compareTo(b[i].toUInt()); return 0 }
        private fun plus(a: IntArray, b: IntArray): IntArray { val r = IntArray(maxOf(a.size, b.size) + 1); var c = 0L; for (i in r.indices) { val t = (a.getOrElse(i) { 0 }.toLong() and M) + (b.getOrElse(i) { 0 }.toLong() and M) + c; r[i] = t.toInt(); c = t ushr 32 }; return r }
        /** [a] is the bigger. */
        private fun minus(a: IntArray, b: IntArray): IntArray { val r = IntArray(a.size); var c = 0L; for (i in r.indices) { val t = (a[i].toLong() and M) - (b.getOrElse(i) { 0 }.toLong() and M) - c; r[i] = t.toInt(); c = if (t < 0) 1 else 0 }; return r }
        private fun left(a: IntArray, n: Int): IntArray = if (n == 0) a.copyOf() else IntArray(a.size + 1) { i -> (if (i < a.size) a[i] shl n else 0) or (if (i > 0) a[i - 1] ushr (32 - n) else 0) }
        private fun right(a: IntArray, n: Int): IntArray = if (n == 0) a else IntArray(a.size) { i -> (a[i] ushr n) or (if (i + 1 < a.size) a[i + 1] shl (32 - n) else 0) }
    }
}
