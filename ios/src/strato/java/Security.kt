package java.security

import com.xlollx.songport.ios.daScrivere

open class GeneralSecurityException(message: String? = null) : Exception(message)

class MessageDigest private constructor(private val name: String) {
    private val held = java.io.ByteArrayOutputStream()
    fun update(bytes: ByteArray) { held.write(bytes) }
    fun digest(bytes: ByteArray): ByteArray { update(bytes); return digest() }
    fun digest(): ByteArray = com.xlollx.songport.ios.digest(name, held.toByteArray()).also { held.reset() }
    fun update(bytes: ByteArray, at: Int, length: Int) = held.write(bytes, at, length)
    fun update(b: Byte) = held.write(b.toInt())
    fun reset() = held.reset()
    companion object {
        fun getInstance(name: String) = MessageDigest(name)
        /** In the same time whatever the first difference is. */
        fun isEqual(a: ByteArray?, b: ByteArray?): Boolean { if (a == null || b == null) return a === b; if (a.size != b.size) return false; var x = 0; for (i in a.indices) x = x or (a[i].toInt() xor b[i].toInt()); return x == 0 }
    }
}

class SecureRandom {
    fun nextBytes(into: ByteArray) = com.xlollx.songport.ios.randomBytes(into)
    fun nextInt(): Int { val b = ByteArray(4); nextBytes(b); return b.fold(0) { v, x -> (v shl 8) or (x.toInt() and 0xFF) } }
    /** Every number as likely as the others: the few at the top that would tip it are drawn again. */
    fun nextInt(until: Int): Int { val top = (1L shl 32) / until * until; while (true) { val v = nextInt().toLong() and 0xFFFFFFFFL; if (v < top) return (v % until).toInt() } }
}

class SignatureException(message: String? = null) : GeneralSecurityException(message)

interface Key
interface PrivateKey : Key
interface PublicKey : Key
interface KeySpec
class KeyFactory { fun generatePrivate(s: KeySpec): PrivateKey = daScrivere("signatures"); fun generatePublic(s: KeySpec): PublicKey = daScrivere("signatures")
    companion object { fun getInstance(name: String): KeyFactory = throw GeneralSecurityException("$name not available") } } // The engine then signs with its own code (Ed25519.kt).
class Signature {
    fun initSign(k: PrivateKey) {}
    fun initVerify(k: PublicKey) {}
    fun update(b: ByteArray) {}
    fun sign(): ByteArray = daScrivere("signatures")
    fun verify(b: ByteArray): Boolean = daScrivere("signatures")
    companion object { fun getInstance(name: String): Signature = throw GeneralSecurityException("$name not available") }
}
