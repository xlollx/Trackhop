@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA512

internal fun digest(name: String, b: ByteArray): ByteArray {
    val out = UByteArray(when (name) { "MD5" -> 16; "SHA-1" -> 20; "SHA-256" -> 32; "SHA-512" -> 64; else -> daScrivere("the digest $name") })
    (if (b.isEmpty()) ByteArray(1) else b).usePinned { p ->
        when (name) {
            "MD5" -> CC_MD5(p.addressOf(0), b.size.convert(), out.refTo(0))
            "SHA-1" -> CC_SHA1(p.addressOf(0), b.size.convert(), out.refTo(0))
            "SHA-256" -> CC_SHA256(p.addressOf(0), b.size.convert(), out.refTo(0))
            else -> CC_SHA512(p.addressOf(0), b.size.convert(), out.refTo(0))
        }
    }
    return out.asByteArray()
}

internal fun randomBytes(into: ByteArray) {
    if (into.isNotEmpty()) into.usePinned { platform.posix.arc4random_buf(it.addressOf(0), into.size.convert()) }
}
