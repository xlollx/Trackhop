package com.xlollx.songport.ios

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.net.json
import com.xlollx.songport.platform.KeyValues
import java.io.File

/** Small secret texts by name: the Keychain on an iPhone (src/ios), a map in the tests. A failure is an exception. */
interface Secrets {
    fun read(name: String): String?
    /** Kept, on the disk, before it returns: a service that renews its token has already retired the old one. */
    fun write(name: String, text: String)
    fun delete(name: String)
    fun names(): Set<String>
}

/** The engine's sign-ins, one secret each. One that cannot be read is as if not there: the person signs in again. */
class Vault(private val secrets: Secrets) : TokenVault {
    override fun get(providerId: String): Tokens? = secrets.read(providerId)?.let { t -> runCatching { json.decodeFromString(Tokens.serializer(), t) }.getOrNull() }
    override fun set(providerId: String, tokens: Tokens) = secrets.write(providerId, json.encodeToString(Tokens.serializer(), tokens))
    override fun clear(providerId: String) = secrets.delete(providerId)
    override fun ids(): Set<String> = secrets.names()
}

/** The engine's small settings of one name, in a file of their own written whole or not at all. */
class FileValues(private val file: File) : KeyValues {
    private val all: MutableMap<String, String> = runCatching { json.decodeFromString<Map<String, String>>(file.readText()).toMutableMap() }.getOrElse { HashMap() }
    private inline fun <T> alone(block: () -> T): T { Monitor.enter(this); try { return block() } finally { Monitor.exit(this) } }
    override fun get(key: String): String? = alone { all[key] }
    override fun set(key: String, value: String) = alone { if (all.put(key, value) != value) save() }
    override val size: Int get() = alone { all.size }
    override fun clear() = alone { all.clear(); save() }
    private fun save() = AtomicFiles.write(file, json.encodeToString<Map<String, String>>(all))
}
