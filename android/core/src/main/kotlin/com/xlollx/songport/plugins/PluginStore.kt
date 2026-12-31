package com.xlollx.songport.plugins

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * One installed web plugin, as kept in `<data>/plugins/installed.json`.
 *
 * [manifest] is the manifest the user allowed (for a listed plugin, the registry's copy, never what
 * its address serves), [base] where its calls go: the manifest's fixed address, or the self-hosted
 * address the user typed followed by the manifest's path.
 */
@Serializable
data class InstalledPlugin(
    val id: String,
    val manifest: String,
    val base: String,
    /** From the Trackhop plugin list, or added by its address (then nobody checked it). */
    val listed: Boolean,
    /** The capabilities the user allowed ([Capability.key]). */
    val granted: Set<String>,
    val enabled: Boolean = true,
    /** Taken out of the list since: no call until it is listed again or removed. */
    val delisted: Boolean = false,
    /** A newer manifest from the list that waits for the user: it changes something they agreed to ([PluginChange]). */
    val pending: String? = null,
    val installedAt: Long = 0,
    /** Brought by a backup as one of the list ([delisted] meanwhile): it works once the signed list says it is, with that copy. */
    val unconfirmed: Boolean = false,
    /** Brought by a backup and not looked at here yet: off until the user reads what it may do and allows it ([PluginStore.restored], [PluginStore.install]). */
    val restored: Boolean = false,
    /** With [restored]: it was in use where the backup was made. */
    val wasOn: Boolean = false,
) {
    /** The manifest, read again (null only if this file was edited by hand into something invalid); a built-in plugin's is the app's own. */
    val parsed: PluginManifest? by lazy { BuiltInPlugins.all[id] ?: (PluginManifests.parse(manifest) as? PluginManifests.Parsed.Ok)?.manifest }

    val pendingParsed: PluginManifest? by lazy { pending?.let { (PluginManifests.parse(it) as? PluginManifests.Parsed.Ok)?.manifest } }

    /** Names the update that waits: what was shown is what gets accepted, not another one that came meanwhile. */
    val pendingId: String? get() = pending?.let { java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).take(8).joinToString("") { b -> "%02x".format(b) } }

    /** What the update that waits changes, old and new; empty when none waits. */
    val changes: List<PluginChange> get() = pendingParsed?.let { PluginChange.of(this, it) }.orEmpty()

    /** Whether a call that needs [c] may go out now. */
    fun allows(c: Capability): Boolean = enabled && !delisted && c.key in granted && parsed?.has(c) == true

    fun grantedCapabilities(): Set<Capability> = granted.mapNotNull { Capability.of(it) }.toSet()
}

/**
 * The web plugins installed here, each with its own state: an entry in `installed.json`, its key
 * (when it needs one) in the token vault under `plugin:<id>`, and whatever is in its own folder
 * `<dir>/<id>/`. Removing a plugin wipes the three; of one added by its address the file keeps the name,
 * so that no report says it from the log's older lines ([named]).
 *
 * Nothing here is shared between plugins, and nothing a plugin answers decides what it may do: the
 * granted capabilities, the address and the key are set only by the user (and the list, for updates
 * that change nothing the user agreed to).
 */
class PluginStore(
    val dir: File,
    private val vault: TokenVault,
    private val builtIn: Map<String, PluginManifest> = BuiltInPlugins.all,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The file's [plugins], the entries this version cannot read (a newer one's), kept as they are at every save, and what [gone] holds. */
    private class Loaded(val plugins: List<InstalledPlugin>, val unread: List<JsonElement>, val gone: List<AddedPlugins.Named> = emptyList())

    private val file = File(dir, "installed.json")
    private val lock = Any()

    fun all(): List<InstalledPlugin> = synchronized(lock) { load() }

    /** What a report may name and what not: the plugins added here and not of the list, with those removed or changed since. */
    fun named(): AddedPlugins = synchronized(lock) {
        val (own, listed) = load().partition { it.added }
        AddedPlugins(listed.map { it.named }, own.map { it.named } + read()?.gone.orEmpty())
    }

    /** Not of the list, as far as is known. */
    private val InstalledPlugin.added: Boolean get() = !listed || unconfirmed
    private val InstalledPlugin.named: AddedPlugins.Named get() = AddedPlugins.Named(id, parsed?.name.orEmpty(), base)

    fun get(id: String): InstalledPlugin? = all().firstOrNull { it.id == id }

    /**
     * Installs [candidate] with the capabilities the user allowed ([granted], at most those it
     * declares) and, for a plugin that needs one, the user's [key]. An earlier install of the same
     * id is wiped first: a new install starts clean. One built into Trackhop that is here already stays
     * as it is (only what is allowed changes): adding it twice must not lose the reports it sent.
     * One a backup brought ([restored]) keeps the key that came with it, when none is typed and the server is the same.
     */
    fun install(candidate: PluginInstaller.Candidate, granted: Set<Capability>, key: String? = null): InstalledPlugin {
        val m = candidate.manifest
        val base = requireNotNull(candidate.base) { "the plugin's address is still missing" }
        builtIn[m.id]?.let { require(m == it) { "this plugin is built into Trackhop" } }
        require(granted.all { m.has(it) }) { "a capability the plugin does not declare" }
        require(granted.isNotEmpty()) { "at least one capability" }
        synchronized(lock) {
            val kept = load().firstOrNull { it.id == m.id && it.restored && origin(it.base) == origin(base) }?.let { key(m.id) }
            val use = key?.takeIf { it.isNotBlank() } ?: kept
            if (m.auth is PluginAuth.Key) require(use != null && validKey(use)) { "the plugin needs its key" }
            require(candidate.listed || load().none { it.id == m.id && it.listed }) { "a plugin of the list with this id is installed" }
            if (m.id in builtIn) load().firstOrNull { it.id == m.id }?.let { here ->
                val again = here.copy(granted = granted.map { it.key }.toSet(), enabled = true)
                save(load().filter { it.id != m.id } + again)
                return again
            }
            wipe(m.id)
            val p = InstalledPlugin(m.id, m.toJson(), base, candidate.listed, granted.map { it.key }.toSet(), installedAt = clock())
            save(load().filter { it.id != m.id } + p)
            if (m.auth is PluginAuth.Key) vault.set(vaultId(m.id), Tokens(accessToken = use!!.trim()))
            return p
        }
    }

    /** One a backup brought does not come on here: only [install] does that, after the consent sheet. */
    fun setEnabled(id: String, enabled: Boolean) = update(id) {
        require(!enabled || !it.restored) { "restored from a backup: what it may do has to be allowed first" }
        it.copy(enabled = enabled)
    }

    /**
     * The plugin [id] a backup brought, for the consent sheet: what was allowed there (never to change playlists: that is ticked
     * by hand), and whether its key came too. Null when it is none, and while the list has not confirmed it.
     */
    fun restored(id: String): PluginInstaller.Candidate? = get(id)?.takeIf { it.restored && !it.delisted }?.let { p ->
        p.parsed?.let { PluginInstaller.Candidate(it, p.base, p.listed, before = p.grantedCapabilities() - Capability.WRITE, keyKept = it.auth is PluginAuth.Key && hasKey(id)) }
    }

    /** The user changed what the plugin may do; never more than it declares. */
    fun setGranted(id: String, granted: Set<Capability>) = update(id) { p ->
        val m = p.parsed ?: return@update p
        p.copy(granted = granted.filter { m.has(it) }.map { it.key }.toSet())
    }

    fun setKey(id: String, key: String) {
        require(validKey(key)) { "not a usable key" }
        requireNotNull(get(id)) { "not installed" }
        vault.set(vaultId(id), Tokens(accessToken = key.trim()))
    }

    /** The plugin's key, only for its own calls. */
    internal fun key(id: String): String? = vault.get(vaultId(id))?.accessToken?.takeIf { it.isNotEmpty() }

    fun hasKey(id: String): Boolean = key(id) != null

    /** Removes the plugin and everything it had here. */
    fun remove(id: String) = synchronized(lock) {
        save(load().filter { it.id != id })
        wipe(id)
    }

    /**
     * The user accepted the update [shown] to them ([InstalledPlugin.pendingId]). Its key was given for the
     * address of before: when the host changes it is deleted, and has to be typed again for the new one.
     */
    fun approve(id: String, shown: String?) = update(id) { p ->
        require(shown != null && shown == p.pendingId) { "not the update that waits now" }
        val next = p.pendingParsed ?: return@update p.copy(pending = null)
        val after = applied(p, next).copy(pending = null)
        if (next.auth !is PluginAuth.Key || origin(after.base) != origin(p.base)) vault.clear(vaultId(id))
        after
    }

    /** Whether the plugin needs a key and has none (an update that moved it, or a backup without keys). */
    fun keyMissing(p: InstalledPlugin): Boolean = p.parsed?.auth is PluginAuth.Key && !hasKey(p.id)

    /**
     * Brings the listed plugins in line with the list's latest copy [snapshot]: a plugin taken out
     * of the list stops (until it is back), an update that changes nothing the user agreed to is
     * applied (a capability it adds is not allowed until the user allows it), any other update
     * waits for the user. Plugins added by their address are left as they are, and one built into
     * Trackhop is only switched off, when the list says so. Nothing happens without a good copy of the
     * list. Returns the ids whose state changed.
     */
    fun reconcile(snapshot: PluginCatalog.Snapshot): Set<String> {
        if (snapshot.checkedAt == null || snapshot.problem == RegistryProblem.NOT_CONFIGURED || snapshot.problem == RegistryProblem.BAD_FILE) return emptySet()
        val unreadable = snapshot.skipped.map { it.substringBefore(": ") }.toSet()
        val changed = HashSet<String>()
        synchronized(lock) {
            val next = load().map { p ->
                if (!p.listed) return@map p
                val entry = snapshot.byId(p.id)
                val updated = when {
                    p.id in builtIn -> p.copy(delisted = p.id in snapshot.off, unconfirmed = false)
                    entry == null && p.id in unreadable -> p
                    p.unconfirmed && (entry == null || entry.needs != null) -> p
                    entry == null -> p.copy(delisted = true)
                    entry.needs != null -> p.copy(delisted = false)
                    !p.unconfirmed && entry.manifest.toJson() == p.manifest -> p.copy(delisted = false, pending = null)
                    // From an address of its own to the user's server: another plugin in fact, to be added anew.
                    entry.manifest.web.selfHosted && p.parsed?.web?.selfHosted == false -> p.copy(delisted = true, pending = null)
                    // From a backup: the list's copy, never what the file says. Off: nobody allowed it here yet, so there is no update to ask about either.
                    p.unconfirmed || p.restored -> applied(p, entry.manifest).let { n ->
                        if (origin(n.base) != origin(p.base)) vault.clear(vaultId(p.id))
                        n.copy(delisted = false, unconfirmed = false, pending = null, enabled = false, restored = true)
                    }
                    PluginChange.of(p, entry.manifest).isNotEmpty() -> p.copy(delisted = false, pending = entry.manifest.toJson())
                    else -> applied(p, entry.manifest).copy(delisted = false, pending = null)
                }
                if (updated != p) changed += p.id
                updated
            }
            if (changed.isNotEmpty()) save(next)
        }
        return changed
    }

    /** What a backup keeps of the plugins installed here: not those built into Trackhop, which each device's person adds there. */
    fun saved(): List<SavedPlugin> = all().filter { it.id !in builtIn }.map { SavedPlugin(it.id, it.manifest, it.base, it.listed, it.granted, it.enabled || it.restored && it.wasOn) }

    /**
     * Brings in the plugins of a backup ([list]) this build would add ([policy]) and that are not here:
     * one already installed stays as it is. The file is not trusted for more than the user can see: every one
     * comes in turned off, and comes on only after the consent sheet ([InstalledPlugin.restored]); one of
     * the list, once the signed list has it, as the list has it ([InstalledPlugin.unconfirmed]). An id that is in the list
     * as it is here ([snapshot]) is the list's plugin, whatever the file says, and at another address it does not come in.
     * Returns the ids brought in.
     */
    fun restore(list: List<SavedPlugin>, policy: PluginPolicy, snapshot: PluginCatalog.Snapshot? = null): Set<String> = synchronized(lock) {
        val here = load()
        val new = list.distinctBy { it.id }.filter { s -> here.none { it.id == s.id } }.mapNotNull { s ->
            val m = (PluginManifests.parse(s.manifest) as? PluginManifests.Parsed.Ok)?.manifest?.takeIf { it.id == s.id && it.runsOn(policy.platform) } ?: return@mapNotNull null
            val base = m.web.base ?: PluginInstaller.selfHostedBase(s.base.removeSuffix(m.web.path), m.web.path)?.takeIf { it == s.base } ?: return@mapNotNull null
            if (m.id in builtIn || !s.listed && m.id.startsWith(PluginInstaller.OWN)) return@mapNotNull null
            val web = snapshot?.byId(s.id)?.manifest?.web
            if (web != null && !s.listed && !(if (web.selfHosted) m.web.selfHosted else web.base == base)) return@mapNotNull null
            val listed = s.listed || web != null
            InstalledPlugin(
                m.id, m.toJson(), base, listed, s.granted.filter { k -> Capability.of(k)?.let(m::has) == true }.toSet(),
                enabled = false, delisted = listed, unconfirmed = listed, installedAt = clock(), restored = true, wasOn = s.enabled,
            ).takeIf { it.granted.isNotEmpty() && policy.allows(it) }
        }
        if (new.isNotEmpty()) { new.forEach { wipe(it.id) }; save(here + new) }
        new.map { it.id }.toSet()
    }

    /** The keys, for the encrypted backup only. */
    fun savedKeys(): Map<String, SavedKey> = all().mapNotNull { p -> key(p.id)?.let { p.id to SavedKey(p.base, it) } }.toMap()

    /** Whether [saved] is a key [id] can take: it needs one, and calls the very server the key was given for. */
    fun takesKey(id: String, saved: SavedKey): Boolean =
        get(id)?.let { it.parsed?.auth is PluginAuth.Key && origin(it.base) != null && origin(it.base) == origin(saved.base) } == true && validKey(saved.key)

    private fun update(id: String, change: (InstalledPlugin) -> InstalledPlugin) = synchronized(lock) {
        val list = load()
        require(list.any { it.id == id }) { "not installed" }
        save(list.map { if (it.id == id) change(it) else it })
    }

    /** The file as last read, with its time and size: names and states are asked for at every list drawn. */
    private var kept: Triple<Long, Long, List<InstalledPlugin>>? = null

    private fun load(): List<InstalledPlugin> {
        val at = file.lastModified()
        val size = file.length()
        kept?.takeIf { it.first == at && it.second == size }?.let { return it.third }
        return read()?.plugins.orEmpty().also { kept = Triple(at, size, it) }
    }

    /** Null when the file is there and is not the list at all. */
    private fun read(): Loaded? {
        if (!file.isFile) return Loaded(emptyList(), emptyList())
        val o = runCatching { json.parseToJsonElement(file.readText()) as JsonObject }.getOrNull()
        val list = o?.get("plugins") as? JsonArray ?: return null
        val gone = runCatching { json.decodeFromJsonElement(ListSerializer(AddedPlugins.Named.serializer()), o.getValue("gone")) }.getOrDefault(emptyList())
        val plugins = ArrayList<InstalledPlugin>()
        val unread = ArrayList<JsonElement>()
        for (e in list) {
            val p = runCatching { json.decodeFromJsonElement(InstalledPlugin.serializer(), e) }.getOrNull()
            if (p != null && PluginManifests.validId(p.id) && p.parsed?.id == p.id) plugins += p.asBuiltIn() else unread += e
        }
        return Loaded(plugins, unread, gone)
    }

    /** A plugin built into Trackhop is what this Trackhop says it is, whatever the file does. */
    private fun InstalledPlugin.asBuiltIn(): InstalledPlugin {
        val m = builtIn[id] ?: return this
        return copy(manifest = m.toJson(), base = m.web.base ?: base, listed = true, pending = null, granted = granted.filter { k -> Capability.of(k)?.let(m::has) == true }.toSet())
    }

    private fun save(list: List<InstalledPlugin>) {
        val now = read()
        // A file that is not the list (cut short, edited by hand) is set aside before it is written over.
        if (now == null) runCatching { file.copyTo(File(dir, "installed.json.damaged"), overwrite = true) }
        val ids = list.map { it.id }.toSet()
        val entries = list.sortedBy { it.id }.map { json.encodeToJsonElement(InstalledPlugin.serializer(), it) } +
            now?.unread.orEmpty().filter { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content !in ids }
        // The log keeps the lines of a plugin that is no longer here: its names are kept as long, for the reports to leave them out.
        val names = list.map { it.named }.toSet()
        val gone = (now?.gone.orEmpty() + now?.plugins.orEmpty().filter { it.added }.map { it.named }.filter { it !in names }).distinct().takeLast(MAX_GONE)
        kept = null
        val all = mapOf("format" to JsonPrimitive(1), "plugins" to JsonArray(entries)) +
            if (gone.isEmpty()) emptyMap() else mapOf("gone" to json.encodeToJsonElement(ListSerializer(AddedPlugins.Named.serializer()), gone))
        AtomicFiles.write(file, json.encodeToString(JsonObject.serializer(), JsonObject(all)))
    }

    private fun wipe(id: String) {
        // Its key, and what else it kept there (`plugin:<id>:…`).
        vault.clear(vaultId(id))
        vault.ids().filter { it.startsWith(vaultId(id) + ":") }.forEach(vault::clear)
        if (PluginManifests.validId(id)) File(dir, id).deleteRecursively()
    }

    companion object {
        private const val MAX_GONE = 50
        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Whether [p] is one Trackhop publishes or its signed list has: anybody may know its id. A backup's word is not enough. */
        fun published(p: InstalledPlugin): Boolean = p.id in BuiltInPlugins.all || p.listed && !p.unconfirmed

        /** The token vault entry of a plugin's key. */
        fun vaultId(id: String) = "plugin:$id"

        /** A key the user pasted: printable ASCII, no line breaks (it goes into one header). */
        fun validKey(key: String): Boolean = key.trim().let { k -> k.length in 1..4096 && k.all { it in ' '..'~' } }

        /** Where [p]'s calls go once it is [next]: its address, or the user's server with the new path. */
        internal fun baseAfter(p: InstalledPlugin, next: PluginManifest): String = when {
            next.web.selfHosted -> p.base.removeSuffix(p.parsed?.web?.path.orEmpty()) + next.web.path
            else -> next.web.base ?: p.base
        }

        /** [p] moved to [next]: the user's choices kept, never widened. */
        internal fun applied(p: InstalledPlugin, next: PluginManifest): InstalledPlugin =
            p.copy(manifest = next.toJson(), base = baseAfter(p, next), granted = p.granted.filter { k -> Capability.of(k)?.let(next::has) == true }.toSet())

        /** Scheme, host and port: who gets what is sent to [base]. */
        private fun origin(base: String): String? = base.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
    }
}
