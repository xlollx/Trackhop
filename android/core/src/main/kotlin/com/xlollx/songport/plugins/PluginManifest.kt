package com.xlollx.songport.plugins

import com.xlollx.songport.net.ServerAddresses
import com.xlollx.songport.plugins.PluginVersions.Version
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where a plugin can run, as `minAppVersion` names it. */
enum class PluginPlatform(val key: String) { ANDROID("android"), DESKTOP("desktop"), DOCKER("docker") }

/**
 * What a plugin does, one switch each in its manifest's `capabilities`. The user allows each one
 * on its own before Trackhop asks the plugin for it ([PluginStore]); what Trackhop sends for each:
 * [PLAYLISTS] nothing but the playlist asked for, [LINKS] the link the user opened (one of
 * `urlPatterns`), [SEARCH] a song's title, artists, album, length and ISRC, [WRITE] playlist names
 * and the songs to add or remove, [REPORT] a problem report, each time the user approves its text (only
 * the plugin built into Trackhop: a manifest from anywhere else that declares it is refused). No plugin signs in to a service: it gets at most a key the user
 * pastes, see [PluginAuth.Key].
 */
enum class Capability(val key: String) {
    PLAYLISTS("playlists"), LINKS("links"), SEARCH("search"), WRITE("write"), REPORT("report");

    companion object {
        fun of(key: String): Capability? = entries.firstOrNull { it.key == key }
    }
}

/** How a plugin is signed in to. */
sealed class PluginAuth {
    /** Nothing to sign in to: public data. */
    data object None : PluginAuth()

    /**
     * A key or token the plugin's own service issues, pasted once by the user, kept in the token
     * vault and sent only to the plugin's address, in [header] (`Authorization` or an `X-` header),
     * after [scheme] ("Bearer", "Token") when there is one.
     */
    data class Key(val label: String, val header: String, val scheme: String?, val help: String?) : PluginAuth()
}

/**
 * Where a web plugin answers: [base] (fixed, https) or, for a [selfHosted] one (the user's own
 * server), the address the user types followed by [path].
 */
data class WebSpec(val base: String?, val selfHosted: Boolean, val path: String)

/**
 * A plugin's manifest (format [PluginManifests.FORMAT]), checked field by field by
 * [PluginManifests.parse]: nothing in it is used before that. [raw] is the manifest as written,
 * kept whole (fields this version does not know included) when a plugin is installed.
 */
data class PluginManifest(
    val id: String,
    val name: String,
    val version: Version,
    val description: String,
    val author: String,
    val license: String,
    val source: String,
    val homepage: String?,
    /** Uses only official interfaces or public data. False: an unofficial one, never in a store build, with a [notice]. */
    val official: Boolean,
    /** May be offered by the store builds (Google Play, AppGallery): web, official, and listed with `play: true`. */
    val play: Boolean,
    val notice: String?,
    val minAppVersion: Map<PluginPlatform, Version>,
    val capabilities: Set<Capability>,
    val urlPatterns: List<String>,
    val auth: PluginAuth,
    val web: WebSpec,
    val raw: JsonObject,
) {
    /** The sites whose links it would be sent, as the consent names them (`*.example.org`: that site's subdomains). */
    val linkSites: List<String> get() = urlPatterns.map { it.substringAfter("://").substringBefore('/') }.distinct()

    fun has(c: Capability): Boolean = c in capabilities

    /** Whether it can run on [platform] at all (a `minAppVersion` for it). */
    fun runsOn(platform: PluginPlatform): Boolean = platform in minAppVersion

    /** The manifest as stored: [raw] encoded again. */
    fun toJson(): String = PluginManifests.strict.encodeToString(JsonObject.serializer(), raw)
}

/** Reads and checks manifests: [parse]. */
object PluginManifests {
    /** The manifest format this Trackhop reads (`"manifest": 1`). */
    const val FORMAT = 1

    /** A manifest longer than this is refused unread. */
    const val MAX_CHARS = 64 * 1024

    /** Strict JSON (no comments, no unquoted strings, no trailing commas): what the registry's schema checks too. */
    val strict: Json = Json { isLenient = false; ignoreUnknownKeys = true; allowSpecialFloatingPointValues = false }

    /** The outcome of [parse]: a usable manifest, or every problem found in it. */
    sealed class Parsed {
        data class Ok(val manifest: PluginManifest) : Parsed()

        /** [newer]: the manifest asks for a format after [FORMAT] (it needs a newer Trackhop, it is not broken). */
        data class Invalid(val problems: List<String>, val newer: Boolean = false) : Parsed()

        val manifestOrNull: PluginManifest? get() = (this as? Ok)?.manifest
    }

    private val id = Regex("""[a-z][a-z0-9]*(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+""")
    private val license = Regex("""[A-Za-z0-9.+-]+( (OR|AND|WITH) [A-Za-z0-9.+-]+)*""")
    private val selfPath = Regex("""(/[A-Za-z0-9._~-]+)*""")
    private val xHeader = Regex("""X-[A-Za-z0-9-]{1,40}""")

    /** True when [candidate] has the shape of a plugin id (what [parse] accepts in "id"). */
    fun validId(candidate: String): Boolean = candidate.length in 3..80 && id.matches(candidate)

    /** Parses [text] (strict JSON without repeated keys, at most [MAX_CHARS]) and checks it. */
    fun parse(text: String): Parsed {
        if (text.length > MAX_CHARS) return Parsed.Invalid(listOf("the manifest is longer than $MAX_CHARS characters"))
        val element = try { StrictJson.parse(text) } catch (e: StrictJson.Invalid) { return Parsed.Invalid(listOf(e.message ?: "not valid JSON")) }
        return parse(element)
    }

    /** Checks an already parsed manifest that came from outside: the plugin list, an address, a file. */
    fun parse(element: JsonElement): Parsed = check(element, builtIn = false)

    /** A manifest compiled into Trackhop ([BuiltInPlugins]). */
    internal fun builtIn(text: String): PluginManifest = when (val p = check(StrictJson.parse(text), builtIn = true)) {
        is Parsed.Ok -> p.manifest
        is Parsed.Invalid -> error(p.problems.joinToString())
    }

    private fun check(element: JsonElement, builtIn: Boolean): Parsed {
        val o = element as? JsonObject ?: return Parsed.Invalid(listOf("the manifest must be a JSON object"))
        val c = Check(o)
        val format = c.long("manifest", required = true)
        if (format != null && format > FORMAT) return Parsed.Invalid(listOf("manifest format $format needs a newer Trackhop (this one reads $FORMAT)"), newer = true)
        if (format != null && format != FORMAT.toLong()) c.problem("manifest: must be $FORMAT")

        val pluginId = c.string("id", 3, 80)?.also {
            if (!id.matches(it)) c.problem("id: lower-case reverse-DNS name, like org.example.plugin")
            else if (!builtIn && it in BuiltInPlugins.all) c.problem("id: this plugin is built into Trackhop")
        }
        // Data behind an address is the only kind there is: a later kind is not for this Trackhop.
        c.string("kind", 1, 10)?.let { if (it != "web") c.problem("kind: must be \"web\"") }
        val name = c.text("name", 50)
        val version = c.string("version", 5, 32)?.let { v -> PluginVersions.parse(v) ?: null.also { c.problem("version: MAJOR.MINOR.PATCH, like 1.0.0") } }
        val description = c.text("description", 300)
        val author = c.text("author", 80)
        val lic = c.string("license", 1, 80)?.also { if (!license.matches(it)) c.problem("license: an SPDX identifier, like GPL-3.0-only") }
        val source = c.string("source", 9, 300)?.also { httpsUrl(c, "source", it) }
        val homepage = c.string("homepage", 9, 300, required = false)?.also { httpsUrl(c, "homepage", it) }
        val official = c.bool("official", required = true) ?: false
        val play = c.bool("play", required = false) ?: false
        val notice = c.text("notice", 600, required = !official)

        val minApp = linkedMapOf<PluginPlatform, Version>()
        c.obj("minAppVersion", required = true)?.let { m ->
            for ((k, v) in m) {
                val platform = PluginPlatform.entries.firstOrNull { it.key == k }
                if (platform == null) { c.problem("minAppVersion: unknown platform \"${k.take(20)}\" (android, desktop, docker)"); continue }
                val ver = (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(PluginVersions::parse)
                if (ver == null) c.problem("minAppVersion.$k: MAJOR.MINOR.PATCH") else minApp[platform] = ver
            }
            if (m.isEmpty()) c.problem("minAppVersion: name at least one platform")
        }

        val caps = linkedSetOf<Capability>()
        c.obj("capabilities", required = true)?.let { m ->
            for ((k, v) in m) {
                val on = (v as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                if (on == null) { c.problem("capabilities.${k.take(20)}: true or false"); continue }
                // A capability this Trackhop does not know is skipped: later versions add them.
                if (on) Capability.of(k)?.let(caps::add)
            }
            if (!builtIn && caps.remove(Capability.REPORT)) c.problem("capabilities.report: only for the plugin built into Trackhop")
            else if (caps.isEmpty()) c.problem("capabilities: at least one of ${Capability.entries.filter { it != Capability.REPORT }.joinToString { it.key }} must be true")
        }

        val patterns = c.array("urlPatterns", required = false)?.let { a ->
            if (a.size > 20) c.problem("urlPatterns: 20 at most")
            a.mapIndexedNotNull { i, e ->
                val p = (e as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (p == null) { c.problem("urlPatterns[$i]: a string"); return@mapIndexedNotNull null }
                UrlPatterns.check(p)?.let { why -> c.problem("urlPatterns[$i]: $why"); null } ?: p
            }
        }.orEmpty()

        val auth = c.obj("auth", required = true)?.let { parseAuth(c, it) }
        val web = c.obj("web", required = true)?.let { parseWeb(c, it) }

        // What goes with what.
        // Trackhop's name is not another author's to use, on a sheet that asks for the user's trust.
        for ((field, value) in listOf("name" to name, "author" to author)) {
            if (value != null && "trackhop" in plainLetters(value) && pluginId?.startsWith(PluginInstaller.OWN) != true) c.problem("$field: \"Trackhop\" is for Trackhop's own plugins")
        }
        if (play && !official) c.problem("play: needs official: true")
        if (Capability.LINKS in caps && patterns.isEmpty()) c.problem("urlPatterns: required with capabilities.links")
        if (Capability.LINKS !in caps && patterns.isNotEmpty()) c.problem("urlPatterns: only with capabilities.links")
        if (Capability.WRITE in caps && (Capability.PLAYLISTS !in caps || Capability.SEARCH !in caps)) c.problem("capabilities.write: needs playlists and search too")

        if (c.problems.isNotEmpty()) return Parsed.Invalid(c.problems)
        return Parsed.Ok(PluginManifest(
            id = pluginId!!, name = name!!, version = version!!, description = description!!, author = author!!,
            license = lic!!, source = source!!, homepage = homepage, official = official, play = play, notice = notice,
            minAppVersion = minApp, capabilities = caps, urlPatterns = patterns, auth = auth!!, web = web!!, raw = o,
        ))
    }

    private fun parseAuth(c: Check, a: JsonObject): PluginAuth? = when ((a["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content) {
        "none" -> PluginAuth.None
        "key" -> {
            val sub = Check(a, "auth.")
            val label = sub.text("label", 40)
            val header = sub.string("header", 1, 42)?.also { h -> if (h != "Authorization" && !xHeader.matches(h)) sub.problem("auth.header: Authorization or an X- header") }
            val scheme = sub.string("scheme", 1, 10, required = false)?.also { s -> if (s !in setOf("Bearer", "Token")) sub.problem("auth.scheme: Bearer or Token") }
            val help = sub.string("help", 9, 300, required = false)?.also { httpsUrl(sub, "auth.help", it) }
            sub.problems.forEach(c::problem)
            if (sub.problems.isEmpty()) PluginAuth.Key(label!!, header!!, scheme, help) else null
        }
        else -> null.also { c.problem("auth.type: \"none\" or \"key\"") }
    }

    private fun parseWeb(c: Check, w: JsonObject): WebSpec? {
        val sub = Check(w, "web.")
        val self = sub.bool("selfHosted", required = false) ?: false
        val base = sub.string("base", 9, 300, required = !self)
        val path = sub.string("path", 0, 100, required = false) ?: ""
        if (self && base != null) sub.problem("web.base: a self-hosted plugin has no fixed address (the user types it)")
        if (!self && "path" in w) sub.problem("web.path: only for a self-hosted plugin")
        if (!selfPath.matches(path)) sub.problem("web.path: like /plugin/v1 (letters, digits, . _ ~ -)")
        if (base != null) {
            httpsUrl(sub, "web.base", base)
            if (base.endsWith("/")) sub.problem("web.base: no final slash")
        }
        sub.problems.forEach(c::problem)
        return if (sub.problems.isEmpty()) WebSpec(base, self, path) else null
    }

    /**
     * An address a manifest gives: https, a domain name (not an IP address, not a name on the
     * home network), no port, no user, no query, no fragment.
     */
    private fun httpsUrl(c: Check, field: String, value: String) {
        val u = value.toHttpUrlOrNull()
        val authority = value.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#')
        when {
            !value.startsWith("https://") || u == null || value.any { it.isWhitespace() } -> c.problem("$field: an https:// address")
            '@' in authority -> c.problem("$field: no user or password in the address")
            ':' in authority -> c.problem("$field: the default port only (no :port)")
            '?' in value || '#' in value -> c.problem("$field: no query (?) and no fragment (#)")
            !isPublicName(u.host) -> c.problem("$field: a domain name, not an IP address or a home-network name")
        }
    }

    /** A domain on the internet: dotted labels ending in letters, not an IP literal, not a home-network name. */
    internal fun isPublicName(host: String): Boolean {
        val h = host.lowercase()
        if (ServerAddresses.isLocal(h) || ':' in h) return false
        val labels = h.split('.')
        return labels.size >= 2 && labels.last().all { it in 'a'..'z' } && labels.last().length >= 2
    }

    /** Collects problems while reading fields of [o]; [prefix] names nested objects in the messages. */
    private class Check(val o: JsonObject, val prefix: String = "") {
        val problems = mutableListOf<String>()
        fun problem(text: String) { problems += text }

        private fun present(key: String, required: Boolean): JsonElement? {
            val v = o[key]
            if (v == null || v is JsonNull) { if (required) problem("$prefix$key: required"); return null }
            return v
        }

        fun string(key: String, min: Int, max: Int, required: Boolean = true): String? {
            val v = present(key, required) ?: return null
            val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null.also { problem("$prefix$key: a string") }
            if (s.length < min || s.length > max) return null.also { problem("$prefix$key: $min to $max characters") }
            if (hasUnsafe(s)) return null.also { problem("$prefix$key: control, invisible or direction characters are not allowed") }
            return s
        }

        /** A text shown to the user: one line, trimmed, not empty. */
        fun text(key: String, max: Int, required: Boolean = true): String? {
            val s = string(key, 1, max, required) ?: return null
            if (s != s.trim() || s.isBlank()) return null.also { problem("$prefix$key: no spaces at either end") }
            return s
        }

        fun bool(key: String, required: Boolean): Boolean? {
            val v = present(key, required) ?: return null
            return (v as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: null.also { problem("$prefix$key: true or false") }
        }

        fun long(key: String, required: Boolean): Long? {
            val v = present(key, required) ?: return null
            val p = (v as? JsonPrimitive)?.takeIf { !it.isString } ?: return null.also { problem("$prefix$key: a whole number") }
            return p.longOrNull?.takeIf { p.content.all { ch -> ch.isDigit() } } ?: null.also { problem("$prefix$key: a whole number") }
        }

        fun obj(key: String, required: Boolean): JsonObject? {
            val v = present(key, required) ?: return null
            return v as? JsonObject ?: null.also { problem("$prefix$key: an object") }
        }

        fun array(key: String, required: Boolean): JsonArray? {
            val v = present(key, required) ?: return null
            return v as? JsonArray ?: null.also { problem("$prefix$key: an array") }
        }
    }

    /**
     * Characters (code points) a plugin's texts may not carry: controls, line and paragraph separators, and
     * the ones nobody sees or that reorder what is seen (Unicode's "format": direction marks, zero widths,
     * tags). With them one line of a consent sheet could show as two, or read as something else.
     */
    internal fun unsafe(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
        Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true
        // Letters, marks and symbols that show as nothing: the Hangul fillers, the blank Braille cell and their like.
        else -> codePoint in 0x115F..0x1160 || codePoint == 0x3164 || codePoint == 0xFFA0 || codePoint == 0x2800 || codePoint == 0x34F || codePoint in 0x17B4..0x17B5 || codePoint in 0x180B..0x180F
    }

    /** [s] in small Latin letters as the eye reads them: without accents, and with the letters of other alphabets that look the same (for the name "Trackhop" only). */
    internal fun plainLetters(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).lowercase(java.util.Locale.ROOT)
        .filter { Character.getType(it).toByte() != Character.NON_SPACING_MARK }.map { c -> LOOK_ALIKE.indexOf(c).let { if (it < 0) c else LOOKS_LIKE[it] } }.joinToString("")

    /** Cyrillic, Greek, Cherokee (as [String.lowercase] leaves it, both cases), Armenian and the small capitals, each over the letter it is taken for. */
    private const val LOOK_ALIKE = "\u0442\u0433\u0430\u0441\u043A\u04BB\u043D\u043E\u0440\u03C4\u03C1\u03B1\u03F2\u03BA\u03B7\u03BF\u0570\u0585\u13A2\uAB72\u13A1\u13D2\uABA2\u13AA\uAB7A\u13DF\uABAF\u13E6\uABB6\u13BB\uAB8B\u13E2\uABB2\u1D1B\u0280\u1D00\u1D04\u1D0B\u029C\u1D0F\u1D18\u0251\u01310"
    private const val LOOKS_LIKE = "trackhhoptpackhohottrrraacckkhhpptrackhopaio"

    /** Whether any character of [s] is [unsafe]. */
    internal fun hasUnsafe(s: String): Boolean = clean(s) { false } != s

    /** [s] without its [unsafe] characters, except those to [keep]. */
    internal fun clean(s: String, keep: (Int) -> Boolean): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i)
            if (!unsafe(c) || keep(c)) out.appendCodePoint(c)
            i += Character.charCount(c)
        }
        return out.toString()
    }
}
