// AES and PBKDF2 in plain Kotlin, for the tests on Linux only (the iPhone uses the system's, src/ios/Crypto.kt).
package com.xlollx.songport.ios

private val SBOX = IntArray(256).also { s ->
    var p = 1; var q = 1
    do {
        p = (p xor (p shl 1) xor (if (p and 0x80 != 0) 0x11B else 0)) and 0xFF
        q = q xor (q shl 1); q = q xor (q shl 2); q = q xor (q shl 4); q = q and 0xFF; if (q and 0x80 != 0) q = q xor 0x09
        fun r(n: Int) = ((q shl n) or (q ushr (8 - n))) and 0xFF
        s[p] = q xor r(1) xor r(2) xor r(3) xor r(4) xor 0x63
    } while (p != 1)
    s[0] = 0x63
}
internal fun aesBlocks(key: ByteArray, blocks: ByteArray): ByteArray {
    val nk = key.size / 4; val rounds = nk + 6
    val w = Array(4 * (rounds + 1)) { IntArray(4) }
    for (i in 0 until nk) for (k in 0..3) w[i][k] = key[4 * i + k].toInt() and 0xFF
    var rcon = 1
    for (i in nk until w.size) {
        var t = w[i - 1].copyOf()
        if (i % nk == 0) { t = intArrayOf(SBOX[t[1]] xor rcon, SBOX[t[2]], SBOX[t[3]], SBOX[t[0]]); rcon = (rcon shl 1) xor (if (rcon and 0x80 != 0) 0x11B else 0) }
        else if (nk > 6 && i % nk == 4) t = IntArray(4) { SBOX[t[it]] }
        for (k in 0..3) w[i][k] = w[i - nk][k] xor t[k]
    }
    val out = ByteArray(blocks.size)
    for (at in blocks.indices step 16) {
        var s = IntArray(16) { (blocks[at + it].toInt() and 0xFF) xor w[it / 4][it % 4] }
        for (r in 1..rounds) {
            val m = IntArray(16) { SBOX[s[(it / 4 + it % 4) % 4 * 4 + it % 4]] }
            if (r < rounds) for (c in 0..3) {
                val a = IntArray(4) { m[4 * c + it] }; val all = a[0] xor a[1] xor a[2] xor a[3]
                for (k in 0..3) { val two = a[k] xor a[(k + 1) % 4]; m[4 * c + k] = a[k] xor all xor (((two shl 1) xor (if (two and 0x80 != 0) 0x11B else 0)) and 0xFF) }
            }
            s = IntArray(16) { m[it] xor w[4 * r + it / 4][it % 4] }
        }
        for (i in 0..15) out[at + i] = s[i].toByte()
    }
    return out
}
internal fun pbkdf2(password: ByteArray, salt: ByteArray, rounds: Int, size: Int): ByteArray {
    val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(password, "")) }
    var out = ByteArray(0); var n = 1
    while (out.size < size) {
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, n.toByte())); val t = u.copyOf()
        repeat(rounds - 1) { u = mac.doFinal(u); for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte() }
        out += t; n++
    }
    return out.copyOf(size)
}
/** SHA-512, whose constants are the first 64 bits of the roots of the first primes: found with whole numbers. */
internal fun sha512(b: ByteArray): ByteArray {
    val h = K512.second.copyOf()
    val m = b + byteArrayOf(0x80.toByte()) + ByteArray((111 - b.size).mod(128)) + ByteArray(16) { i -> if (i < 8) 0 else (b.size * 8L ushr (120 - 8 * i)).toByte() }
    for (at in m.indices step 128) {
        val w = LongArray(80); for (i in 0..15) w[i] = (0..7).fold(0L) { v, k -> (v shl 8) or (m[at + 8 * i + k].toLong() and 0xFF) }
        for (i in 16..79) w[i] = w[i - 16] + (w[i - 15].rotateRight(1) xor w[i - 15].rotateRight(8) xor (w[i - 15] ushr 7)) + w[i - 7] + (w[i - 2].rotateRight(19) xor w[i - 2].rotateRight(61) xor (w[i - 2] ushr 6))
        val v = h.copyOf()
        for (i in 0..79) {
            val t = v[7] + (v[4].rotateRight(14) xor v[4].rotateRight(18) xor v[4].rotateRight(41)) + ((v[4] and v[5]) xor (v[4].inv() and v[6])) + K512.first[i] + w[i]
            val u = (v[0].rotateRight(28) xor v[0].rotateRight(34) xor v[0].rotateRight(39)) + ((v[0] and v[1]) xor (v[0] and v[2]) xor (v[1] and v[2]))
            for (k in 7 downTo 1) v[k] = v[k - 1]
            v[4] += t; v[0] = t + u
        }
        for (i in 0..7) h[i] += v[i]
    }
    return ByteArray(64) { i -> (h[i / 8] ushr (56 - 8 * (i % 8))).toByte() }
}
private val K512: Pair<LongArray, LongArray> by lazy {
    val big = { n: Int -> java.math.BigInteger.valueOf(n.toLong()) }
    val primes = generateSequence(2) { it + 1 }.filter { n -> (2 until n).none { n % it == 0 } }.take(80).toList()
    // The biggest r with r^of <= n * 2^(64*of): its low 64 bits are those after the point.
    fun root(n: Int, of: Int): Long { val goal = big(n).shiftLeft(64 * of); var r = java.math.BigInteger.ZERO
        for (bit in 69 downTo 0) { val t = r.setBit(bit); var p = t; repeat(of - 1) { p = p.multiply(t) }; if (p <= goal) r = t }
        return r.toByteArray().takeLast(8).fold(0L) { v, x -> (v shl 8) or (x.toLong() and 0xFF) } }
    LongArray(80) { root(primes[it], 3) } to LongArray(8) { root(primes[it], 2) }
}
