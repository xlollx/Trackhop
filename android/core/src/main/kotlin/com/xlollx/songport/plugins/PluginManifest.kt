package com.xlollx.songport.plugins

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A plugin as the registry lists it (manifest format 1, docs/plugins/manifest.schema.json): data
 * only, never code. A "web" plugin is a set of HTTPS endpoints on its author's server that answer
 * JSON ([WebPluginProvider] reads them); an "app" plugin is a separate app (Android), trusted by
 * the SHA-256 of its signing certificate in [signature]. Every field has a default so that a broken
 * manifest parses and [PluginManifests.problems] can say what is wrong with it.
 */
@Serializable
data class PluginManifest(
    val manifestVersion: Int = 0,
    /** Reverse-DNS, lower case: "org.example.charts". Never changes once listed. */
    val id: String = "",
    val name: String = "",
    /** The plugin's own version, x.y.z. */
    val version: String = "",
    val author: String = "",
    /** Its page or source repository (https). */
    val homepage: String = "",
    /** SPDX expression: "MIT", "AGPL-3.0-only". */
    val license: String = "",
    val description: String = "",
    /** [PluginManifests.TYPE_WEB] or [PluginManifests.TYPE_APP]. */
    val type: String = PluginManifests.TYPE_WEB,
    /** What it offers: [PluginManifests.CAPABILITIES]. */
    val capabilities: List<String> = emptyList(),
    /** Web plugins: the base address of its endpoints (https, on one of [hosts]). */
    val endpoint: String? = null,
    /** Web plugins: the only hosts Trackhop will send a request to for it. */
    val hosts: List<String> = emptyList(),
    /** What Trackhop hands it, shown to the user: [PluginManifests.PERMISSIONS]. */
    val permissions: List<String> = emptyList(),
    /** The oldest Trackhop (app version, x.y.z) that can use it. */
    val minTrackhop: String = "",
    /** Set by the registry: official APIs or public data only, so listed in the Google Play build too. */
    val play: Boolean = false,
    /** Set by the registry: one of Trackhop's own plugins (the Microsoft Store's package lists only these). */
    val official: Boolean = false,
    /** App plugins: the Android package. */
    val packageName: String? = null,
    /** App plugins: the signing certificates an installed copy must have. */
    val signature: PluginSignature? = null,
)

@Serializable
data class PluginSignature(
    /** SHA-256 of the app's signing certificate, 64 lower-case hex digits; more than one during a key rotation. */
    val apkCertSha256: List<String> = emptyList(),
)

/** The registry's index.json: every listed plugin, signed as a whole (index.json.sig, see [PluginRegistry]). */
@Serializable
data class PluginIndex(
    val schema: Int = 0,
    /** When the registry made it (ISO-8601, UTC): an index older than the one already held is refused. */
    val generated: String = "",
    val plugins: List<PluginManifest> = emptyList(),
)

/** Where the catalogue is shown: what each distribution may list (see [PluginManifests.listed]). */
enum class PluginChannel {
    /** GitHub, F-Droid, Desktop and Docker: every web plugin of the registry. */
    FULL,
    /** Google Play and AppGallery: only web plugins the registry marked `play`. */
    STORE,
    /** The Microsoft Store's Desktop package (and server users without unofficial connectors): only our own `play` plugins. */
    OFFICIAL_ONLY,
}

object PluginManifests {
    const val FORMAT = 1
    const val TYPE_WEB = "web"
    const val TYPE_APP = "app"

    /** Public playlists the plugin offers (GET {endpoint}/catalog). */
    const val CATALOG = "catalog"
    /** A playlist's tracks by its id (GET {endpoint}/playlists/{id}/tracks). */
    const val PLAYLISTS_READ = "playlists.read"
    /** Candidates for a song (GET {endpoint}/search). */
    const val SEARCH = "search"
    val CAPABILITIES = setOf(CATALOG, PLAYLISTS_READ, SEARCH)

    /** The title, artists, album, duration and ISRC of the songs Trackhop looks up there: needed by [SEARCH]. */
    const val TRACK_METADATA = "tracks.metadata"
    val PERMISSIONS = setOf(TRACK_METADATA)

    private const val MAX_HOSTS = 10
    private val ID = Regex("^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9-]*)+$")
    private val SEMVER = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,6}$")
    // A DNS name with a real top-level domain: no IP address, no "localhost", no port, no wildcard.
    private val HOST = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")
    private val PACKAGE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val SPDX = Regex("^[A-Za-z0-9.+-]+( (AND|OR|WITH) [A-Za-z0-9.+-]+)*$")

    /** Lenient on fields it does not know (a newer format's additions), strict on the ones it does. */
    val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): PluginManifest = json.decodeFromString(PluginManifest.serializer(), text)
    fun parseIndex(text: String): PluginIndex = json.decodeFromString(PluginIndex.serializer(), text)
    fun encode(m: PluginManifest): String = json.encodeToString(PluginManifest.serializer(), m)

    /** What is wrong with [m], in plain words; empty when it is a valid manifest of format 1. */
    fun problems(m: PluginManifest): List<String> = buildList {
        if (m.manifestVersion != FORMAT) add("manifestVersion must be $FORMAT")
        if (!ID.matches(m.id) || m.id.length > 100) add("id must be reverse-DNS in lower case, like org.example.charts")
        if (m.name.isBlank() || m.name.length > 60) add("name must be 1 to 60 characters")
        if (!SEMVER.matches(m.version)) add("version must be x.y.z")
        if (m.author.isBlank() || m.author.length > 100) add("author must be 1 to 100 characters")
        if (!https(m.homepage)) add("homepage must be an https address")
        if (!SPDX.matches(m.license)) add("license must be an SPDX expression, like MIT or AGPL-3.0-only")
        if (m.description.length > 500) add("description must be at most 500 characters")
        if (!SEMVER.matches(m.minTrackhop)) add("minTrackhop must be x.y.z")
        if (m.capabilities.any { it !in CAPABILITIES }) add("unknown capability: ${m.capabilities.filter { it !in CAPABILITIES }.joinToString()}")
        if (m.permissions.any { it !in PERMISSIONS }) add("unknown permission: ${m.permissions.filter { it !in PERMISSIONS }.joinToString()}")
        if (m.capabilities.size != m.capabilities.toSet().size || m.hosts.size != m.hosts.toSet().size || m.permissions.size != m.permissions.toSet().size) add("capabilities, hosts and permissions must not repeat")
        when (m.type) {
            TYPE_WEB -> {
                if (m.capabilities.isEmpty()) add("a web plugin needs at least one capability")
                if (m.hosts.isEmpty() || m.hosts.size > MAX_HOSTS) add("a web plugin declares 1 to $MAX_HOSTS hosts")
                m.hosts.filterNot { HOST.matches(it) }.takeIf { it.isNotEmpty() }?.let { add("hosts must be DNS names in lower case (no IP address, port or wildcard): ${it.joinToString()}") }
                val url = m.endpoint?.toHttpUrlOrNull()
                if (url == null || url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null || url.port != 443) add("endpoint must be an https address without query, fragment, user or port")
                else if (url.host !in m.hosts) add("endpoint's host must be one of hosts")
                if (SEARCH in m.capabilities && TRACK_METADATA !in m.permissions) add("search needs the permission ${TRACK_METADATA}: the user must be told what is sent")
                if (m.packageName != null || m.signature != null) add("packageName and signature are for app plugins")
            }
            TYPE_APP -> {
                if (m.packageName == null || !PACKAGE.matches(m.packageName)) add("an app plugin needs its packageName")
                val certs = m.signature?.apkCertSha256.orEmpty()
                if (certs.isEmpty() || certs.any { !SHA256.matches(it) }) add("an app plugin needs signature.apkCertSha256: 64 lower-case hex digits each")
                if (m.endpoint != null) add("endpoint is for web plugins")
                if (m.play) add("an app plugin is never listed on Google Play")
            }
            else -> add("type must be \"$TYPE_WEB\" or \"$TYPE_APP\"")
        }
    }

    /** What is wrong with the index itself; the problems of a plugin are its own ([problems]). */
    fun indexProblems(i: PluginIndex): List<String> = buildList {
        if (i.schema != FORMAT) add("schema must be $FORMAT")
        if (runCatching { java.time.Instant.parse(i.generated) }.isFailure) add("generated must be an ISO-8601 time, like 2026-12-03T10:00:00Z")
        i.plugins.groupBy { it.id }.filter { it.value.size > 1 }.keys.takeIf { it.isNotEmpty() }?.let { add("ids listed twice: ${it.joinToString()}") }
    }

    /**
     * Whether [channel] lists [m]. Phase 1 lists web plugins only: app plugins need their installed
     * copy checked against [PluginManifest.signature], which comes later (docs/plugins/DECISIONS.md).
     */
    fun listed(m: PluginManifest, channel: PluginChannel): Boolean = m.type == TYPE_WEB && when (channel) {
        PluginChannel.FULL -> true
        PluginChannel.STORE -> m.play
        PluginChannel.OFFICIAL_ONLY -> m.play && m.official
    }

    /** True when Trackhop [appVersion] is at least [m]'s minTrackhop; a development build ("dev") takes any. */
    fun compatible(m: PluginManifest, appVersion: String): Boolean =
        appVersion.firstOrNull()?.isDigit() != true || compareVersions(appVersion, m.minTrackhop) >= 0

    /** "2.10.0" against "2.4.1", by number; anything after the numbers ("-preview") is left aside. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.takeWhile { it.isDigit() || it == '.' }.split('.').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    private fun https(s: String): Boolean = s.toHttpUrlOrNull()?.scheme == "https"
}
