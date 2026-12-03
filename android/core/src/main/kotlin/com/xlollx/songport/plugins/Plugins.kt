package com.xlollx.songport.plugins

import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** A plugin the user installed from the catalogue, with the manifest it was installed (or last updated) with. */
@Serializable
data class InstalledPlugin(
    val id: String,
    val manifest: PluginManifest,
    val enabled: Boolean = true,
    /** The registry no longer lists it, or no longer for this build: kept, never used, until it comes back or is removed. */
    val delisted: Boolean = false,
    /** Its update asks for hosts or permissions the user has not agreed to: off until turned on again. */
    val needsReview: Boolean = false,
)

/** One row of the catalogue: a listed plugin, or an installed one the registry no longer lists. */
class CatalogEntry(val manifest: PluginManifest, val installed: InstalledPlugin?, val compatible: Boolean) {
    /** available, installed, disabled, review, delisted or incompatible. */
    val state: String get() = when {
        installed == null -> if (compatible) "available" else "incompatible"
        installed.delisted -> "delisted"
        !compatible -> "incompatible"
        installed.needsReview -> "review"
        installed.enabled -> "installed"
        else -> "disabled"
    }
}

/**
 * The plugins of this app or server (phase 1: web plugins from the registry): the catalogue
 * ([PluginRegistry], filtered for [channel]), what is installed (kept in installed.json), and the
 * connectors of the active ones, handed to [Providers]. Same code on Android, Desktop and Docker.
 *
 * Only a plugin of the signed index can be installed. A registry update of an installed plugin is
 * taken at the next refresh; one that adds hosts or permissions turns it off until the user turns it
 * on again ([InstalledPlugin.needsReview]). A plugin the registry takes off stops at the next refresh.
 */
object Plugins {
    @Volatile var channel: PluginChannel = PluginChannel.FULL
        private set
    @Volatile var appVersion: String = "dev"
        private set
    @Volatile var registry: PluginRegistry? = null
        private set
    @Volatile private var dir: File? = null
    @Volatile private var list: List<InstalledPlugin> = emptyList()
    @Volatile private var log: (String) -> Unit = {}

    private val listSerializer = ListSerializer(InstalledPlugin.serializer())
    private val file get() = dir?.let { File(it, "installed.json") }

    /** Starts the plugins kept in [dir]: their connectors are in [Providers] once this returns. */
    @Synchronized
    fun init(
        dir: File, channel: PluginChannel, appVersion: String,
        registry: PluginRegistry = PluginRegistry(File(dir, "registry")), log: (String) -> Unit = {},
    ) {
        this.dir = dir; this.channel = channel; this.appVersion = appVersion; this.registry = registry; this.log = log
        list = runCatching { file!!.takeIf { it.exists() }?.let { PluginManifests.json.decodeFromString(listSerializer, it.readText()) } }
            .onFailure { log("plugins: installed.json could not be read (${it.message}): none started") }
            .getOrNull().orEmpty()
        // The manifests kept with them: quick, at the app's start. The registry's changes come with the next refresh.
        publish()
    }

    fun installed(): List<InstalledPlugin> = list

    /** The ones in use: on, still listed for this build, compatible, valid, nothing waiting for the user. */
    fun active(): List<InstalledPlugin> = list.filter {
        it.enabled && !it.delisted && !it.needsReview && PluginManifests.listed(it.manifest, channel) &&
            PluginManifests.compatible(it.manifest, appVersion) && PluginManifests.problems(it.manifest).isEmpty()
    }

    /** The catalogue for this build: the registry's plugins listed here, then installed ones it no longer lists. Off the main thread (the index is checked on first read). */
    fun catalog(): List<CatalogEntry> {
        val listed = registry?.index()?.plugins.orEmpty().filter { PluginManifests.listed(it, channel) }
        val mine = list.associateBy { it.id }
        return listed.map { CatalogEntry(it, mine[it.id], PluginManifests.compatible(it, appVersion)) } +
            list.filter { i -> listed.none { it.id == i.id } }.map { CatalogEntry(it.manifest, it, PluginManifests.compatible(it.manifest, appVersion)) }
    }

    /** Installs [id] from the catalogue and adds its connector to [env]'s list; throws IllegalArgumentException with why not. */
    @Synchronized
    fun install(id: String, env: Env? = null): InstalledPlugin {
        list.firstOrNull { it.id == id }?.let { return it }
        val m = registry?.index()?.plugins?.firstOrNull { it.id == id && PluginManifests.listed(it, channel) }
            ?: throw IllegalArgumentException("No plugin \"$id\" in the catalogue.")
        if (!PluginManifests.compatible(m, appVersion)) throw IllegalArgumentException("${m.name} needs Trackhop ${m.minTrackhop} or newer.")
        val p = InstalledPlugin(m.id, m)
        save(list + p)
        env?.store?.updateSettings { s -> s.copy(connectors = (s.connectors + WebPluginProvider.serviceIdOf(id)).distinct()) }
        log("plugins: installed ${m.id} ${m.version}")
        return p
    }

    /** Turns [id] on or off; turning it on also accepts what its last update asked for. Null when not installed. */
    @Synchronized
    fun setEnabled(id: String, on: Boolean): InstalledPlugin? {
        val p = list.firstOrNull { it.id == id } ?: return null
        val next = p.copy(enabled = on, needsReview = if (on) false else p.needsReview)
        save(list.map { if (it.id == id) next else it })
        return next
    }

    /** Removes [id] and its connector from [env]'s list; its syncs stay, waiting for it. False when not installed. */
    @Synchronized
    fun remove(id: String, env: Env? = null): Boolean {
        if (list.none { it.id == id }) return false
        save(list.filter { it.id != id })
        env?.store?.updateSettings { s -> s.copy(connectors = s.connectors - WebPluginProvider.serviceIdOf(id)) }
        log("plugins: removed $id")
        return true
    }

    /** Asks the registry again now and applies what changed; throws when the index cannot be had. */
    suspend fun refresh() {
        val r = registry ?: return
        val index = r.refresh()
        synchronized(this) { reconcile(index); publish() }
    }

    /** [refresh] once a day (the app's start, the catalogue's page, the server's hourly check); never throws. */
    suspend fun refreshIfStale() {
        val r = registry ?: return
        when (r.refreshIfStale()) {
            true -> synchronized(this) { reconcile(r.index()); publish() }
            false -> log("plugins: the catalogue could not be refreshed: ${r.lastError}")
            null -> Unit
        }
    }

    /** Installed plugins brought in line with [index]: updated, taken off, or held for the user's agreement. */
    private fun reconcile(index: PluginIndex?) {
        if (index == null) return
        val byId = index.plugins.filter { PluginManifests.listed(it, channel) }.associateBy { it.id }
        val next = list.map { p ->
            val m = byId[p.id] ?: return@map p.copy(delisted = true)
            val widens = !p.manifest.hosts.containsAll(m.hosts) || !p.manifest.permissions.containsAll(m.permissions)
            p.copy(manifest = m, delisted = false, needsReview = p.needsReview || widens)
        }
        if (next != list) save(next, publish = false)
    }

    private fun save(next: List<InstalledPlugin>, publish: Boolean = true) {
        list = next
        file?.let { f ->
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(PluginManifests.json.encodeToString(listSerializer, next))
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }.onFailure { log("plugins: installed.json not saved: ${it.message}") }
        }
        if (publish) publish()
    }

    private fun publish() = Providers.setPlugins(active().map { WebPluginProvider(it.manifest, "Trackhop/$appVersion") })
}
