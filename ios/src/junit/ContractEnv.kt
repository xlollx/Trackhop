// The Env of the engine's tests (android/core, contract/ContractSupport.kt) without the mock server, which is JVM only.
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.contract

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.providers.MusicProvider
import kotlinx.cinterop.toKString
import java.io.File

class ContractEnv : Env {
    // As android/core/build.gradle does for its tests: no lookups in the public catalogues.
    init { java.lang.System.setProperty("trackhop.catalogLookups", "off") }
    override val dataDir = File((platform.posix.getenv("TMPDIR")?.toKString() ?: "build") + "/prova/" + java.util.UUID.randomUUID()).apply { mkdirs() }
    override val store = FileStore(dataDir)
    private val vault = HashMap<String, Tokens>()
    override val tokens = object : TokenVault {
        override fun get(providerId: String) = vault[providerId]
        override fun set(providerId: String, tokens: Tokens) { vault[providerId] = tokens }
        override fun clear(providerId: String) { vault.remove(providerId) }
        override fun ids(): Set<String> = vault.keys.toSet()
    }
    override val redirectUri = "songport://callback"
    val logs: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    override fun text(name: String, vararg args: Any) = name + if (args.isEmpty()) "" else args.joinToString(",", "(", ")")
    override fun log(tag: String, message: String) { logs += "[$tag] $message" }
    override fun startAuth(provider: MusicProvider, mode: AuthMode) = Unit
    private val kv = HashMap<String, KeyValues>()
    override fun keyValues(name: String): KeyValues = kv.getOrPut(name) {
        val m = HashMap<String, String>()
        object : KeyValues {
            override fun get(key: String) = m[key]
            override fun set(key: String, value: String) { m[key] = value }
            override val size get() = m.size
            override fun clear() = m.clear()
        }
    }
    var shrink: (ByteArray) -> ByteArray? = { null }
    override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? = shrink(raw)
}
