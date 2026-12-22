package com.xlollx.songport.server

/**
 * The app's texts for the pages and messages that have no [ServerEnv] at hand (the Lidarr send's result
 * lines, the updater's answers): the language the server was started with, and English underneath
 * for whatever a translation (or a [Strings] made without texts, as in the tests) lacks.
 */
internal object Texts {
    /** The server's own texts: set when a [ServerEnv] is made (one language for the whole server). */
    @Volatile
    var source: Strings = Strings(emptyMap())

    fun t(name: String, vararg args: Any): String =
        (if (source.has(name)) source else Strings.english).text(name, *args)

    /** The plural form of [name] for [count]; [args] are the format's arguments (the count itself is not added). */
    fun plural(name: String, count: Int, vararg args: Any): String =
        (if (source.hasPlural(name)) source else Strings.english).plural(name, count, *args)
}
