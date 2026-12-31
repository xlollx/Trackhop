package javax.crypto

import com.xlollx.songport.ios.aesBlocks
import com.xlollx.songport.ios.digest

class AEADBadTagException : java.security.GeneralSecurityException("bad tag")
class NoSuchAlgorithmException(name: String) : java.security.GeneralSecurityException("$name not available")
interface SecretKey : java.security.Key { val encoded: ByteArray }

/**
 * AES-GCM (NIST SP 800-38D): the blocks are the system's AES, the rest is here. The tag is 16 bytes. And the counter mode it
 * is made of by itself ([plain]), a piece at a time.
 */
class Cipher private constructor(private val plain: Boolean) {
    private var count = ByteArray(16); private var stream = ByteArray(0); private var used = 0
    private var seals = true
    private var key = ByteArray(0); private var first = ByteArray(16); private var about = ByteArray(0)
    private var h0 = 0L; private var h1 = 0L
    fun init(mode: Int, key: java.security.Key, spec: javax.crypto.spec.AlgorithmParameterSpec) {
        if (plain) { count = (spec as javax.crypto.spec.IvParameterSpec).iv.copyOf(); this.key = (key as SecretKey).encoded; stream = ByteArray(0); used = 0; return }
        val s = spec as javax.crypto.spec.GCMParameterSpec
        if (s.bits != 128 || s.iv.size != 12) throw java.security.GeneralSecurityException("a nonce of 12 bytes and a tag of 16")
        seals = mode == ENCRYPT_MODE; this.key = (key as SecretKey).encoded; about = ByteArray(0)
        val h = aesBlocks(this.key, ByteArray(16)); h0 = long(h, 0); h1 = long(h, 8)
        first = s.iv + byteArrayOf(0, 0, 0, 1)
    }
    fun updateAAD(b: ByteArray) { about += b }
    /** Only the counter mode gives anything before its end; null for nothing, as Java. */
    fun update(b: ByteArray, at: Int = 0, length: Int = b.size): ByteArray? {
        check(plain) { "this cipher gives its text at the end" }
        if (length == 0) return null
        val out = ByteArray(length); var done = 0
        while (done < length) {
            if (used == stream.size) {
                val blocks = ByteArray(((length - done + 15) / 16).coerceAtMost(4096) * 16)
                for (i in blocks.indices step 16) { count.copyInto(blocks, i); for (k in 15 downTo 0) { count[k]++; if (count[k] != 0.toByte()) break } }
                stream = aesBlocks(key, blocks); used = 0
            }
            val n = minOf(length - done, stream.size - used)
            for (i in 0 until n) out[done + i] = (b[at + done + i].toInt() xor stream[used + i].toInt()).toByte()
            done += n; used += n
        }
        return out
    }
    fun doFinal(): ByteArray = if (plain) ByteArray(0) else doFinal(ByteArray(0))
    fun doFinal(b: ByteArray): ByteArray = doFinal(b, 0, b.size)
    fun doFinal(b: ByteArray, at: Int, length: Int): ByteArray {
        if (plain) return update(b, at, length) ?: ByteArray(0)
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
        fun getInstance(name: String): Cipher = if (name == "AES/GCM/NoPadding") Cipher(false) else if (name == "AES/CTR/NoPadding") Cipher(true) else throw NoSuchAlgorithmException(name)
    }
}

/** What [c] makes of [input], as it is read. */
class CipherInputStream(private val input: java.io.InputStream, private val c: Cipher) : java.io.InputStream() {
    private val raw = ByteArray(8192); private var made = ByteArray(0); private var at = 0; private var ended = false
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
    override fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        while (this.at == made.size) {
            if (ended) return -1
            val n = input.read(raw, 0, raw.size)
            if (n < 0) ended = true
            made = (if (n < 0) c.doFinal() else c.update(raw, 0, n)) ?: ByteArray(0); this.at = 0
        }
        val n = minOf(length, made.size - this.at); made.copyInto(into, at, this.at, this.at + n); this.at += n; return n
    }
    override fun close() = input.close()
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
