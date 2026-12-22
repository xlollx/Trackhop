package java.security

import com.xlollx.songport.ios.daScrivere

open class GeneralSecurityException(message: String? = null) : Exception(message)

class MessageDigest private constructor(private val name: String) {
    private val held = java.io.ByteArrayOutputStream()
    fun update(bytes: ByteArray) { held.write(bytes) }
    fun digest(bytes: ByteArray): ByteArray { update(bytes); return digest() }
    fun digest(): ByteArray = com.xlollx.songport.ios.digest(name, held.toByteArray())
    companion object { fun getInstance(name: String) = MessageDigest(name) }
}

class SecureRandom { fun nextBytes(into: ByteArray) = com.xlollx.songport.ios.randomBytes(into) }

class SignatureException(message: String? = null) : GeneralSecurityException(message)

interface Key
interface PrivateKey : Key
interface PublicKey : Key
interface KeySpec
class KeyFactory { fun generatePrivate(s: KeySpec): PrivateKey = daScrivere("signatures"); fun generatePublic(s: KeySpec): PublicKey = daScrivere("signatures")
    companion object { fun getInstance(name: String): KeyFactory = daScrivere("signatures (shared playlists, out of the alpha)") } }
class Signature {
    fun initSign(k: PrivateKey) {}
    fun initVerify(k: PublicKey) {}
    fun update(b: ByteArray) {}
    fun sign(): ByteArray = daScrivere("signatures")
    fun verify(b: ByteArray): Boolean = daScrivere("signatures")
    companion object { fun getInstance(name: String): Signature = daScrivere("signatures (shared playlists, out of the alpha)") }
}
