package com.xlollx.songport.plugins

import com.xlollx.songport.plugins.PluginVersions.Version
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * The registry's list of plugins as this build shows it ("Tools › Web plugins" in the app, the page
 * and `trackhop plugins` on Desktop and Docker): read from the signed index ([SignedFile]), each
 * entry checked on its own ([PluginManifests.parse]) and kept only when it belongs to this build.
 *
 * - [Channel.STORE] (Google Play, AppGallery, the Microsoft Store package): the registry's
 *   `index-play.json`, and of it again only official plugins with `play: true`, so nothing else is
 *   ever in what such a build holds.
 * - [Channel.FULL] (GitHub, F-Droid, Desktop, Docker): every plugin of `index.json`.
 *
 * Only plugins that run on [platform] are listed; one that needs a newer Trackhop is listed with
 * [Entry.needs] so the page can say so. [cached] never touches the network; [refresh] does, at most
 * once a day unless asked, and falls back on the last good copy.
 */
class PluginCatalog(
    dir: File,
    val channel: Channel,
    private val platform: PluginPlatform,
    private val appVersion: String?,
    keys: List<ByteArray> = PluginRegistry.keys(),
    net: PluginNet = PluginNet.shared,
    base: String = PluginRegistry.BASE,
    private val builtIn: Set<String> = BuiltInPlugins.all.keys,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The two lists: each file says inside its signed text which one it is ([key]), so neither passes for the other. */
    enum class Channel(val file: String, val key: String) { FULL("index.json", "full"), STORE("index-play.json", "play") }

    /** A plugin this build may offer; [needs]: the Trackhop version it asks for, when this one is older; [old]: its list is too old to add from ([PluginRegistry.ADD_WITHIN_MS]). */
    class Entry(val manifest: PluginManifest, val needs: Version?, val old: Boolean = false) {
        val id: String get() = manifest.id
        val installable: Boolean get() = needs == null
    }

    /**
     * The catalog as it is now: [entries] for this build, when it was last checked with the registry
     * ([checkedAt], null: never), and why the latest check did not bring a new list ([problem]).
     * [skipped]: entries left out because they are broken or need a newer Trackhop (id: reason). [off]: the
     * plugins built into Trackhop ([BuiltInPlugins]) that the registry switched off, all it can do to those.
     */
    class Snapshot(val entries: List<Entry>, val checkedAt: Long?, val problem: RegistryProblem?, val skipped: List<String> = emptyList(), val off: Set<String> = emptySet()) {
        fun byId(id: String): Entry? = entries.firstOrNull { it.id == id }
    }

    /** False until this build has the registry's key: nothing from the registry is used. */
    private val configured = keys.isNotEmpty()

    private val file = SignedFile(File(dir, channel.name.lowercase()), channel.file, base, keys, net, clock, PluginRegistry.MAX_INDEX_BYTES, ::generatedOf) { text ->
        val o = runCatching { StrictJson.parse(text) as? JsonObject }.getOrNull()
        val format = (o?.get("index") as? JsonPrimitive)?.longOrNull
        when {
            format == null -> RegistryProblem.BAD_FILE
            format > FORMAT -> RegistryProblem.NEEDS_NEWER_APP
            (o["channel"] as? JsonPrimitive)?.takeIf { it.isString }?.content != channel.key -> RegistryProblem.BAD_FILE
            else -> null
        }
    }

    /** The last good copy, without asking the network. */
    fun cached(): Snapshot {
        val loaded = file.cached() ?: return Snapshot(emptyList(), null, if (!configured) RegistryProblem.NOT_CONFIGURED else null)
        return snapshot(loaded.text, loaded.checkedAt, null)
    }

    /** Asks the registry for a newer list (when the copy is older than [maxAgeMs], or [force]). */
    suspend fun refresh(force: Boolean = false, maxAgeMs: Long = PluginRegistry.MAX_AGE_MS): Snapshot {
        val outcome = file.refresh(force, maxAgeMs)
        val loaded = outcome.loaded ?: return Snapshot(emptyList(), null, outcome.problem)
        return snapshot(loaded.text, loaded.checkedAt, outcome.problem)
    }

    private fun snapshot(text: String, checkedAt: Long, problem: RegistryProblem?): Snapshot {
        val index = parseIndex(text) ?: return Snapshot(emptyList(), checkedAt, RegistryProblem.BAD_FILE)
        val skipped = index.skipped.toMutableList()
        val old = clock() - index.generated > PluginRegistry.ADD_WITHIN_MS
        val entries = index.manifests.mapNotNull { m ->
            when {
                m.id in builtIn -> null.also { skipped += "${m.id}: built into Trackhop, the list cannot change it" }
                !offeredBy(channel, m) -> null
                !m.runsOn(platform) -> null
                else -> {
                    val min = m.minAppVersion.getValue(platform)
                    Entry(m, min.takeUnless { PluginVersions.satisfies(appVersion, it) }, old)
                }
            }
        }
        val stale = RegistryProblem.STALE.takeIf { clock() - index.generated > PluginRegistry.STALE_AFTER_MS }
        return Snapshot(entries, checkedAt, problem ?: stale, skipped, index.off)
    }

    /**
     * The listed plugin [input] names: its id, its trackhop.org/plugins link (`?id=` or `#id`), or the
     * address of a listed plugin (its base or its `manifest.json`). Null when none is listed.
     */
    fun find(snapshot: Snapshot, input: String): Entry? {
        val t = input.trim()
        if (t.isEmpty()) return null
        snapshot.byId(t)?.let { return it }
        if (isPluginsPage(t)) return namedBy(t)?.let(snapshot::byId)
        val base = webBaseOf(t) ?: return null
        return snapshot.entries.firstOrNull { e -> e.manifest.web.base?.equals(base, ignoreCase = true) == true }
    }

    companion object {
        /** The index format this Trackhop reads (`"index": 1`). */
        const val FORMAT = 1L

        /** The most plugins one index may list. */
        const val MAX_PLUGINS = 500

        /** Whether [channel] may offer [m] at all: in the store builds only official plugins listed for them. */
        fun offeredBy(channel: Channel, m: PluginManifest): Boolean =
            channel == Channel.FULL || m.play && m.official

        private fun isPluginsPage(input: String): Boolean {
            val u = input.toHttpUrlOrNull() ?: return false
            return u.host.removePrefix("www.") == "trackhop.org" && u.pathSegments.filter { it.isNotEmpty() }.let { it == listOf("plugins") || it.size == 2 && it[1] == "plugins" }
        }

        /** The id [input] is, or that a trackhop.org/plugins link names. */
        internal fun namedBy(input: String): String? = input.trim().let { t ->
            if (PluginManifests.validId(t)) t else t.takeIf(::isPluginsPage)?.toHttpUrlOrNull()?.let { it.queryParameter("id") ?: it.fragment }
        }

        /**
         * A pasted address as a web plugin's base: without its final `/manifest.json` or slash, query
         * or fragment. Null when it is not an http(s) address.
         */
        fun webBaseOf(input: String): String? {
            val u = input.trim().toHttpUrlOrNull() ?: return null
            if (u.username.isNotEmpty() || u.password.isNotEmpty()) return null
            val path = u.encodedPath.removeSuffix("/").removeSuffix("/manifest.json").removeSuffix("/")
            val origin = u.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().removeSuffix("/")
            return origin + path
        }

        internal class Index(val generated: Long, val manifests: List<PluginManifest>, val skipped: List<String>, val off: Set<String>)

        /** [text] as an index: its time and its valid entries; null when it is not an index at all. */
        internal fun parseIndex(text: String): Index? {
            val o = runCatching { StrictJson.parse(text) as? JsonObject }.getOrNull() ?: return null
            if ((o["index"] as? JsonPrimitive)?.longOrNull != FORMAT) return null
            val generated = generatedOf(o) ?: return null
            val list = o["plugins"] as? JsonArray ?: return null
            if (list.size > MAX_PLUGINS) return null
            val skipped = mutableListOf<String>()
            val seen = HashSet<String>()
            val manifests = list.mapNotNull { e ->
                val label = ((e as? JsonObject)?.get("id") as? JsonPrimitive)?.content?.take(80) ?: "?"
                when (val p = PluginManifests.parse(e)) {
                    is PluginManifests.Parsed.Ok -> p.manifest.takeIf { seen.add(it.id) } ?: null.also { skipped += "$label: listed twice" }
                    is PluginManifests.Parsed.Invalid -> null.also { skipped += "$label: " + if (p.newer) "needs a newer Trackhop" else p.problems.first() }
                }
            }
            val off = (o["off"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.toSet()
            return Index(generated, manifests, skipped, off)
        }

        private fun generatedOf(o: JsonObject): Long? =
            (o["generated"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

        internal fun generatedOf(text: String): Long? = runCatching { StrictJson.parse(text) as? JsonObject }.getOrNull()?.let(::generatedOf)
    }
}
