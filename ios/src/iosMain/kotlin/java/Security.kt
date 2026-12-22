@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.security

import com.xlollx.songport.ios.daScrivere
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA512

open class GeneralSecurityException(message: String? = null) : Exception(message)

class MessageDigest private constructor(private val name: String) {
    private val held = java.io.ByteArrayOutputStream()
    fun update(bytes: ByteArray) { held.write(bytes) }
    fun digest(bytes: ByteArray): ByteArray { update(bytes); return digest() }
    fun digest(): ByteArray {
        val b = held.toByteArray()
        val out = UByteArray(when (name) { "MD5" -> 16; "SHA-1" -> 20; "SHA-256" -> 32; "SHA-512" -> 64; else -> daScrivere("the digest $name") })
        val room = if (b.isEmpty()) ByteArray(1) else b
        room.usePinned { p ->
            when (name) {
                "MD5" -> CC_MD5(p.addressOf(0), b.size.convert(), out.refTo(0))
                "SHA-1" -> CC_SHA1(p.addressOf(0), b.size.convert(), out.refTo(0))
                "SHA-256" -> CC_SHA256(p.addressOf(0), b.size.convert(), out.refTo(0))
                else -> CC_SHA512(p.addressOf(0), b.size.convert(), out.refTo(0))
            }
        }
        return out.asByteArray()
    }
    companion object { fun getInstance(name: String) = MessageDigest(name) }
}

class SecureRandom { fun nextBytes(into: ByteArray) { into.usePinned { platform.posix.arc4random_buf(it.addressOf(0), into.size.convert()) } } }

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
