package com.xlollx.songport.sync

import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.UnplayableEntry

/**
 * The "Unplayable tracks" tool, the part without a service: which candidate replaces a dead entry,
 * and where the replacement goes. Pure Kotlin, covered by tests.
 *
 * A track goes grey on a service when it is pulled from the catalogue, loses its licence in the
 * user's country or falls outside the plan. The same recording is usually still there under another
 * id (another edition, a re-release): the sync's own matching finds it, ISRC first, then title,
 * artist and duration.
 */
object Unplayable {
    /** Why the service refuses the entry, as short codes the UI names; "" when it did not say. */
    const val REASON_MARKET = "market"
    const val REASON_PRODUCT = "product"
    const val REASON_EXPLICIT = "explicit"
    const val REASON_PRIVATE = "private"
    const val REASON_DELETED = "deleted"

    private const val GREY_OUT = "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"

    /** TIDAL says what a track allows (STREAM, DJ, STEM): playable when STREAM is among them; null when it said nothing. */
    fun tidalStreamable(availability: List<String>?): Boolean? = availability?.any { it.equals("STREAM", ignoreCase = true) }

    /**
     * The same from TIDAL's usage rules, what a track allows by the way it is paid for. Only a plain no is a no: a
     * list that is not there says nothing, and a track streamed only once bought may have been bought.
     */
    fun tidalAllowed(subscription: List<String>?, free: List<String>? = null, paid: List<String>? = null): Boolean? = when {
        tidalStreamable(subscription) == true || tidalStreamable(free) == true -> true
        subscription == null || tidalStreamable(paid) == true -> null
        else -> false
    }

    /** YouTube Music greys an entry out through its display policy; no policy means a normal entry. */
    fun ytmAvailable(displayPolicy: String?): Boolean = displayPolicy != GREY_OUT

    /**
     * The candidates that could stand in for [dead], best first: never the dead entry itself, never
     * another entry the service cannot play, and only those the sync would accept as the same
     * recording under [policy]. The threshold is the sync's own acceptance threshold.
     */
    fun ranked(dead: Track, candidates: List<Track>, policy: MatchPolicy = MatchPolicy()): List<Matcher.Scored> =
        candidates.asSequence()
            .filter { it.id != dead.id && it.available != false }
            .distinctBy { it.id }
            .map { Matcher.Scored(it, Matcher.score(dead, it, policy)) }
            .filter { it.score >= policy.acceptThreshold }
            .sortedByDescending { it.score }
            .toList()

    /**
     * What to propose for [entry]: the service's own playable version when it offers one, else the best
     * ranked candidate, or null when nothing convincing came back.
     */
    fun proposal(entry: UnplayableEntry, candidates: List<Track>, policy: MatchPolicy = MatchPolicy()): Matcher.Scored? =
        relinked(entry, policy) ?: ranked(entry.track, candidates, policy).firstOrNull()

    /**
     * The service's own version of [entry], as sure as it matches the old entry: it can be a live version
     * or a remix. With no name left to compare it with, not sure at all.
     */
    fun relinked(entry: UnplayableEntry, policy: MatchPolicy = MatchPolicy()): Matcher.Scored? =
        entry.relinked?.let { Matcher.Scored(it, if (entry.named) Matcher.score(entry.track, it, policy) else 0.0) }

    /** A proposal good enough to apply without a look: at or above the sync's review threshold. */
    fun confident(scored: Matcher.Scored?, policy: MatchPolicy = MatchPolicy()): Boolean =
        scored != null && scored.score >= policy.reviewThreshold

    /**
     * The order a playlist should have once the fixes are applied: [current] (the listing after
     * the replacements were added and the dead entries removed) with each replacement moved to the
     * spot its dead entry had. [gone] are the entries that were only removed: what followed them moved
     * up by one. [stay] are the replaced ones still there, each after its new version: what follows moves
     * down by one. A replacement the listing does not hold is ignored; one already in the right place is
     * not moved.
     */
    fun orderAfter(current: List<Track>, fixes: List<Pair<UnplayableEntry, Track>>, gone: List<UnplayableEntry> = emptyList(), stay: List<UnplayableEntry> = emptyList()): List<Track> =
        place(current, fixes.map { (entry, replacement) ->
            entry.index - gone.count { it.index < entry.index } + stay.count { it.index < entry.index } to replacement.id
        })

    /**
     * [current] with a track of each id at its place ([wanted]: place to id). The tracks just added are
     * the last ones of their id: another copy the playlist had before stays where it is.
     */
    fun place(current: List<Track>, wanted: List<Pair<Int, String>>): List<Track> {
        val out = current.toMutableList()
        val moved = wanted.sortedBy { it.first }.asReversed().mapNotNull { (at, id) ->
            out.indexOfLast { it.id == id }.takeIf { it >= 0 }?.let { at to out.removeAt(it) }
        }
        for ((at, track) in moved.asReversed()) out.add(at.coerceIn(0, out.size), track)
        return out
    }
}
