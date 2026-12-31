package com.xlollx.songport.plugins

import com.xlollx.songport.data.Redact
import com.xlollx.songport.net.ServiceHosts
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer

/**
 * The web plugins no list has: added by their address, or brought by a backup and not confirmed by the list. Which ones
 * somebody uses, often their own, says who they are: no report carries their id, name or address, whatever line has it
 * ([com.xlollx.songport.data.PrivateData]). A plugin of the list is public and stays. [added] holds the ones removed since
 * too ([PluginStore.added]): the log still has their lines.
 */
class AddedPlugins(private val listed: List<Named> = emptyList(), added: List<Named> = emptyList()) {
    /** What a log may say of a plugin. */
    @Serializable data class Named(val id: String, val name: String, val base: String)

    private val added = added.filter { a -> listed.none { it == a } }
    private val services = Providers.all().flatMap { listOf(it.id, it.displayName) }.map { it.lowercase() }.toSet()
    private val public = listed.flatMap { listOf(it.id, it.name.lowercase()) }.toSet()
    private val ids = this.added.map { it.id }.filter { !public(it) }.distinct()
    private val names = this.added.map { it.name.trim() }.filter { it.lowercase() !in public && it.length > 1 && it.lowercase() !in services }.flatMap { listOf(it, nfc(it)) }.distinct()

    /** Where the added ones answer: hidden as a server of the user's is, in every form an error writes it. */
    val addresses: List<String> = this.added.map { it.base }.filter { b -> b.isNotEmpty() && listed.none { it.base == b } }.distinct()

    private val whole: Regex? = words(ids.map(Regex::escape) + names.filter { !Redact.common(it) }.map(::loose), ignoreCase = true)
    /** Called by a word of the log ("Radio"): hidden only as the plugin writes it. */
    private val exact: Regex? = words(names.filter(Redact::common).map(Regex::escape), ignoreCase = false)

    /** What a line cut short may end with the start of, and how much of it is enough to tell. */
    private val starts: List<Pair<String, Int>> = names.filter { !Redact.common(it) }.map { it to 4 } +
        (ids + addresses.mapNotNull { it.toHttpUrlOrNull()?.host }.filter { !ServiceHosts.known(it) }.flatMap { h -> listOf(h) + h.substringAfter('.').takeIf { '.' in it } }.filterNotNull().distinct())
            .map { it to it.indexOf('.') + 3 }

    /** [text] with "[a plugin]" where one is named. */
    fun hide(text: String): String {
        var t = SOURCE.replace(text) { m -> if (public(m.groupValues[1])) m.value else HIDDEN }
        t = CALL.replace(t) { m -> m.groupValues[2].let { if (public(it) || !PluginManifests.validId(it) || it.startsWith("com.xlollx.")) m.value else m.groupValues[1] + HIDDEN } }
        whole?.let { t = it.replace(t, HIDDEN) }
        exact?.let { t = it.replace(t, HIDDEN) }
        return if (starts.isEmpty()) t else t.split('\n').joinToString("\n") { uncut(it, starts, HIDDEN) }
    }

    private fun public(id: String) = id in public || id.startsWith(PluginInstaller.OWN)

    companion object {
        const val HIDDEN = "[a plugin]"

        /** The ones of this device or server; none while plugins are switched off. A sync names one that never came here, too. */
        fun of(env: Env): AddedPlugins {
            val here = runCatching { Providers.plugins()?.named() }.getOrNull() ?: return AddedPlugins()
            val synced = runCatching { env.store.data.jobs.map { it.source.provider } }.getOrDefault(emptyList()).filter(PluginSources::isPlugin).map { it.removePrefix(PluginSources.PREFIX) }
            return AddedPlugins(here.listed, here.added + synced.filter { id -> PluginManifests.validId(id) && here.added.none { it.id == id } }.map { Named(it, "", "") })
        }

        /** "++": without it an id of thousands of pieces ends the stack. Nothing stands after it in the two patterns below, so it finds the same. */
        private const val ID = """[a-z][a-z0-9]*(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)++"""
        /** A source's id and a key's: `plugin.<id>`, `plugin:<id>`. */
        private val SOURCE = Regex("""\bplugin[.:]($ID)""")
        /** An id a line calls a plugin's ("plugin org.example.x playlists ok"): one that no list is known to have goes, this version of Trackhop's or an app's stays. */
        private val CALL = Regex("""\b(plugin )($ID)""")

        /** [line] without the start of a name it was cut short in, [starts] with how much of each is enough to tell. */
        internal fun uncut(line: String, starts: List<Pair<String, Int>>, hidden: String): String {
            for ((said, least) in starts) for (n in minOf(said.length - 1, line.length) downTo least) {
                val at = line.length - n
                if (line.regionMatches(at, said, 0, n, ignoreCase = true) && (at == 0 || !line[at - 1].isLetterOrDigit()) && !Redact.common(line.substring(at).trim())) return line.substring(0, at) + hidden
            }
            return line
        }

        private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

        /** A name's words with whatever stands between them: one apostrophe for another, an underscore for a space. */
        internal fun loose(name: String): String = name.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
            .let { w -> if (w.sumOf { it.length } < 2) Regex.escape(name) else w.joinToString("""[^\p{L}\p{N}\n]{1,4}""", transform = Regex::escape) }

        internal fun words(all: List<String>, ignoreCase: Boolean): Regex? {
            if (all.isEmpty()) return null
            val any = all.sortedByDescending { it.length }.joinToString("|")
            return Regex("""(?<![\p{L}\p{N}])(?:$any)(?![\p{L}\p{N}])""", if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        }
    }
}
