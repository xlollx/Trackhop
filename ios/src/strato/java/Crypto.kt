package javax.crypto

import com.xlollx.songport.ios.aesBlocks
import com.xlollx.songport.ios.digest

class AEADBadTagException : java.security.GeneralSecurityException("bad tag")
class NoSuchAlgorithmException(name: String) : java.security.GeneralSecurityException("$name not available")
interface SecretKey : java.security.Key { val encoded: ByteArray }

/** AES-GCM (NIST SP 800-38D), the only cipher of the engine: the blocks are the system's AES, the rest is here. The tag is 16 bytes. */
class Cipher private constructor() {
    private var seals = true
    private var key = ByteArray(0); private var first = ByteArray(16); private var about = ByteArray(0)
    private var h0 = 0L; private var h1 = 0L
    fun init(mode: Int, key: java.security.Key, spec: javax.crypto.spec.AlgorithmParameterSpec) {
        val s = spec as javax.crypto.spec.GCMParameterSpec
        if (s.bits != 128 || s.iv.size != 12) throw java.security.GeneralSecurityException("a nonce of 12 bytes and a tag of 16")
        seals = mode == ENCRYPT_MODE; this.key = (key as SecretKey).encoded; about = ByteArray(0)
        val h = aesBlocks(this.key, ByteArray(16)); h0 = long(h, 0); h1 = long(h, 8)
        first = s.iv + byteArrayOf(0, 0, 0, 1)
    }
    fun updateAAD(b: ByteArray) { about += b }
    fun doFinal(b: ByteArray): ByteArray = doFinal(b, 0, b.size)
    fun doFinal(b: ByteArray, at: Int, length: Int): ByteArray {
        if (seals) { val out = mixed(b, at, length); return out + tag(out, out.size) }
        if (length < 16) throw AEADBadTagException()
        val sealed = b.copyOfRange(at, at + length - 16)
        if (!java.security.MessageDigest.isEqual(tag(sealed, sealed.size), b.copyOfRange(at + length - 16, at + length))) throw AEADBadTagException()
        return mixed(sealed, 0, sealed.size)
    }
    /** The text and the key's stream, one against the other: the same both ways. */
    private fun mixed(b: ByteArray, at: Int, length: Int): ByteArray {
        val out = ByteArray(length); var done = 0; var n = 2
        while (done < length) {
            val some = minOf(length - done, 64 * 1024); val blocks = ByteArray((some + 15) / 16 * 16)
            for (i in blocks.indices step 16) { first.copyInto(blocks, i, 0, 12); for (k in 0..3) blocks[i + 12 + k] = (n ushr (24 - 8 * k)).toByte(); n++ }
            val stream = aesBlocks(key, blocks)
            for (i in 0 until some) out[done + i] = (b[at + done + i].toInt() xor stream[i].toInt()).toByte()
            done += some
        }
        return out
    }
    private fun long(b: ByteArray, at: Int): Long { var v = 0L; for (i in 0..7) v = (v shl 8) or (if (at + i < b.size) b[at + i].toLong() and 0xFF else 0); return v }
    private fun tag(sealed: ByteArray, size: Int): ByteArray {
        // GHASH, four bits at a time.
        val t0 = LongArray(16); val t1 = LongArray(16)
        t0[8] = h0; t1[8] = h1
        var i = 4; while (i > 0) { val low = t1[2 * i] and 1; t1[i] = (t1[2 * i] ushr 1) or (t0[2 * i] shl 63); t0[i] = (t0[2 * i] ushr 1) xor (if (low != 0L) R else 0); i /= 2 }
        i = 2; while (i <= 8) { for (j in 1 until i) { t0[i + j] = t0[i] xor t0[j]; t1[i + j] = t1[i] xor t1[j] }; i *= 2 }
        var y0 = 0L; var y1 = 0L
        fun times() {
            var z0 = 0L; var z1 = 0L
            for (k in 0..31) {
                val n = ((if (k < 16) y1 ushr (4 * k) else y0 ushr (4 * (k - 16))) and 15).toInt()
                if (k > 0) { val low = (z1 and 15).toInt(); z1 = (z1 ushr 4) or (z0 shl 60); z0 = (z0 ushr 4) xor REDUCED[low] }
                z0 = z0 xor t0[n]; z1 = z1 xor t1[n]
            }
            y0 = z0; y1 = z1
        }
        for (part in listOf(about, sealed)) for (at in part.indices step 16) { y0 = y0 xor long(part, at); y1 = y1 xor long(part, at + 8); times() }
        y0 = y0 xor about.size * 8L; y1 = y1 xor size * 8L; times()
        val e = aesBlocks(key, first)
        return ByteArray(16) { k -> (e[k].toInt() xor ((if (k < 8) y0 ushr (56 - 8 * k) else y1 ushr (120 - 8 * k)).toInt())).toByte() }
    }
    companion object {
        const val ENCRYPT_MODE = 1; const val DECRYPT_MODE = 2
        private const val R = -0x1f00000000000000L // 0xE1 at the top.
        private val REDUCED = LongArray(16) { n -> var z = 0L; for (b in 0..3) if (n and (1 shl b) != 0) z = z xor ((0xE1L shl 56) ushr (3 - b)); z }
        fun getInstance(name: String): Cipher = if (name == "AES/GCM/NoPadding") Cipher() else throw NoSuchAlgorithmException(name)
    }
}

/** HMAC (RFC 2104) on the system's digests. */
class Mac private constructor(private val sum: String) {
    private var inner = ByteArray(0); private var outer = ByteArray(0)
    private val held = java.io.ByteArrayOutputStream()
    fun init(key: java.security.Key) {
        val size = if (sum == "SHA-512") 128 else 64
        val k = (key as SecretKey).encoded.let { if (it.size > size) digest(sum, it) else it }.copyOf(size)
        inner = ByteArray(size) { (k[it].toInt() xor 0x36).toByte() }; outer = ByteArray(size) { (k[it].toInt() xor 0x5C).toByte() }
    }
    fun update(b: ByteArray) = held.write(b)
    fun doFinal(b: ByteArray): ByteArray { update(b); return doFinal() }
    fun doFinal(): ByteArray { val all = held.toByteArray(); held.reset(); return digest(sum, outer + digest(sum, inner + all)) }
    companion object {
        fun getInstance(name: String): Mac = Mac(when (name) { "HmacSHA256" -> "SHA-256"; "HmacSHA1" -> "SHA-1"; "HmacSHA512" -> "SHA-512"; "HmacMD5" -> "MD5"; else -> throw NoSuchAlgorithmException(name) })
    }
}

class SecretKeyFactory private constructor() {
    fun generateSecret(s: java.security.KeySpec): SecretKey = (s as javax.crypto.spec.PBEKeySpec).let {
        javax.crypto.spec.SecretKeySpec(com.xlollx.songport.ios.pbkdf2(it.password.concatToString().encodeToByteArray(), it.salt, it.rounds, it.bits / 8), "PBKDF2")
    }
    companion object { fun getInstance(name: String): SecretKeyFactory = if (name == "PBKDF2WithHmacSHA256") SecretKeyFactory() else throw NoSuchAlgorithmException(name) }
}
