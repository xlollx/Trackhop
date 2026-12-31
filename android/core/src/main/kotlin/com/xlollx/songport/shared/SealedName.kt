package com.xlollx.songport.shared

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** AES-256-GCM as the shared playlists use it: nonce (12 bytes), then the ciphertext and its 16-byte tag. */
internal object Gcm {
    const val NONCE = 12
    const val TAG_BITS = 128
    private val random = SecureRandom()

    fun seal(key: SecretKeySpec, plain: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        c.updateAAD(aad)
        return nonce + c.doFinal(plain)
    }

    /** What [sealed] holds, or null when it was not sealed with this key and [aad], or was changed since. */
    fun open(key: SecretKeySpec, sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size < NONCE + TAG_BITS / 8) return null
        return runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE))
            c.updateAAD(aad)
            c.doFinal(sealed, NONCE, sealed.size - NONCE)
        }.getOrNull()
    }

    fun key(secret: ByteArray, label: ByteArray): SecretKeySpec =
        SecretKeySpec(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }.doFinal(label), "AES")
}

/**
 * The name a follower chose, for whoever shares the playlist and nobody else ([PlaylistFollow]): the link holds the
 * channel's key, so all who have it read what is there. Sealed to the creator's public key, which the link carries:
 * a key pair made for this once and the creator's key make a secret together ([Ed25519.shared]) that only the
 * creator's private key finds again. Tied to the group and to the member whose card it is on; always the same
 * length, which says nothing of the name's.
 */
internal object SealedName {
    const val MAX_NAME = 40
    /** 40 characters of UTF-16 are 120 bytes of UTF-8 at most. */
    private const val PADDED = 128
    private const val KEY_BYTES = 32
    /** The one-time public key, the nonce, the name and the tag, in base64url. */
    val TEXT = Regex("[A-Za-z0-9_-]{${((KEY_BYTES + Gcm.NONCE + PADDED + Gcm.TAG_BITS / 8) * 8 + 5) / 6}}")

    private fun key(secret: ByteArray, once: ByteArray, creator: ByteArray) = Gcm.key(secret, "trackhop-name-1".toByteArray() + once + creator)
    private fun aad(groupId: String, member: String) = canon("trackhop-name-1", groupId, member)

    /** [name] (at most [MAX_NAME] characters) for [creator], on the card of [member]; null when that is no usable key. */
    fun seal(name: String, groupId: String, member: String, creator: String): String? {
        val to = B64.decode(creator) ?: return null
        val once = Ed25519.newPrivateKey()
        val public = Ed25519.publicKey(once)
        val secret = Ed25519.shared(once, to) ?: return null
        val plain = name.toByteArray(Charsets.UTF_8).also { require(it.size <= PADDED) { "name too long" } }.copyOf(PADDED)
        return B64.encode(public + Gcm.seal(key(secret, public, to), plain, aad(groupId, member)))
    }

    /** The name in [sealed], for the creator [me]; null when it is not for them, or was on another's card. */
    fun open(sealed: String, groupId: String, member: String, me: Identity): String? {
        val bytes = B64.decode(sealed)?.takeIf { it.size > KEY_BYTES } ?: return null
        val once = bytes.copyOf(KEY_BYTES)
        val secret = Ed25519.shared(me.seed, once) ?: return null
        val plain = Gcm.open(key(secret, once, B64.decode(me.id)!!), bytes.copyOfRange(KEY_BYTES, bytes.size), aad(groupId, member)) ?: return null
        return plain.toString(Charsets.UTF_8).trimEnd('\u0000').takeIf { plain(it, MAX_NAME) }
    }
}
