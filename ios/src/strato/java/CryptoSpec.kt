package javax.crypto.spec

interface AlgorithmParameterSpec
class GCMParameterSpec(val bits: Int, iv: ByteArray, at: Int = 0, length: Int = iv.size) : AlgorithmParameterSpec { val iv = iv.copyOfRange(at, at + length) }
class IvParameterSpec(val iv: ByteArray) : AlgorithmParameterSpec
class SecretKeySpec(override val encoded: ByteArray, val algorithm: String) : javax.crypto.SecretKey
class PBEKeySpec(val password: CharArray, val salt: ByteArray, val rounds: Int, val bits: Int) : java.security.KeySpec { fun clearPassword() = password.fill(' ') }
