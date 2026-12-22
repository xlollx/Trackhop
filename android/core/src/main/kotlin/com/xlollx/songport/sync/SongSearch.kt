package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * The search over a list of songs already read (a playlist's songs, a sync's matches): every word
 * typed must be in the song's title, artists or album, in any order and across them ("arctic
 * wanna"). Case, accents and punctuation don't count.
 *
 * When no song has the words as typed at the start of a word, a word with one letter wrong, missing,
 * extra or swapped finds its songs too ("artic" finds Arctic Monkeys, and not only "Particles").
 * Only then: the songs shown can be selected and removed all together, so a search that found what
 * it was asked for never brings in others.
 */
object SongSearch {
    /** Shorter words are looked for as typed only: with one letter changed they would be any word. */
    private const val NEAR_LENGTH = 5

    /** The words of the songs still in use somewhere: a long list is searched again at every letter typed. */
    private val texts = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Track, String>())

    /**
     * A song's words, ready to be searched, built once for each song. Building them takes a while for
     * thousands of songs (seconds on a phone): a page calls it ahead for its list, off the main thread.
     */
    fun text(t: Track): String = texts[t] ?: text(t.title, t.artists, t.album).also { texts[t] = it }

    fun text(title: String, artists: List<String>, album: String = ""): String {
        val parts = listOf(title) + artists + album
        // As written (a title's "- Live" is searched too) and as the matcher compares it ("dont" for "don't").
        return " " + (parts.map(::plain) + Matcher.normalizeTitle(title) + artists.map(Matcher::normalizeArtist) + Matcher.normalizeTitle(album))
            .filter { it.isNotEmpty() }.distinct().joinToString(" ")
    }

    private fun plain(s: String) = Labels.fold(s).replace(PUNCTUATION, " ").replace(SPACES, " ").trim()

    /** The words of [query]; empty when there is nothing to look for. */
    fun words(query: String): List<String> = plain(query.replace(APOSTROPHES, "")).split(' ').filter { it.isNotEmpty() }

    /** The positions in [texts] (see [text]) of the songs [query] finds, in their order; all of them for a blank query. */
    fun find(texts: List<String>, query: String): List<Int> {
        val words = words(query)
        if (words.isEmpty()) return texts.indices.toList()
        val asTyped = texts.indices.filter { i -> words.all { it in texts[i] } }
        if (asTyped.any { i -> words.all { " $it" in texts[i] } } || words.none { it.length >= NEAR_LENGTH }) return asTyped
        val found = asTyped.toHashSet()
        // A long list repeats its words: each is compared once.
        val known = words.map { HashMap<String, Boolean>() }
        return texts.indices.filter { i ->
            i in found || words.withIndex().all { (n, w) ->
                w in texts[i] || w.length >= NEAR_LENGTH && texts[i].split(' ').any { t -> known[n].getOrPut(t) { near(w, t) } }
            }
        }
    }

    /** [typed] is [word], or its beginning, but for one letter; the first letter is taken as right. */
    internal fun near(typed: String, word: String): Boolean {
        if (word.isEmpty() || typed[0] != word[0] || word.length < typed.length - 1) return false
        return (typed.length - 1..typed.length + 1).any { n -> n <= word.length && oneApart(typed, word.substring(0, n)) }
    }

    /** At most one letter changed, added, left out, or two neighbours swapped. */
    private fun oneApart(a: String, b: String): Boolean {
        val i = a.zip(b).indexOfFirst { (x, y) -> x != y }.let { if (it < 0) minOf(a.length, b.length) else it }
        return when (a.length - b.length) {
            0 -> i == a.length || a.substring(i + 1) == b.substring(i + 1) ||
                (i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2))
            1 -> a.substring(i + 1) == b.substring(i)
            -1 -> a.substring(i) == b.substring(i + 1)
            else -> false
        }
    }

    private val APOSTROPHES = Regex("['’‘ʼ`´]")
    private val PUNCTUATION = Regex("[^\\p{L}\\p{N}\\p{M}$]+")
    private val SPACES = Regex("\\s+")
}
