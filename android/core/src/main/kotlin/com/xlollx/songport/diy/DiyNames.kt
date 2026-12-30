package com.xlollx.songport.diy

import com.xlollx.songport.data.Redact
import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.AddedPlugins
import com.xlollx.songport.providers.Providers
import okhttp3.HttpUrl

/**
 * The do-it-yourself services in a text that leaves: "do-it-yourself service 1", never the name the user gave it, its id or its site's
 * address. Which site somebody taught Trackhop says who they are. In the user's own exported log too: people paste that one on public pages.
 */
class DiyNames(services: List<Named>) {
    class Named(val number: Int, val name: String, val hosts: List<String>)

    private class Rule(val what: Regex, val by: String)

    private val known = Providers.all().flatMap { listOf(it.id, it.displayName) }.map { it.lowercase() }.toSet()
    private val rules: List<Rule>
    private val starts: List<Triple<String, Int, String>>

    init {
        val r = ArrayList<Rule>()
        val s = ArrayList<Triple<String, Int, String>>()
        for (n in services) {
            val by = said(n.number)
            val sites = n.hosts.map(::site).distinct()
            // The whole address goes, path and query too: an id of the user's may be in it.
            if (sites.isNotEmpty()) r += Rule(Regex("""(?:https?://)?(?<![A-Za-z0-9-])(?:[A-Za-z0-9-]{1,63}\.){0,8}(?:${sites.joinToString("|", transform = Regex::escape)})(?![A-Za-z0-9-])(?::\d{1,5})?(?:/[^\s"'<>]*)?""", RegexOption.IGNORE_CASE), by)
            val names = (listOf(n.name) + sites.map { it.substringBefore('.') }.filter { it.length > 4 }).distinct().filter { it.length > 1 && it.lowercase() !in known }
            AddedPlugins.words(names.filter { !Redact.common(it) }.map(AddedPlugins::loose), ignoreCase = true)?.let { r += Rule(it, by) }
            // Called by a word of the log ("Radio"): hidden only as the user wrote it.
            AddedPlugins.words(names.filter(Redact::common).map(Regex::escape), ignoreCase = false)?.let { r += Rule(it, by) }
            s += names.filter { !Redact.common(it) }.map { Triple(it, 4, by) } + sites.map { Triple(it, it.indexOf('.') + 2, by) }
        }
        rules = r
        starts = s
    }

    fun hide(text: String): String {
        var t = text
        for (r in rules) t = r.what.replace(t) { r.by }
        t = ID.replace(t) { said(it.groupValues[1].toInt()) }
        if (starts.isEmpty()) return t
        return t.split('\n').joinToString("\n") { line -> starts.fold(line) { l, (name, least, by) -> AddedPlugins.uncut(l, listOf(name to least), by) } }
    }

    companion object {
        fun said(number: Int): String = "do-it-yourself service $number"

        /** The ones of this device or person; the ids alone while the switch is off. */
        fun of(env: Env): DiyNames = DiyNames(runCatching { Providers.diy()?.names() }.getOrNull().orEmpty())

        /**
         * [line] as a log may keep it: written so from the start, not only when it leaves. Whoever keeps lines passes each through here first. While the switch is off,
         * and where no service was ever made, it is the line itself.
         */
        fun logged(line: String): String = try {
            Providers.diy()?.hiding()?.hide(line) ?: line
        } catch (e: Exception) { "a line that could not be written (${e.javaClass.simpleName})" }

        private val ID = Regex("""(?<![\w.])custom\.([1-9]\d{0,3})(?![\w]|\.\w)""")

        /**
         * The part of a host that is the site's own: `musicablu.example` of `api.musicablu.example`, `x.co.uk` of `www.x.co.uk`, and `one.github.io` whole, by the public
         * list of suffixes. A name that is a suffix itself, or no name, is its own.
         */
        internal fun site(host: String): String = runCatching { HttpUrl.Builder().scheme("https").host(host).build().topPrivateDomain() }.getOrNull() ?: host
    }
}
