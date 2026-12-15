package com.xlollx.songport.plugins

/**
 * Versions as plugins state them: `MAJOR.MINOR.PATCH`, digits only, no leading zeros (semantic
 * versioning without pre-release or build parts, which a manifest never needs). The app compares
 * its own version (Android's versionName, the server's server/VERSION) against a manifest's
 * `minAppVersion` with [appVersion], which also reads the suffixes a build carries ("2.3.15-preview").
 */
object PluginVersions {
    private val strict = Regex("""(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})""")

    /** A version as three numbers; compared field by field. */
    data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int =
            compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

        override fun toString(): String = "$major.$minor.$patch"
    }

    /** [text] as a manifest must write it, or null. */
    fun parse(text: String?): Version? {
        val m = strict.matchEntire(text ?: return null) ?: return null
        return Version(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }

    /**
     * The running app's own version, lenient: "2.3.15", "2.3.15-preview", "2.4" (2.4.0). Null for a
     * version that is not numbered ("dev", a build outside the release process): such a build counts
     * as new enough for every plugin ([satisfies]).
     */
    fun appVersion(text: String?): Version? {
        val core = text?.trim()?.substringBefore('-')?.substringBefore('+')?.substringBefore(' ') ?: return null
        val parts = core.split('.')
        if (parts.isEmpty() || parts.size > 3 || parts.any { p -> p.isEmpty() || p.length > 9 || !p.all { it.isDigit() } }) return null
        val n = parts.map { it.toInt() } + List(3 - parts.size) { 0 }
        return Version(n[0], n[1], n[2])
    }

    /** Whether an app at [app] (see [appVersion]) is at least [min]. */
    fun satisfies(app: String?, min: Version): Boolean = appVersion(app)?.let { it >= min } ?: true
}
