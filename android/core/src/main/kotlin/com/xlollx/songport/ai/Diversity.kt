package com.xlollx.songport.ai

import com.xlollx.songport.model.Track

/**
 * The variety rule of every suggestion list (artist mix, AI playlist): at most [MAX_PER_ARTIST] songs
 * of one artist, and never the same artist twice in a row. Pure, so it applies to any list before
 * it is finalized.
 */
object Diversity {
    const val MAX_PER_ARTIST = 2

    private const val LIKE = "like:"

    /** The reason code for "Because you like [artist]". */
    fun likeReason(artist: String): String = LIKE + artist

    /** The artist of a [likeReason] code; null for any other (or empty) reason. */
    fun likedArtist(reason: String): String? = reason.takeIf { it.startsWith(LIKE) }?.removePrefix(LIKE)?.takeIf { it.isNotBlank() }

    private fun artistOf(t: Track): String? = AiMatch.key(t).substringBefore('|').takeIf { it.isNotEmpty() }

    /**
     * [tracks] in their order, each artist's first [maxPerArtist] songs kept and the rest left out; then,
     * where two songs of one artist would be neighbours, the next song of another artist comes between
     * them. A song that no other artist can separate from its neighbour (the list ends with one artist) is
     * left out rather than break the rule. Songs without an artist are never grouped.
     */
    fun diversify(tracks: List<Track>, maxPerArtist: Int = MAX_PER_ARTIST): List<Track> {
        val count = HashMap<String, Int>()
        val capped = tracks.filter { t -> val a = artistOf(t); a == null || (count.merge(a, 1, Int::plus) ?: 1) <= maxPerArtist }
        val left = ArrayList(capped)
        val out = ArrayList<Track>(capped.size)
        var last: String? = null
        while (left.isNotEmpty()) {
            val i = left.indexOfFirst { val a = artistOf(it); a == null || a != last }
            if (i < 0) break
            val t = left.removeAt(i)
            out += t
            last = artistOf(t)
        }
        return out
    }
}
