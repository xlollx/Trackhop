package javax.crypto

import com.xlollx.songport.ios.daScrivere

class AEADBadTagException : java.security.GeneralSecurityException("bad tag")
interface SecretKey : java.security.Key { val encoded: ByteArray }
class Cipher {
    fun init(mode: Int, key: java.security.Key, spec: javax.crypto.spec.AlgorithmParameterSpec) {}
    fun updateAAD(b: ByteArray) {}
    fun doFinal(b: ByteArray): ByteArray = daScrivere("AES-GCM")
    fun doFinal(b: ByteArray, at: Int, length: Int): ByteArray = daScrivere("AES-GCM")
    companion object { const val ENCRYPT_MODE = 1; const val DECRYPT_MODE = 2
        fun getInstance(name: String): Cipher = daScrivere("AES-GCM (backups and shared playlists, out of the alpha)") }
}
class Mac { fun init(key: java.security.Key) {}
    fun doFinal(b: ByteArray): ByteArray = daScrivere("HMAC")
    companion object { fun getInstance(name: String): Mac = daScrivere("HMAC") } }
class SecretKeyFactory { fun generateSecret(s: java.security.KeySpec): SecretKey = daScrivere("PBKDF2")
    companion object { fun getInstance(name: String): SecretKeyFactory = daScrivere("PBKDF2 (backups, out of the alpha)") } }
