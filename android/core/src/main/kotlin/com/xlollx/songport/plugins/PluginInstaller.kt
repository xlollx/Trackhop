package com.xlollx.songport.plugins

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
)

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
 * - App plugins are never installed by Trackhop: one of the list is shown ([Found.App]); a pasted one is
 *   refused.
 */
class PluginInstaller(private val policy: PluginPolicy, private val net: PluginNet = PluginNet.shared) {

    /** A web plugin the user may allow: [base] is null while a self-hosted one waits for its address. */
    class Candidate(val manifest: PluginManifest, val base: String?, val listed: Boolean) {
        val needsAddress: Boolean get() = base == null
        /** Where it answers, for the consent sheet. */
        val host: String? get() = base?.toHttpUrlOrNull()?.host
    }

    sealed class Found {
        class Web(val candidate: Candidate) : Found()
        /** An app plugin of the list: installed by the user from outside Trackhop. */
        class App(val entry: PluginCatalog.Entry) : Found()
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
        /** An app plugin: not something Trackhop installs. */
        NOT_WEB,
        /** Not for this platform. */
        OTHER_PLATFORM,
        /** Needs a newer Trackhop (detail: the version). */
        NEEDS_NEWER_APP,
        /** The plugin says it answers at another address. */
        WRONG_ADDRESS,
        /** Ids under org.trackhop. come only from the list. */
        RESERVED,
        /** The address could not be reached (detail: why). */
        UNREACHABLE,
    }

    /** A plugin of the list, picked in the catalog. */
    fun fromCatalog(entry: PluginCatalog.Entry): Found {
        val m = entry.manifest
        return when {
            !PluginCatalog.offeredBy(policy.channel, m) -> Found.Refused(Reason.NOT_LISTED)
            m.kind == PluginKind.APP -> Found.App(entry)
            !m.runsOn(policy.platform) -> Found.Refused(Reason.OTHER_PLATFORM)
            entry.needs != null -> Found.Refused(Reason.NEEDS_NEWER_APP, entry.needs.toString())
            else -> Found.Web(Candidate(m, m.web?.base, listed = true))
        }
    }

    /** What the user pasted: an id, a trackhop.org/plugins link, or a plugin's address. */
    suspend fun find(input: String, snapshot: PluginCatalog.Snapshot, catalog: PluginCatalog): Found {
        catalog.find(snapshot, input)?.let { return fromCatalog(it) }
        val base = PluginCatalog.webBaseOf(input) ?: return Found.Refused(if (PluginManifests.validId(input.trim())) Reason.NOT_LISTED else Reason.NOT_AN_ADDRESS)
        val m = when (val r = fetchManifest(base)) {
            is Fetched.Ok -> r.manifest
            is Fetched.No -> return r.refused
        }
        snapshot.byId(m.id)?.let { entry ->
            val listed = entry.manifest
            if (listed.kind != PluginKind.WEB) return Found.Refused(Reason.NOT_WEB)
            // A fixed-address plugin of the list is found by its address above: here it would be another address claiming its id.
            if (listed.web?.selfHosted != true) return Found.Refused(Reason.WRONG_ADDRESS, listed.web?.base)
            return when (val f = fromCatalog(entry)) {
                is Found.Web -> Found.Web(Candidate(listed, base, listed = true))
                else -> f
            }
        }
        if (!policy.anyWebByUrl) return Found.Refused(Reason.NOT_LISTED)
        return unlisted(m, base)
    }

    /** A self-hosted plugin of the list with the address of the user's server: checked to answer as that plugin. */
    suspend fun withAddress(candidate: Candidate, address: String): Found {
        val web = candidate.manifest.web ?: return Found.Refused(Reason.NOT_WEB)
        val base = selfHostedBase(address, web.path) ?: return Found.Refused(Reason.NOT_AN_ADDRESS)
        return when (val r = fetchManifest(base)) {
            is Fetched.No -> r.refused
            is Fetched.Ok -> if (r.manifest.id != candidate.manifest.id) Found.Refused(Reason.WRONG_ADDRESS)
            else Found.Web(Candidate(candidate.manifest, base, candidate.listed))
        }
    }

    private fun unlisted(m: PluginManifest, base: String): Found {
        val web = m.web
        return when {
            m.kind != PluginKind.WEB || web == null -> Found.Refused(Reason.NOT_WEB)
            m.id.startsWith("org.trackhop.") -> Found.Refused(Reason.RESERVED)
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

    private suspend fun fetchManifest(base: String): Fetched {
        val reach = reachOf(base)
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
                Fetched.No(Found.Refused(if (p.newer) Reason.NEEDS_NEWER_APP else Reason.INVALID, p.problems.take(3).joinToString("; ")))
        }
    }

    companion object {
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
            if (t.isEmpty() || t.length > 500 || t.any { it.isWhitespace() || PluginManifests.unsafe(it) }) return null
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
