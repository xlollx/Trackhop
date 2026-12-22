@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitAll
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnAttributes
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * The iPhone's Keychain: encrypted, readable once the phone has been unlocked since it was switched on (a sync may run
 * with the screen off), never in a backup nor on another device. Compiled only so far: it has never run.
 */
class Keychain(private val service: String) : Secrets {
    override fun read(name: String): String? = memScoped {
        val out = alloc<CFTypeRefVar>()
        asked(name) { q ->
            CFDictionarySetValue(q, kSecReturnData, kCFBooleanTrue)
            CFDictionarySetValue(q, kSecMatchLimit, kSecMatchLimitOne)
            SecItemCopyMatching(q, out.ptr)
        }.let { if (it == errSecItemNotFound) return@memScoped null; done(it, "read") }
        (CFBridgingRelease(out.value) as? NSData)?.toBytes()?.decodeToString()
    }

    override fun write(name: String, text: String) {
        val data = text.encodeToByteArray().toData()
        val updated = asked(name) { q -> dictionary { d -> put(d, kSecValueData, data); SecItemUpdate(q, d) } }
        if (updated != errSecItemNotFound) return done(updated, "update")
        done(asked(name) { q ->
            put(q, kSecValueData, data)
            CFDictionarySetValue(q, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            SecItemAdd(q, null)
        }, "add")
    }

    override fun delete(name: String) { asked(name) { SecItemDelete(it) }.let { if (it != errSecItemNotFound) done(it, "delete") } }

    override fun names(): Set<String> = memScoped {
        val out = alloc<CFTypeRefVar>()
        asked(null) { q ->
            CFDictionarySetValue(q, kSecReturnAttributes, kCFBooleanTrue)
            CFDictionarySetValue(q, kSecMatchLimit, kSecMatchLimitAll)
            SecItemCopyMatching(q, out.ptr)
        }.let { if (it == errSecItemNotFound) return@memScoped emptySet(); done(it, "list") }
        val account = CFBridgingRelease(platform.CoreFoundation.CFRetain(kSecAttrAccount))
        (CFBridgingRelease(out.value) as? List<*>).orEmpty().mapNotNullTo(HashSet()) { (it as? Map<*, *>)?.get(account) as? String }
    }

    private fun done(status: Int, what: String) { if (status != errSecSuccess) throw java.io.IOException("Keychain: $what failed ($status)") }

    private fun asked(name: String?, use: (CFMutableDictionaryRef?) -> Int): Int = dictionary { q ->
        CFDictionarySetValue(q, kSecClass, kSecClassGenericPassword)
        put(q, kSecAttrService, service)
        if (name != null) put(q, kSecAttrAccount, name)
        use(q)
    }
    private fun dictionary(use: (CFMutableDictionaryRef?) -> Int): Int {
        val d = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        try { return use(d) } finally { CFRelease(d) }
    }
    /** The dictionary keeps [value] for itself: ours is let go. */
    private fun put(d: CFMutableDictionaryRef?, key: CFStringRef?, value: Any) {
        val v: CFTypeRef? = CFBridgingRetain(value)
        CFDictionarySetValue(d, key, v); CFRelease(v)
    }
}
