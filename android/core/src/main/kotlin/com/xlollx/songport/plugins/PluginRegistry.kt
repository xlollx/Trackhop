package com.xlollx.songport.plugins

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.shared.Ed25519
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Base64

/**
 * The plugin registry (`xlollx/trackhop-plugins`, published on GitHub Pages): where its files are,
 * and the key they must be signed with. Every file Trackhop reads from it ([PluginCatalog]) comes with a detached Ed25519 signature (`<file>.sig`, base64) made by the registry's
 * publishing workflow; a file whose signature does not check against [KEYS] is not used, nor is any
 * file while [KEYS] is empty.
 */
object PluginRegistry {
    /** Its Pages site. Nothing asks it while [PluginsSwitch] is off. */
    const val BASE = "https://xlollx.github.io/trackhop-plugins"

    /**
     * The registry's Ed25519 public keys (its list, and our notices: notify/SiteNotices), base64 of the raw 32 bytes (`openssl pkey -pubout -outform
     * DER | tail -c 32 | base64`). More than one during a key change (plugins-registry/docs/publishing.md). The
     * private half is only in the registry's publishing workflow.
     */
    val KEYS: List<String> = listOf("tuIh7hMExOiL9cw6TRBpCBp0IYZqDWRCYsIjJGfe/Ss=")

    /** [KEYS] (or [encoded]) as usable public keys; malformed or weak ones are dropped. */
    fun keys(encoded: List<String> = KEYS): List<ByteArray> = encoded.mapNotNull { k ->
        runCatching { Base64.getDecoder().decode(k.trim()) }.getOrNull()?.takeIf { it.size == 32 && Ed25519.usableKey(it) }
    }

    /** The largest index Trackhop reads. */
    const val MAX_INDEX_BYTES = 1_000_000L

    /** Checked once a day; earlier only when the user asks. */
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    /** A list written more than this ahead of now is refused: kept, it would make every later one "older". */
    const val MAX_AHEAD_MS = 24 * 60 * 60 * 1000L

    /** The registry signs its list again every week: one older than this is said to be old ([RegistryProblem.STALE]). */
    const val STALE_AFTER_MS = 30 * 24 * 60 * 60 * 1000L

    /** Nothing is added from a list older than this: whoever keeps serving an old one could offer again a plugin taken out since. */
    const val ADD_WITHIN_MS = 10 * 24 * 60 * 60 * 1000L
}

/** Why the registry's latest file is not in use (the last good copy, if any, still is). */
enum class RegistryProblem {
    /** No registry key in this build ([PluginRegistry.KEYS]): nothing from the registry is used. */
    NOT_CONFIGURED,
    /** No connection, or no answer in time. */
    OFFLINE,
    /** The registry answered with an error, or could not be reached for another reason. */
    UNAVAILABLE,
    /** The file is not signed with the registry's key. */
    BAD_SIGNATURE,
    /** Signed, but not a file this Trackhop can read, or the other list under this one's name. */
    BAD_FILE,
    /** Older than the copy already here. */
    ROLLBACK,
    /**
     * In use, but written long ago ([PluginRegistry.STALE_AFTER_MS]): someone may be serving an old copy,
     * so what was taken out since is not known. Said, and nothing is switched off for it.
     */
    STALE,
    /** Written in a newer format: this Trackhop needs an update to read it. */
    NEEDS_NEWER_APP;

    /** What the page says, by its string's name, when it has no list to show because of this. */
    val emptyText: String get() = when (this) {
        OFFLINE -> "plugins26_list_unreachable"
        BAD_SIGNATURE, BAD_FILE, ROLLBACK -> "plugins26_list_refused"
        // An error of the site is also what it answers before the list is published.
        NOT_CONFIGURED, UNAVAILABLE, STALE, NEEDS_NEWER_APP -> "plugins24_catalog_empty"
    }
}

/**
 * One signed file of the registry, cached in [dir]: the last good copy is kept and used when the
 * network is not there. A copy is good when its signature checks; a newer download replaces it only
 * when it is good too and not older ([generatedOf]: the time the registry wrote it), so an old
 * file served again cannot bring back a plugin the registry has taken out. That time is read from the
 * copy and remembered beside it too: with either of the two damaged, an older file is still refused.
 */
internal class SignedFile(
    private val dir: File,
    private val name: String,
    private val base: String,
    private val keys: List<ByteArray>,
    private val net: PluginNet,
    private val clock: () -> Long,
    private val maxBytes: Long,
    private val generatedOf: (String) -> Long?,
    /** Why a signed file cannot be read by this Trackhop (a newer format...): it then never replaces the copy. */
    private val unreadable: (String) -> RegistryProblem? = { null },
    /**
     * What stands before the file's bytes in what is signed, for a file that is not a list of plugins (notify/SiteNotices):
     * one key signs both, and neither can pass for the other whatever it is named.
     */
    private val signedAs: String = "",
) {
    class Loaded(val text: String, val checkedAt: Long)

    class Outcome(val loaded: Loaded?, val problem: RegistryProblem?, val detail: String? = null)

    @Serializable
    private data class Meta(val etag: String? = null, val checkedAt: Long = 0, val generated: Long = 0, val url: String = "")

    private val body = File(dir, name)
    private val sig = File(dir, "$name.sig")
    private val metaFile = File(dir, "$name.meta.json")
    private val url = "${base.trimEnd('/')}/$name"

    private fun meta(): Meta? = runCatching { PluginManifests.strict.decodeFromString(Meta.serializer(), metaFile.readText()) }.getOrNull()?.takeIf { it.url == url }

    private fun verified(text: ByteArray, signature: String): Boolean {
        val s = runCatching { Base64.getDecoder().decode(signature.trim()) }.getOrNull() ?: return false
        return s.size == 64 && keys.any { k -> runCatching { Ed25519.verify(k, signedAs.toByteArray() + text, s) }.getOrDefault(false) }
    }

    /** The cached copy, checked again (never used unsigned), or null. */
    fun cached(): Loaded? {
        if (keys.isEmpty()) return null
        val bytes = runCatching { body.readBytes() }.getOrNull() ?: return null
        val s = runCatching { sig.readText() }.getOrNull() ?: return null
        if (!verified(bytes, s)) return null
        return Loaded(String(bytes, Charsets.UTF_8), meta()?.checkedAt ?: 0)
    }

    /** Downloads the file when the copy is older than [maxAgeMs] (or always when [force]); the copy otherwise. */
    suspend fun refresh(force: Boolean, maxAgeMs: Long): Outcome {
        if (keys.isEmpty()) return Outcome(null, RegistryProblem.NOT_CONFIGURED)
        val old = cached()
        val meta = meta()
        if (old != null && !force && clock() - old.checkedAt in 0 until maxAgeMs) return Outcome(old, null)
        val headers = if (old != null && meta?.etag != null) mapOf("If-None-Match" to meta.etag) else emptyMap()
        val answer = try {
            net.get(url, PluginNet.Reach.PUBLIC, headers, maxBytes, 30_000)
        } catch (e: PluginNet.Failure) {
            return Outcome(old, if (e.kind == PluginNet.Kind.UNREACHABLE || e.kind == PluginNet.Kind.TIMEOUT) RegistryProblem.OFFLINE else RegistryProblem.UNAVAILABLE, e.message)
        }
        if (answer.code == 304 && old != null && meta != null) {
            saveMeta(meta.copy(checkedAt = clock()))
            return Outcome(Loaded(old.text, clock()), null)
        }
        if (!answer.ok) return Outcome(old, RegistryProblem.UNAVAILABLE, "HTTP ${answer.code}")
        val signature = try {
            net.get("$url.sig", PluginNet.Reach.PUBLIC, emptyMap(), 1_024, 30_000)
        } catch (e: PluginNet.Failure) {
            return Outcome(old, RegistryProblem.OFFLINE, e.message)
        }
        if (!signature.ok) return Outcome(old, RegistryProblem.UNAVAILABLE, "signature: HTTP ${signature.code}")
        val bytes = answer.text.toByteArray(Charsets.UTF_8)
        if (!verified(bytes, signature.text)) return Outcome(old, RegistryProblem.BAD_SIGNATURE)
        unreadable(answer.text)?.let { return Outcome(old, it) }
        val generated = generatedOf(answer.text) ?: return Outcome(old, RegistryProblem.BAD_FILE, "no \"generated\" time")
        if (generated > clock() + PluginRegistry.MAX_AHEAD_MS) return Outcome(old, RegistryProblem.BAD_FILE, "written in the future")
        val newest = maxOf(meta?.generated ?: 0, old?.let { generatedOf(it.text) } ?: 0)
        if (generated < newest) return Outcome(old, RegistryProblem.ROLLBACK)
        dir.mkdirs()
        AtomicFiles.write(body, bytes)
        AtomicFiles.write(sig, signature.text.trim())
        saveMeta(Meta(answer.headers["ETag"], clock(), generated, url))
        return Outcome(Loaded(answer.text, clock()), null)
    }

    private fun saveMeta(m: Meta) = AtomicFiles.write(metaFile, PluginManifests.strict.encodeToString(Meta.serializer(), m))

    /** Forgets the copy (tests, "reset"). */
    fun clear() { body.delete(); sig.delete(); metaFile.delete() }
}
