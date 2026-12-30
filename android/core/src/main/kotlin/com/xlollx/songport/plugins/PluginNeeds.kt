package com.xlollx.songport.plugins

import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.diy.DiyNames
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** An installed plugin app, next to Trackhop. */
class PluginApp(val id: String, val name: String, val version: String)

/** The plugin apps of this phone, told by the app. */
object PluginApps {
    /** The one the connectors use first; null where they are inside Trackhop or no such app exists (GitHub, F-Droid, Desktop, Docker). It asks the system, never the plugin. */
    @Volatile var installed: ((Env) -> List<PluginApp>)? = null
}

/**
 * A plugin a set-up was using when it was saved ([ConfigBackup.Snapshot.pluginsUsed]), of any kind: what it
 * is, and the syncs (their ids) and accounts (connector ids) that need it. No address, key or account's
 * name. Only said on a restore: nothing is installed, switched on or trusted because of it.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UsedPlugin(
    /** [APP], [WEB] or [BUILT_IN]; a later version's own kind is skipped. */
    val kind: String,
    val id: String,
    val name: String = "",
    val version: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val syncs: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val accounts: List<String> = emptyList(),
) {
    companion object {
        const val APP = "app"
        const val WEB = "web"
        const val BUILT_IN = "built-in"
    }
}

/**
 * Which plugin each sync needs, and whether it is here. What is missing comes from the syncs themselves,
 * so a file of 2.4.6, which names no plugin app, is read the same way.
 */
object PluginNeeds {
    enum class Kind {
        /** The plugin app that serves the connector is not installed. */
        APP,
        /** The web plugin is not installed. */
        WEB,
        /** It is installed and off, or may not give its playlists. */
        OFF,
        /** It is installed and its key is not. */
        KEY,
        /** From a backup, until the plugin list confirms it: nothing for the person to do. */
        LIST,
        /** No connector of this version has that service, or a do-it-yourself one is not here. */
        SERVICE,
        /** Built into Trackhop, and added there but not here. No sync needs it. */
        BUILT_IN,
        /** A do-it-yourself service that is here by name and has to be taught, or signed in to, again: a backup never brings how it is read, nor a sign-in. */
        SIGN_IN,
    }

    /** One thing missing here: [names] the plugins', or the services that need it, at most [MOST] from a file and [more] beside them; [syncs] how many wait for it. */
    data class Missing(val kind: Kind, val names: List<String>, val syncs: Int, val more: Int = 0)

    /** Said of an id that does not look like a service's: the app has its own words for it. */
    const val UNKNOWN = "an unknown service"
    private const val MOST = 5
    private val SERVICE_ID = Regex("[a-z0-9_.@-]{1,40}")

    private class Need(val kind: Kind, val name: String)

    private fun sides(job: SyncJob): List<String> = listOfNotNull(job.source.provider, job.target.provider, job.via).filter { it.isNotEmpty() }.distinct()

    private fun need(env: Env, id: String): Need? {
        if (PluginSources.isPlugin(id)) {
            // Switched off, web plugins are nothing this version has.
            val here = Providers.plugins() ?: return Need(Kind.SERVICE, id.removePrefix(PluginSources.PREFIX))
            val p = here.installed(id.removePrefix(PluginSources.PREFIX)) ?: return Need(Kind.WEB, id.removePrefix(PluginSources.PREFIX))
            val name = p.parsed?.name ?: p.id
            return when {
                // Off until the person has read what it may do, whether or not the list has confirmed it by then.
                p.restored -> Need(Kind.OFF, name)
                p.unconfirmed -> Need(Kind.LIST, name)
                !here.usable(p) -> Need(Kind.OFF, name)
                here.keyMissing(p) -> Need(Kind.KEY, name)
                else -> null
            }
        }
        DiyServices.numberOf(id)?.let { n ->
            val here = Providers.diy()?.get(n)
            return when {
                here?.state == DiyService.State.RECEIVED -> Need(Kind.SIGN_IN, here.name)
                here == null || here.recipe == null -> Need(Kind.SERVICE, here?.name ?: DiyNames.said(n))
                !Providers.byId(id)!!.isConnected(env) -> Need(Kind.SIGN_IN, here.name)
                else -> null
            }
        }
        // An account the settings do not have yet (a file read, not brought in) is its service's.
        val p = Providers.byId(id) ?: Providers.byId(id.substringBefore('@')) ?: return Need(Kind.SERVICE, id.replace("_bridge", "_web"))
        return if (p.pluginBased && PluginApps.installed?.invoke(env)?.isEmpty() == true) Need(Kind.APP, p.displayName) else null
    }

    /** What a set-up being saved uses; null when that is no plugin, and the file has no word of them. */
    fun used(env: Env, jobs: List<SyncJob>, connectors: List<String>): List<UsedPlugin>? {
        val out = ArrayList<UsedPlugin>()
        fun based(id: String) = Providers.byId(id)?.pluginBased == true
        PluginApps.installed?.let { runCatching { it(env) }.getOrNull() }.orEmpty().forEachIndexed { i, a ->
            val first = i == 0
            out += UsedPlugin(
                UsedPlugin.APP, a.id, a.name, a.version,
                syncs = if (first) jobs.filter { j -> sides(j).any(::based) }.map { it.id } else emptyList(),
                accounts = if (first) connectors.filter(::based) else emptyList(),
            )
        }
        Providers.plugins()?.all().orEmpty().forEach { p ->
            val m = p.parsed ?: return@forEach
            if (p.id in BuiltInPlugins.all) { if (p.enabled) out += UsedPlugin(UsedPlugin.BUILT_IN, p.id, m.name, m.version.toString()) }
            else out += UsedPlugin(UsedPlugin.WEB, p.id, m.name, m.version.toString(), syncs = jobs.filter { PluginSources.PREFIX + p.id in sides(it) }.map { it.id })
        }
        return out.ifEmpty { null }
    }

    /**
     * What the set-up of [s] needs and is not here, one entry for the plugin app, one for the services this
     * version does not have, and one for each web plugin. [before] it is brought in: without the web plugins the file itself brings.
     */
    fun missing(env: Env, s: ConfigBackup.Snapshot, before: Boolean = false): List<Missing> {
        val found = LinkedHashMap<Pair<Kind, String>, Pair<LinkedHashSet<String>, HashSet<String>>>()
        fun add(n: Need, job: SyncJob?) {
            val (names, syncs) = found.getOrPut(n.kind to if (n.kind == Kind.APP || n.kind == Kind.SERVICE) "" else n.name) { LinkedHashSet<String>() to HashSet() }
            names += n.name
            job?.let { syncs += it.id }
        }
        val brought = if (before && Providers.plugins() != null) s.plugins.orEmpty().map { it.id }.toSet() else emptySet()
        // The file's do-it-yourself services by their number there; here one may have another, or be here already.
        val diy = if (before) s.diy.orEmpty().associate { DiyServices.id(it.number) to Providers.diy()?.seen(it) } else emptyMap()
        s.jobs.forEach { j ->
            // Brought in, a sync may name another number than the file's.
            sides(if (before) j else env.store.job(j.id) ?: j).forEach { id ->
                val n = when {
                    id.removePrefix(PluginSources.PREFIX) in brought -> null
                    diy[id] != null -> diy.getValue(id)!!.let { (here, name) -> if (here == null) Need(Kind.SIGN_IN, name) else need(env, here) }
                    else -> need(env, id)
                }
                n?.let { add(it, j) }
            }
        }
        // Accounts with no sync yet: only the plugin app has any.
        s.settings.connectors.forEach { id -> need(env, id)?.takeIf { it.kind == Kind.APP }?.let { add(it, null) } }
        val used = s.pluginsUsed.orEmpty()
        // Ids come from the file as they are, and its web plugins that never came have their name only there.
        val called = used.filter { it.kind == UsedPlugin.WEB }.associate { it.id to shown(it.name) }
        fun said(kind: Kind, name: String): String = when (kind) {
            Kind.SERVICE -> known(name)
            Kind.WEB -> called[name]?.ifEmpty { null } ?: known(name)
            else -> name
        }
        fun missing(kind: Kind, all: Collection<Pair<LinkedHashSet<String>, HashSet<String>>>): Missing {
            val names = all.flatMap { it.first }.map { said(kind, it) }.distinct()
            // The plugin app's are Trackhop's own services: all of them.
            val most = if (kind == Kind.APP) names.size else MOST
            return Missing(kind, names.take(most), all.flatMapTo(HashSet()) { it.second }.size, maxOf(0, names.size - most))
        }
        // A sentence for each web plugin, but one for all when they are many.
        val web = found.filterKeys { it.first == Kind.WEB }.values
        val out = if (web.size <= MOST) found.map { (key, v) -> missing(key.first, listOf(v)) }
            else found.filterKeys { it.first != Kind.WEB }.map { (key, v) -> missing(key.first, listOf(v)) } + missing(Kind.WEB, web)
        val here = Providers.plugins()
        return out + if (here == null) emptyList() else used.filter { it.kind == UsedPlugin.BUILT_IN }.mapNotNull { BuiltInPlugins.all[it.id] }
            .filter { here.installed(it.id)?.enabled != true }.map { Missing(Kind.BUILT_IN, listOf(it.name), 0) }
    }

    /** A name a file gives, as a page may show it: without what nobody sees or turns the text around. */
    private fun shown(name: String): String = buildString { name.codePoints().forEach { if (!PluginManifests.unsafe(it)) appendCodePoint(it) } }.trim().take(60)

    /** A service's id a file gives, or that it is none. */
    private fun known(id: String): String = if (SERVICE_ID.matches(id)) id else UNKNOWN

    /** The syncs of [jobs] whose plugin is not here: a restore writes them down ([StoreData.pluginWaits]). */
    fun waiting(env: Env, jobs: List<SyncJob>): Set<String> = jobs.filter { j -> sides(j).any { need(env, it) != null } }.map { it.id }.toSet()

    /** What [waits] answers, for a card: nothing is written. */
    fun held(env: Env, job: SyncJob): Boolean = job.id in env.store.data.pluginWaits && sides(job).any { need(env, it) != null }

    /**
     * Whether a scheduled run of [job] waits: a restore brought it without its plugin, and that is still not
     * here. Once it is, the sync runs at its time as before, with nothing to set up again. A sync no restore marked is
     * never held here: it runs, and says what is wrong, as it always did.
     */
    fun waits(env: Env, job: SyncJob): Boolean {
        if (job.id !in env.store.data.pluginWaits) return false
        if (held(env, job)) return true
        env.store.update { it.copy(pluginWaits = it.pluginWaits - job.id) }
        return false
    }
}
