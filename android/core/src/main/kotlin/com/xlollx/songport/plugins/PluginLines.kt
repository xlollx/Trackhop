package com.xlollx.songport.plugins

import com.xlollx.songport.providers.Providers

/**
 * What the head of a report says of the plugins here, a line each. One that Trackhop publishes, or its list
 * has, is named by its id with its version; one the person made or added by its address is "a plugin of the
 * user", with its kind and the version of the contract it follows: never its name, id or address.
 */
object PluginLines {
    /** A plugin app as the platform found it. [api] is the level it answered with, null when it did not; [expected] the one this Trackhop has methods for. */
    class App(val id: String, val version: String, val code: Long, val api: Int?, val expected: Int)

    /** [named]: by its id. A text the store builds send says "add-on" in its place. */
    fun app(a: App, named: Boolean = true): String =
        (if (named) "${a.version} (${a.code}), ${a.id}, " else "add-on ${a.version} (${a.code}), ") + when {
            a.api == null -> "does not answer"
            a.api < a.expected -> "API ${a.api}, OLDER than this Trackhop expects (${a.expected}), answers"
            else -> "API ${a.api}, answers"
        }

    /** The web plugins and those built in; none while they are switched off. [reports]: whether the reports' database is open. */
    fun installed(reports: () -> Boolean): List<String> {
        val here = Providers.plugins() ?: return emptyList()
        return runCatching { here.all() }.getOrDefault(emptyList()).map { p ->
            val m = p.parsed
            val builtIn = p.id in BuiltInPlugins.all
            val who = if (PluginStore.published(p)) "${p.id} ${m?.version}" else "a plugin of the user"
            val state = listOfNotNull(
                if (builtIn) "built in" else "web",
                "API ${PluginManifests.FORMAT}",
                when { p.unconfirmed -> "waits for the plugin list"; p.delisted -> "taken out of the list"; !p.enabled -> "off"; else -> "on" },
                if (builtIn) (if (reports()) "reports open" else "reports closed") else when (here.answered(p.id)) { true -> "answers"; false -> "its last call failed"; null -> "not asked since the start" },
                "its key is missing".takeIf { here.keyMissing(p) },
                "an update waits".takeIf { p.pending != null },
                here.needsNewer(p)?.let { "NEEDS Trackhop $it" },
            )
            "$who: ${state.joinToString(", ")}"
        }
    }
}
