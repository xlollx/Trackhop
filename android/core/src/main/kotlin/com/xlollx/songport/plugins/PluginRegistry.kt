package com.xlollx.songport.plugins

import com.xlollx.songport.net.Http
import com.xlollx.songport.shared.Ed25519
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * The plugin registry (the repository xlollx/trackhop-plugins): one static index.json listing every
 * plugin, and index.json.sig next to it, the Ed25519 signature of index.json's exact bytes (base64)
 * made by the registry's CI with a key kept in its secrets. Only an index signed by one of
 * [PINNED_KEYS] is ever used; a plugin not in it does not exist for Trackhop (no "add by address").
 *
 * The last good index is kept in [dir] with its signature (checked again when read back) and asked
 * for again once a day ([refreshIfStale]). A refresh that fails keeps the copy held; an index older
 * than it ([PluginIndex.generated]) is refused, so an old signed index cannot bring back a plugin
 * the registry took off.
 */
class PluginRegistry(
    private val dir: File,
    private val keys: List<ByteArray> = PINNED_KEYS,
    private val indexUrl: String = INDEX_URL,
    private val fetch: suspend (String) -> ByteArray = ::download,
    private val now: () -> Long = System::currentTimeMillis,
) {
    class Refused(message: String) : Exception(message)

    companion object {
        const val INDEX_URL = "https://raw.githubusercontent.com/xlollx/trackhop-plugins/main/index.json"
        const val REFRESH_MS = 24 * 3_600_000L
        const val MAX_INDEX_BYTES = 1_000_000

        /**
         * The registry's public keys (raw 32 bytes, base64). Empty until the registry's key is made
         * (docs/plugins/DECISIONS.md, "Keys"): with none, every index is refused and the catalogue
         * stays empty. A second key is added here before a rotation, the old one removed a release later.
         */
        val PINNED_KEYS: List<ByteArray> = listOf<String>().map { Base64.getDecoder().decode(it) }

        /** GET [url], at most [MAX_INDEX_BYTES]: no cookies, no redirect to another host. */
        suspend fun download(url: String): ByteArray = withContext(Dispatchers.IO) {
            val client = Http.client.newBuilder().callTimeout(30, TimeUnit.SECONDS).followRedirects(false).build()
            client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val src = r.body?.source() ?: throw IOException("empty answer")
                if (src.request(MAX_INDEX_BYTES + 1L)) throw IOException("index larger than $MAX_INDEX_BYTES bytes")
                src.buffer.readByteArray()
            }
        }
    }

    private val indexFile get() = File(dir, "index.json")
    private val sigFile get() = File(dir, "index.json.sig")
    private val stampFile get() = File(dir, "fetched")

    @Volatile private var held: PluginIndex? = null
    @Volatile private var loaded = false

    /** Why the last refresh failed, for the catalogue's page; null after a good one. */
    @Volatile var lastError: String? = null
        private set

    /** The index held (verified), or null when there is none yet. */
    fun index(): PluginIndex? {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                held = runCatching { verify(indexFile.readBytes(), sigFile.readBytes()) }.getOrNull()
                loaded = true
            }
        }
        return held
    }

    /** When the index was last fetched and accepted (epoch ms), 0 for never. */
    fun refreshedAt(): Long = runCatching { stampFile.readText().trim().toLong() }.getOrDefault(0L)

    /**
     * [bytes] with its [sig] (base64 text) as an index, or [Refused] with why: no key signed it, it
     * is no index, or it is not format 1. Plugins with problems of their own are left out of it.
     */
    fun verify(bytes: ByteArray, sig: ByteArray): PluginIndex {
        if (keys.isEmpty()) throw Refused("this build has no registry key")
        val signature = runCatching { Base64.getDecoder().decode(String(sig, Charsets.US_ASCII).trim()) }.getOrNull()
            ?.takeIf { it.size == 64 } ?: throw Refused("the signature is not 64 bytes of base64")
        if (keys.none { Ed25519.verify(it, bytes, signature) }) throw Refused("the index is not signed by the registry's key")
        val index = runCatching { PluginManifests.parseIndex(String(bytes, Charsets.UTF_8)) }.getOrElse { throw Refused("not an index: ${it.message?.take(120)}") }
        PluginManifests.indexProblems(index).takeIf { it.isNotEmpty() }?.let { throw Refused(it.joinToString("; ")) }
        return index.copy(plugins = index.plugins.filter { PluginManifests.problems(it).isEmpty() })
    }

    /** Fetches, checks and keeps the index; the one held stays when anything goes wrong. */
    suspend fun refresh(): PluginIndex {
        attempted = now()
        try {
            if (keys.isEmpty()) throw Refused("this build has no registry key")
            val bytes = fetch(indexUrl)
            val sig = fetch("$indexUrl.sig")
            val fresh = verify(bytes, sig)
            index()?.let { old ->
                if (java.time.Instant.parse(fresh.generated).isBefore(java.time.Instant.parse(old.generated))) throw Refused("the registry sent an index older than the one held")
            }
            synchronized(this) {
                dir.mkdirs()
                write(indexFile, bytes); write(sigFile, sig); write(stampFile, now().toString().toByteArray())
                held = fresh; loaded = true; lastError = null
            }
            return fresh
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            throw e
        }
    }

    @Volatile private var attempted = 0L

    /**
     * [refresh] when the last good one is more than a day old, at most once an hour while it fails:
     * true when it was refreshed, false when it failed ([lastError] says why), null when not due.
     */
    suspend fun refreshIfStale(): Boolean? {
        if (now() - refreshedAt() < REFRESH_MS && index() != null) return null
        if (attempted != 0L && now() - attempted < 3_600_000L) return null
        return try {
            refresh(); true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun write(f: File, bytes: ByteArray) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw IOException("cannot write ${f.name}") }
    }
}
