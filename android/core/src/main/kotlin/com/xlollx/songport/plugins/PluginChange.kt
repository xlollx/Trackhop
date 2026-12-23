package com.xlollx.songport.plugins

/**
 * One thing an update changes of what the user agreed to ([of]): shown, old and new, before the update can
 * be accepted. An update with none of these is applied by itself.
 */
data class PluginChange(val what: What, val from: String, val to: String) {
    enum class What(val key: String) {
        /** Where its calls go. */
        ADDRESS("address"),
        /** Whether it needs a key, and the header the key goes in ("" for no key). */
        KEY("key"),
        /** Links it would be sent and was not before ([to]; nothing in [from]). */
        LINKS("links"),
        /** Official until now, no longer. */
        UNOFFICIAL("unofficial"),
    }

    companion object {
        /** What moving [p] to [next] changes of what the user agreed to. */
        fun of(p: InstalledPlugin, next: PluginManifest): List<PluginChange> {
            val now = p.parsed ?: return listOf(PluginChange(What.ADDRESS, p.base, next.web.base.orEmpty()))
            val base = PluginStore.baseAfter(p, next)
            return listOfNotNull(
                PluginChange(What.ADDRESS, p.base, base).takeIf { base != p.base },
                PluginChange(What.KEY, header(now.auth), header(next.auth)).takeIf { it.from != it.to },
                // Links it did not read before would be sent to it: the user said yes to the ones shown.
                (next.urlPatterns - now.urlPatterns.toSet()).takeIf { it.isNotEmpty() && Capability.LINKS.key in p.granted }
                    ?.let { PluginChange(What.LINKS, "", it.joinToString(", ")) },
                PluginChange(What.UNOFFICIAL, "", "").takeIf { now.official && !next.official },
            )
        }

        private fun header(a: PluginAuth): String = when (a) {
            PluginAuth.None -> ""
            is PluginAuth.Key -> a.header + (a.scheme?.let { " $it" } ?: "")
        }
    }
}
