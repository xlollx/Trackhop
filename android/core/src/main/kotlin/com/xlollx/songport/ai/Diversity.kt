package com.xlollx.songport.ai

import com.xlollx.songport.model.Track

/**
 * The variety rule of every suggestion list (artist mix, AI playlist): at most [MAX_PER_ARTIST] songs
 * of one artist, and never the same artist twice in a row. A list made from only a few artists (the
 * user picked few) takes more songs of each rather than come out shorter than asked. Pure, so it
 * applies to any list before it is finalized.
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
     * [incoming] split in two, in its order: the songs that fit next to [kept] with at most
     * [maxPerArtist] of each artist, and the rest (worth keeping aside, in case too few artists come).
     */
    fun fitting(kept: List<Track>, incoming: List<Track>, maxPerArtist: Int = MAX_PER_ARTIST): Pair<List<Track>, List<Track>> {
        val count = HashMap<String, Int>()
        for (t in kept) artistOf(t)?.let { count.merge(it, 1, Int::plus) }
        return incoming.partition { t -> val a = artistOf(t); a == null || (count.merge(a, 1, Int::plus) ?: 1) <= maxPerArtist }
    }

    /**
     * The most songs one artist may have so that a list of [target] songs can still be filled from
     * artists with [supply] songs each: [floor] (the variety rule) when there are enough artists,
     * otherwise the smallest number that reaches [target], so a list made from few artists is not
     * cut short. When even all of their songs fall short, the largest supply (nothing is left out).
     */
    fun capFor(target: Int, supply: Collection<Int>, floor: Int = MAX_PER_ARTIST): Int {
        val most = supply.maxOrNull() ?: return floor
        var c = floor
        while (c < most && supply.sumOf { minOf(it, c) } < target) c++
        return c
    }

    /**
     * [tracks] in their order, each artist's first songs kept up to the cap and the rest left out; then,
     * where two songs of one artist would be neighbours, a song of another artist comes between them.
     *
     * The cap is [maxPerArtist], raised (see [capFor]) only as far as needed to keep [target] songs when
     * the list holds too few artists; 0 means no size to keep. The order never puts one artist twice
     * in a row while any order can avoid it. When it cannot (the songs left are all of one artist), those
     * songs still go at the end as long as the list is shorter than [target], and are left out after
     * that. With a [target], at most that many songs. Songs without an artist are never grouped.
     */
    fun diversify(tracks: List<Track>, target: Int = 0, maxPerArtist: Int = MAX_PER_ARTIST): List<Track> {
        // Each song's group: its artist, or a group of its own when it has none.
        val keys = tracks.mapIndexed { i, t -> artistOf(t) ?: "\u0000$i" }
        val supply = keys.groupingBy { it }.eachCount()
        val cap = if (target > 0) capFor(target, supply.values, maxPerArtist) else maxPerArtist
        val count = HashMap<String, Int>()
        val left = tracks.indices.filterTo(ArrayList()) { (count.merge(keys[it], 1, Int::plus) ?: 1) <= cap }
        val remaining = left.groupingBy { keys[it] }.eachCountTo(HashMap<String, Int>())
        val out = ArrayList<Track>(left.size)
        var last: String? = null
        while (left.isNotEmpty() && (target <= 0 || out.size < target)) {
            val rest = left.size - 1
            // The two groups with the most songs left: enough to tell whether an order still exists.
            var top: String? = null; var topN = 0; var secondN = 0
            for ((k, n) in remaining) if (n > topN) { secondN = topN; top = k; topN = n } else if (n > secondN) secondN = n
            // After taking a song of [k], the rest can still be ordered: k is not first and has at most
            // every other place, and no other group has more than half of the rest (rounded up).
            fun ordersAfter(k: String): Boolean {
                val mine = remaining.getValue(k) - 1
                val others = if (k == top) secondN else topN
                return mine <= rest / 2 && others <= (rest + 1) / 2
            }
            var i = left.indexOfFirst { keys[it] != last && ordersAfter(keys[it]) }
            if (i < 0) {
                // No order avoids neighbours any more: the biggest group goes first, to keep them as few as possible.
                val biggest = remaining.filterKeys { it != last }.values.maxOrNull()
                i = left.indexOfFirst { keys[it] != last && remaining[keys[it]] == biggest }
            }
            if (i < 0) {
                // Only the last artist's songs are left: kept only while the list is short of its size.
                if (out.size >= target) break
                i = 0
            }
            val pick = left.removeAt(i)
            val k = keys[pick]
            out += tracks[pick]
            if (remaining.merge(k, -1, Int::plus) == 0) remaining.remove(k)
            last = k
        }
        return out
    }
}
