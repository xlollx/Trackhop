package java.math

import com.xlollx.songport.ios.daScrivere

class BigDecimal(private val v: Double) {
    constructor(text: String) : this(text.toDouble())
    fun movePointLeft(n: Int): BigDecimal { var u = 1.0; repeat(n) { u *= 10 }; return BigDecimal(v / u) }
    fun toDouble(): Double = v
}
/** Only for the signatures of shared playlists (Ed25519.kt), out of the alpha. */
class BigInteger(text: String) : Comparable<BigInteger> {
    constructor(sign: Int, bytes: ByteArray) : this("")
    fun add(o: BigInteger): BigInteger = no(); fun subtract(o: BigInteger): BigInteger = no(); fun multiply(o: BigInteger): BigInteger = no()
    fun mod(o: BigInteger): BigInteger = no(); fun modInverse(o: BigInteger): BigInteger = no(); fun modPow(e: BigInteger, m: BigInteger): BigInteger = no()
    infix fun and(o: BigInteger): BigInteger = no(); infix fun or(o: BigInteger): BigInteger = no()
    operator fun plus(o: BigInteger): BigInteger = no(); operator fun minus(o: BigInteger): BigInteger = no(); operator fun times(o: BigInteger): BigInteger = no()
    infix fun shl(n: Int): BigInteger = no(); infix fun shr(n: Int): BigInteger = no()
    fun shiftLeft(n: Int): BigInteger = no(); fun shiftRight(n: Int): BigInteger = no(); fun setBit(n: Int): BigInteger = no(); fun clearBit(n: Int): BigInteger = no()
    fun testBit(n: Int): Boolean = no(); fun bitLength(): Int = no(); fun signum(): Int = no(); fun toByteArray(): ByteArray = no()
    override fun compareTo(other: BigInteger): Int = no()
    private fun no(): Nothing = daScrivere("big numbers (shared playlists, out of the alpha)")
    companion object { val ZERO = BigInteger("0"); val ONE = BigInteger("1"); val TWO = BigInteger("2"); fun valueOf(v: Long): BigInteger = BigInteger(v.toString()) }
}
