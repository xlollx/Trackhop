package com.xlollx.songport.plugins

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.PlaylistLinks
import java.util.concurrent.ConcurrentHashMap

/**
 * The installed web plugins as what a sync reads from. They stand beside the connectors and never among
 * them: no account, not in the services added, never a target, and Trackhop's own services always win a
 * link. Reached through [com.xlollx.songport.providers.Providers], only while plugins are shown.
 */
class PluginSources(
    private val store: PluginStore,
    private val web: WebPlugins,
    private val policy: PluginPolicy,
    /** Whether whoever restores a backup here may add plugins (a shared server's admin only). */
    private val mayInstall: () -> Boolean = { true },
    /** The signed list as it is here, for a backup's plugins: an id of the list is never another's. Null: not known. */
    private val list: () -> PluginCatalog.Snapshot? = { null },
    /** After a backup brought plugins in: the list is asked, which confirms those that are its own. */
    private val onRestored: () -> Unit = {},
) {
    private val providers = ConcurrentHashMap<String, PluginProvider>()

    /**
     * The source [id] names (`plugin.<plugin id>`), null when it is no plugin's. One that is off or gone is
     * still answered, so that its syncs keep a name and say why they stop.
     */
    fun byId(id: String): MusicProvider? {
        val plugin = id.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf(PluginManifests::validId) ?: return null
        return providers.getOrPut(plugin) { PluginProvider(plugin, this) }
    }

    /** The ones a new sync can read now: on, usable in this build, and allowed to give their playlists. */
    fun offered(): List<MusicProvider> = store.all().filter(::usable).mapNotNull { byId(PREFIX + it.id) }

    /**
     * The playlist [text]'s link opens in the plugin [only] (a provider id), or in the first one that reads
     * such links; null when none does. A link of a service Trackhop knows is never sent to a plugin
     * unless the user picked that plugin ([only]).
     */
    suspend fun resolve(env: Env, text: String, only: String? = null): PlaylistLinks.Ref? {
        if (only == null && PlaylistLinks.parse(text) != null) return null
        val link = LINK.find(text)?.value ?: return null
        val normal = UrlPatterns.normalize(link) ?: return null
        val plugin = store.all().firstOrNull { p ->
            (only == null || only == PREFIX + p.id) && usable(p) && p.allows(Capability.LINKS) && UrlPatterns.matches(p.parsed!!.urlPatterns, normal)
        } ?: return null
        val found = asked(env, plugin.id) { resolve(normal) } as? PluginResolved.OfPlaylist ?: return null
        return PlaylistLinks.Ref(PREFIX + plugin.id, found.page.playlist.id)
    }

    /** Whether the source [id] opens links pasted for it. */
    fun readsLinks(id: String): Boolean = store.all().any { PREFIX + it.id == id && usable(it) && it.allows(Capability.LINKS) }

    /** Which names a report leaves out ([AddedPlugins]). */
    internal fun named(): AddedPlugins = store.named()

    /** The addresses on the user's own servers. */
    internal fun ownServers(): List<String> = store.all().filter { it.parsed?.web?.selfHosted == true }.map { it.base }

    /** For a backup: null when nothing is installed. */
    fun saved(): List<SavedPlugin>? = store.saved().ifEmpty { null }

    /** For the encrypted backup only. */
    fun savedKeys(): Map<String, SavedKey>? = store.savedKeys().ifEmpty { null }

    /** The plugins of a backup brought in ([PluginStore.restore]); how many. */
    fun restore(list: List<SavedPlugin>): Int {
        if (list.isEmpty() || !mayInstall()) return 0
        return store.restore(list, policy, runCatching(this.list).getOrNull()).size.also { if (it > 0) onRestored() }
    }

    /** The keys of [saved] for plugins that hold another one here, as provider ids. */
    fun keyConflicts(saved: Map<String, SavedKey>): List<String> =
        if (!mayInstall()) emptyList() else saved.filter { (id, k) -> store.takesKey(id, k) && store.key(id).let { it != null && it != k.key.trim() } }.map { PREFIX + it.key }

    /** Puts the keys back where they belong; one that replaces another only when [replace]. Returns how many were written, and the ids kept as they were. */
    fun restoreKeys(saved: Map<String, SavedKey>, replace: Boolean): Pair<Int, List<String>> {
        if (!mayInstall()) return 0 to emptyList()
        val kept = if (replace) emptyList() else keyConflicts(saved)
        val put = saved.filter { (id, k) -> store.takesKey(id, k) && PREFIX + id !in kept && store.key(id) != k.key.trim() }
        put.forEach { (id, k) -> store.setKey(id, k.key) }
        return put.size to kept
    }

    internal fun usable(p: InstalledPlugin): Boolean = policy.allows(p) && p.allows(Capability.PLAYLISTS)

    internal fun installed(id: String): InstalledPlugin? = store.get(id)

    internal fun all(): List<InstalledPlugin> = store.all()

    /** How its last call since the start ended; null when it was not called. */
    internal fun answered(id: String): Boolean? = web.answered(id)

    /** The Trackhop [p] needs, when it is a later one than this. */
    internal fun needsNewer(p: InstalledPlugin): String? = p.parsed?.minAppVersion?.get(policy.platform)?.takeUnless { PluginVersions.satisfies(policy.appVersion, it) }?.toString()

    internal fun keyMissing(p: InstalledPlugin): Boolean = store.keyMissing(p)

    /** [call] on the plugin [id], its failure said in the user's words. */
    internal suspend fun <T> asked(env: Env, id: String, call: suspend WebPlugins.WebPlugin.() -> T): T = try {
        web.client(id).call()
    } catch (e: PluginCallException) {
        val name = store.get(id)?.parsed?.name ?: id
        throw ProviderException(
            when (e.kind) {
                PluginCallException.Kind.NOT_INSTALLED, PluginCallException.Kind.OFF -> env.text("plugins24_call_off", name)
                PluginCallException.Kind.NOT_ALLOWED -> env.text("plugins24_call_not_allowed", name)
                PluginCallException.Kind.KEY_MISSING -> env.text("plugins24_call_key", name)
                else -> "$name: ${e.message}"
            },
            e, e.status,
        )
    }

    companion object {
        /** What a source's provider id starts with. A dot: a colon separates the parts of saved matches and of "New releases". */
        const val PREFIX = "plugin."

        fun isPlugin(providerId: String): Boolean = providerId.startsWith(PREFIX)

        private val LINK = Regex("""https://[^\s<>"']+""")
    }
}

/** One plugin as a source ([PluginSources]): its playlists read whole or not at all, nothing ever written. */
internal class PluginProvider(private val plugin: String, private val sources: PluginSources) : MusicProvider {
    override val serviceId = PluginSources.PREFIX + plugin
    override val displayName: String get() = sources.installed(plugin)?.parsed?.name ?: plugin
    override val brandColor = 0xFF607D8B
    override val noteName = "plugins24_title"
    override val requiresAuth = false
    override val supportsMultipleAccounts = false
    override val canWrite = false
    override val canCreatePlaylists = false
    override val canRemoveTracks = false
    override val searchParallelism = 1

    override fun isConfigured(ctx: Env) = true
    override fun isConnected(ctx: Env) = sources.installed(plugin)?.let(sources::usable) == true
    /** Always asked: [tracks] says why it cannot be read, which "not connected" would not. */
    override fun canRead(ctx: Env, playlistId: String) = true
    override fun accountName(ctx: Env): String? = null
    override fun startAuth(ctx: Env) = Unit
    override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) = Unit
    override fun disconnect(ctx: Env) = Unit

    override suspend fun playlists(ctx: Env): List<Playlist> = sources.asked(ctx, plugin) { playlists() }.map { it.copy(ownedByMe = false) }
    override suspend fun playlistInfo(ctx: Env, playlistId: String): Playlist = sources.asked(ctx, plugin) { playlist(playlistId) }.playlist.copy(id = playlistId, ownedByMe = false)
    override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = sources.asked(ctx, plugin) { playlistAll(playlistId) }.second

    /** Never a destination. */
    override suspend fun search(ctx: Env, track: Track): List<Track> = emptyList()
    override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist = readOnly(ctx)
    override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = readOnly(ctx)
    private fun readOnly(ctx: Env): Nothing = throw ProviderException(ctx.text("error_read_only", label(ctx)))
}
