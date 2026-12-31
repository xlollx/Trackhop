package com.xlollx.songport.sync

/**
 * What is typed over a list of playlists: words of the name ([SearchText]), and "owner:me" for the user's own ones only
 * ("owner:others" for those they follow), alone or next to the words. The server's pages read it in the browser the same
 * way (MenuFind).
 */
object PlaylistSearch {
    /** The words are the same in every language, as in the search of the services that have it. */
    const val MINE = "owner:me"
    const val OTHERS = "owner:others"
    internal val OWNER = Regex("(^|\\s)owner:\\s*(me|others)(?=\\s|$)", RegexOption.IGNORE_CASE)

    /** The [words] typed, and whose playlists were asked for: the user's own (true), the others (false), all (null). */
    data class Asked(val words: String, val mine: Boolean?)

    fun read(typed: String): Asked {
        val m = OWNER.find(typed) ?: return Asked(typed.trim(), null)
        return Asked(typed.removeRange(m.range).trim(), m.groupValues[2].equals("me", ignoreCase = true))
    }

    /** The [items] [typed] asks for, in their order; [mine] says whose one is. */
    fun <T> filter(items: List<T>, typed: String, mine: (T) -> Boolean, text: (T) -> String): List<T> {
        val asked = read(typed)
        return SearchText.filter(if (asked.mine == null) items else items.filter { mine(it) == asked.mine }, asked.words, text)
    }
}
