package com.xlollx.songport.data

import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.BuiltInPlugins
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginStore
import java.io.File

/**
 * The web plugins a report must not name: those the person made or added by their address. Their id and name say
 * who wrote them, or whose server it is; they leave as "[a plugin]". One that is gone is known only by the
 * place its id stands in, and nothing says it was a published one: it goes too.
 */
internal class PluginNames(own: List<Pair<String, String>>, private val published: Set<String>) {
    private val ids = own.map { it.first }.sortedByDescending { it.length }.map { Regex("""(?<![\w./@-])${Regex.escape(it)}(?![\w-])""", RegexOption.IGNORE_CASE) }
    /** One word is a name only as it is written: "mixes" may be the log's own. */
    private val names = own.map { it.second.trim() }.filter { it.length >= 3 && !Redact.common(it) }.distinct().sortedByDescending { it.length }
        .map { Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""", if (' ' in it) setOf(RegexOption.IGNORE_CASE) else emptySet()) }

    /** The ids that stand by themselves, before an address that has one in it is looked for whole. */
    fun ids(text: String): String {
        var t = if ("plugin" in text) PLACE.replace(text) { m ->
            val id = m.groupValues[2].trimEnd('.')
            if (id in published || !PluginManifests.validId(id) || id.startsWith("com.xlollx.")) m.value else m.groupValues[1] + HIDDEN + m.groupValues[2].drop(id.length)
        } else text
        ids.forEach { t = it.replace(t, HIDDEN) }
        return t
    }

    fun names(text: String): String = names.fold(ids.fold(text) { t, r -> r.replace(t, HIDDEN) }) { t, r -> r.replace(t, HIDDEN) }

    companion object {
        const val HIDDEN = "[a plugin]"
        /** Where Trackhop writes a plugin's id: a source ("plugin.<id>"), a key ("plugin:<id>"), a line of the log. "++": without it a word of a thousand pieces ends the stack. */
        private val PLACE = Regex("""(?<![\w./-])(plugin[.: ])([a-z][a-z0-9-]*(?:\.[a-z0-9-]++)++)""")

        /** The plugins of [env], and the addresses of those that are the person's own. */
        fun of(env: Env): Pair<PluginNames, List<String>> {
            val all = runCatching { PluginStore(File(env.dataDir, "plugins"), env.tokens).all() }.getOrDefault(emptyList())
            val (known, own) = all.partition(PluginStore::published)
            val homes = own.map { it.base } + known.filter { it.parsed?.web?.selfHosted == true }.map { it.base }
            return PluginNames(own.map { it.id to it.parsed?.name.orEmpty() }, known.map { it.id }.toSet() + BuiltInPlugins.all.keys) to homes
        }
    }
}
