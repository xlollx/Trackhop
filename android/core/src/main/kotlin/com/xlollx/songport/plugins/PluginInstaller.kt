package com.xlollx.songport.plugins

import com.xlollx.songport.community.Community
import com.xlollx.songport.net.ServerAddresses
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What a build lets the user add.
 *
 * - [channel]: the list it shows (the store builds: official web plugins with `play: true` only).
 * - [anyWebByUrl]: whether a web plugin that is not in that list may be added by pasting its
 *   address. A build constant (`PLUGINS_ANY_WEB_URL` on Android), never a user setting: on in the
 *   GitHub and F-Droid builds, Desktop and Docker; off in Google Play, AppGallery and the Microsoft
 *   Store package, where a pasted address adds only a plugin of their list.
 */
data class PluginPolicy(
    val channel: PluginCatalog.Channel,
    val anyWebByUrl: Boolean,
    val platform: PluginPlatform,
    val appVersion: String?,
) {
    /**
     * Whether this build uses [p], installed here: what it would not add it does not call either. A data
     * folder may come from another build (the GitHub app's, then Google Play's over it; Desktop's, then the Microsoft Store package's).
     */
    fun allows(p: InstalledPlugin): Boolean =
        if (p.listed) p.parsed?.let { PluginCatalog.offeredBy(channel, it) } == true else anyWebByUrl
}

/**
 * Turns what the user picked or pasted into a plugin ready for the consent sheet ([Found.Web]),
 * following the build's [policy]:
 *
 * - A plugin of the list (picked, or pasted as its id, its address or its trackhop.org link) is always
 *   the registry's copy of its manifest.
 * - Any other pasted address is asked for its `manifest.json`: if that names a plugin of the list, the
 *   registry's copy is used (and the address must be the listed one, unless the plugin is self-hosted);
 *   otherwise it is added only where [PluginPolicy.anyWebByUrl] is on, as "not in the list", and only
 *   when its manifest says it answers at that very address.
 * - Where that is off, whatever an address answers that is not a plugin of the list is [Reason.NOT_LISTED]
 *   and nothing more: what the address says, and what is wrong with it, is not that build's to tell.
 */
class PluginInstaller(
    private val policy: PluginPolicy,
    private val net: PluginNet = PluginNet.shared,
    private val builtIn: Set<String> = BuiltInPlugins.all.keys,
) {
    /** Trackhop Community, built into the app: null while this build does not offer it, or the signed list has switched it off. */
    fun community(snapshot: PluginCatalog.Snapshot): Candidate? =
        BuiltInPlugins.all[Community.ID]?.takeIf { Community.offered && Community.ID !in snapshot.off }?.let { Candidate(it, it.web.base, listed = true) }

    /** A web plugin the user may allow: [base] is null while a self-hosted one waits for its address. */
    class Candidate(
        val manifest: PluginManifest,
        val base: String?,
        val listed: Boolean,
        /** Of a backup ([PluginStore.restored]): what was allowed there, ticked to start with; null for a new one. */
        val before: Set<Capability>? = null,
        /** Its key came with the backup: typing one is not needed. */
        val keyKept: Boolean = false,
    ) {
        /** What the consent sheet ticks to start with: reading, never changing the user's playlists. */
        val ticked: Set<Capability> get() = before ?: (manifest.capabilities - Capability.WRITE)
        val needsAddress: Boolean get() = base == null
        /** Where it answers, for the consent sheet. */
        val host: String? get() = base?.toHttpUrlOrNull()?.host
    }

    sealed class Found {
        class Web(val candidate: Candidate) : Found()
        class Refused(val reason: Reason, val detail: String? = null) : Found()
    }

    enum class Reason {
        /** Neither a plugin of the list nor a web address. */
        NOT_AN_ADDRESS,
        /** Not in this build's list, and this build adds plugins of its list only. */
        NOT_LISTED,
        /** The address does not answer like a plugin. */
        NOT_A_PLUGIN,
        /** The manifest is not valid (see detail). */
        INVALID,
        /** Not for this platform. */
        OTHER_PLATFORM,
        /** Needs a newer Trackhop (detail: the version, null when its manifest is of a later format). */
        NEEDS_NEWER_APP,
        /** The plugin says it answers at another address. */
        WRONG_ADDRESS,
        /** The id of a plugin installed from the list: one at an address of its own would take its place. */
        TAKEN,
        /** Ids under org.trackhop. come only from the list, those of [BuiltInPlugins] only with the app. */
        RESERVED,
        /** The signed list here is too old to add a plugin from. */
        OLD_LIST,
        /** The address could not be reached (detail: why). */
        UNREACHABLE,
    }

    /** A plugin of the list, picked in the catalog. */
    fun fromCatalog(entry: PluginCatalog.Entry): Found {
        val m = entry.manifest
        return when {
            !PluginCatalog.offeredBy(policy.channel, m) -> Found.Refused(Reason.NOT_LISTED)
            !m.runsOn(policy.platform) -> Found.Refused(Reason.OTHER_PLATFORM)
            entry.needs != null -> Found.Refused(Reason.NEEDS_NEWER_APP, entry.needs.toString())
            entry.old -> Found.Refused(Reason.OLD_LIST)
            else -> Found.Web(Candidate(m, m.web.base, listed = true))
        }
    }

    /**
     * The plugin [id] a backup brought in, which waits for the user to read what it may do; null when none did. An id the list has
     * is the list's plugin: a copy the file says was added by its address never stands in for it.
     */
    fun fromBackup(id: String, snapshot: PluginCatalog.Snapshot, store: PluginStore): Found? {
        val c = store.restored(id)?.takeIf { policy.allows(store.get(id)!!) } ?: return null
        val listed = snapshot.byId(id)
        return if (listed != null && !c.listed) fromCatalog(listed) else Found.Web(c)
    }

    /** What the user pasted: an id, a trackhop.org/plugins link, or a plugin's address; [store]: what is installed already. */
    suspend fun find(input: String, snapshot: PluginCatalog.Snapshot, catalog: PluginCatalog, store: PluginStore? = null): Found {
        if (PluginCatalog.namedBy(input) == Community.ID) return community(snapshot)?.let { Found.Web(it) } ?: Found.Refused(Reason.NOT_LISTED)
        store?.let { fromBackup(input.trim(), snapshot, it) }?.let { return it }
        catalog.find(snapshot, input)?.let { return fromCatalog(it) }
        val base = PluginCatalog.webBaseOf(input) ?: return Found.Refused(if (PluginManifests.validId(input.trim())) Reason.NOT_LISTED else Reason.NOT_AN_ADDRESS)
        val m = when (val r = fetchManifest(base)) {
            is Fetched.Ok -> r.manifest
            is Fetched.No -> return if (policy.anyWebByUrl || r.refused.reason == Reason.UNREACHABLE) r.refused else Found.Refused(Reason.NOT_LISTED)
        }
        snapshot.byId(m.id)?.let { entry ->
            val listed = entry.manifest
            // A fixed-address plugin of the list is found by its address above: here it would be another address claiming its id.
            if (!listed.web.selfHosted) return Found.Refused(Reason.WRONG_ADDRESS, listed.web.base)
            return when (val f = fromCatalog(entry)) {
                is Found.Web -> Found.Web(Candidate(listed, base, listed = true))
                else -> f
            }
        }
        if (!policy.anyWebByUrl) return Found.Refused(Reason.NOT_LISTED)
        if (store?.get(m.id)?.listed == true) return Found.Refused(Reason.TAKEN)
        return unlisted(m, base)
    }

    /** A self-hosted plugin of the list with the address of the user's server: checked to answer as that plugin. */
    suspend fun withAddress(candidate: Candidate, address: String): Found {
        val base = selfHostedBase(address, candidate.manifest.web.path) ?: return Found.Refused(Reason.NOT_AN_ADDRESS)
        // The user's own server, wherever its name leads (a domain that answers with a home address, too): as its calls go.
        return when (val r = fetchManifest(base, PluginNet.Reach.HOME)) {
            // The plugin is a listed one: what matters is that the user's server does not answer as it.
            is Fetched.No -> if (r.refused.reason == Reason.UNREACHABLE) r.refused else Found.Refused(Reason.NOT_A_PLUGIN)
            is Fetched.Ok -> if (r.manifest.id != candidate.manifest.id) Found.Refused(Reason.WRONG_ADDRESS)
            else Found.Web(Candidate(candidate.manifest, base, candidate.listed))
        }
    }

    private fun unlisted(m: PluginManifest, base: String): Found {
        val web = m.web
        return when {
            m.id.startsWith(OWN) || m.id in builtIn -> Found.Refused(Reason.RESERVED)
            !m.runsOn(policy.platform) -> Found.Refused(Reason.OTHER_PLATFORM)
            !PluginVersions.satisfies(policy.appVersion, m.minAppVersion.getValue(policy.platform)) ->
                Found.Refused(Reason.NEEDS_NEWER_APP, m.minAppVersion.getValue(policy.platform).toString())
            // A fixed-address plugin answers at its own https address only, never at a copy elsewhere.
            !web.selfHosted && !sameAddress(web.base, base) -> Found.Refused(Reason.WRONG_ADDRESS, web.base)
            else -> Found.Web(Candidate(m, base, listed = false))
        }
    }

    private sealed class Fetched {
        class Ok(val manifest: PluginManifest) : Fetched()
        class No(val refused: Found.Refused) : Fetched()
    }

    private suspend fun fetchManifest(base: String, reach: PluginNet.Reach = reachOf(base)): Fetched {
        net.refusal(base, reach)?.let { return Fetched.No(Found.Refused(Reason.UNREACHABLE, it)) }
        val answer = try {
            net.get("$base/manifest.json", reach, emptyMap(), PluginManifests.MAX_CHARS.toLong() * 4, 15_000)
        } catch (e: PluginNet.Failure) {
            return Fetched.No(Found.Refused(Reason.UNREACHABLE, e.message))
        }
        if (!answer.ok) return Fetched.No(Found.Refused(Reason.NOT_A_PLUGIN, "HTTP ${answer.code}"))
        return when (val p = PluginManifests.parse(answer.text)) {
            is PluginManifests.Parsed.Ok -> Fetched.Ok(p.manifest)
            is PluginManifests.Parsed.Invalid ->
                Fetched.No(if (p.newer) Found.Refused(Reason.NEEDS_NEWER_APP) else Found.Refused(Reason.INVALID, p.problems.take(3).joinToString("; ")))
        }
    }

    companion object {
        /** The ids Trackhop's own plugins have. */
        internal const val OWN = "org.trackhop."

        /** A home-network address is asked as such (plain http allowed); anything else only on the internet, over https. */
        fun reachOf(base: String): PluginNet.Reach =
            if (ServerAddresses.isLocal(base.toHttpUrlOrNull()?.host)) PluginNet.Reach.HOME else PluginNet.Reach.PUBLIC

        private fun sameAddress(a: String?, b: String): Boolean {
            val x = a?.toHttpUrlOrNull() ?: return false
            val y = b.toHttpUrlOrNull() ?: return false
            return x.scheme == y.scheme && x.host == y.host && x.port == y.port && x.encodedPath.trimEnd('/') == y.encodedPath.trimEnd('/')
        }

        /**
         * The address the user typed for their own server, with the plugin's [path] after it (unless
         * already there). No scheme: http on a home-network name or address, https otherwise.
         */
        fun selfHostedBase(address: String, path: String): String? {
            val t = address.trim()
            if (t.isEmpty() || t.length > 500 || t.any { it.isWhitespace() } || PluginManifests.hasUnsafe(t)) return null
            val withScheme = if ("://" in t) t else {
                val host = t.substringBefore('/').substringBefore(':')
                (if (ServerAddresses.isLocal(host)) "http://" else "https://") + t
            }
            val u = withScheme.toHttpUrlOrNull() ?: return null
            if (u.username.isNotEmpty() || u.password.isNotEmpty() || u.query != null || u.fragment != null) return null
            val root = u.newBuilder().encodedPath("/").build().toString().removeSuffix("/")
            val typed = u.encodedPath.trimEnd('/')
            return root + if (path.isEmpty() || typed.endsWith(path)) typed else typed + path
        }
    }
}
