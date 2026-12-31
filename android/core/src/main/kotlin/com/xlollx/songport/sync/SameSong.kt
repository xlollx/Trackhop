package com.xlollx.songport.sync

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track

/**
 * Which of several tracks that are the same recording a sync takes: the original album or a deluxe one
 * ([MatchPolicy.edition]), and on YouTube the song or its video ([MatchPolicy.media]).
 *
 * The run decides first, for every song, as if nothing were preferred. Then ([Offers.choose]) a track about to be added,
 * that the rules are sure of, may give its place to another of the tracks the search brought: one for one, so as many
 * songs are added as before, for the same songs of the source. Only one that:
 *  - they are as sure of by themselves (it would not even be asked about), and names the same version: no live, remix or
 *    acoustic take, no clean one for an explicit one;
 *  - has the title, the artists and the length of the one it replaces;
 *  - is not on a compilation or a live album;
 *  - is not in the playlist, under any id, nor any other song's match in this run.
 * With none, what the rules chose stays. A song already in the playlist, matched before or chosen by the user is not looked
 * at here, so no playlist changes its songs because of this.
 */
object SameSong {
    /** What a sync asks for; [edition] and [media] null where anything will do. */
    class Wish(val edition: String?, val media: String?)

    /** What [policy] asks for, where it says nothing [settings]; null when anything will do, as before these choices existed. */
    fun wish(policy: MatchPolicy, settings: Settings): Wish? {
        fun known(own: String?, all: String, words: List<String>) = (own?.takeIf { it in words } ?: all).takeIf { it in words && it != MatchPolicy.ANY }
        val w = Wish(known(policy.edition, settings.edition, MatchPolicy.EDITIONS), known(policy.media, settings.media, MatchPolicy.MEDIA))
        return w.takeIf { it.edition != null || it.media != null }
    }

    /** [offers] of a run whose sync prefers something; null when anything will do. [listed]: whether the target has that id. */
    fun offers(policy: MatchPolicy, settings: Settings, listed: (String) -> Boolean = { false }): Offers? = wish(policy, settings)?.let { Offers(it, listed) }

    /** What the search of one song brought: [best], which the rules took, [seen], all of it, and [media], the videos (or the songs) where those are preferred. */
    class Offer(val source: Track, val best: Matcher.Scored, val seen: List<Track>, val media: List<Track>, val policy: MatchPolicy)

    /** The [Offer]s of a run, by the source's track: searches fill it side by side, [choose] reads it once they have ended. */
    class Offers(val wish: Wish, val listed: (String) -> Boolean) {
        val of = java.util.concurrent.ConcurrentHashMap<String, Offer>()

        /**
         * Changes [links] (source id to target id) and [toAdd] where another edition is preferred, each track for one other, in its
         * place. [settled]: a source track nothing is asked or was chosen about. [free]: a track that may be added for that source
         * track. Answers what each source track is now given.
         */
        fun choose(links: MutableMap<String, String>, toAdd: LinkedHashMap<String, Track>, settled: (Track) -> Boolean, free: (Track, Track) -> Boolean): List<Pair<Track, Track>> {
            val swaps = LinkedHashMap<String, Track>()
            val taken = HashSet<String>()
            val shares = links.entries.groupBy({ it.value }, { it.key })
            for ((id, songs) in shares) {
                val o = of[songs.first()]?.takeIf { it.best.track.id == id && id in toAdd } ?: continue
                // One track for the same song twice in the source: all of them, or none.
                if (songs.any { s -> of[s]?.let { it.best.track.id == id && settled(it.source) } != true }) continue
                val may = { t: Track -> t.id !in toAdd && t.id !in taken && songs.all { free(of.getValue(it).source, t) } }
                val chosen = media(o.source, edition(o.source, o.best, o.seen, wish, o.policy, may), o.media, o.policy, may).track
                if (chosen.id != id) { swaps[id] = chosen; taken += chosen.id }
            }
            if (swaps.isEmpty()) return emptyList()
            val all = toAdd.values.map { swaps[it.id] ?: it }
            toAdd.clear()
            all.forEach { toAdd[it.id] = it }
            return links.entries.mapNotNull { e -> swaps[e.value]?.let { t -> e.setValue(t.id); of.getValue(e.key).source to t } }
        }
    }

    /** An edition with more on it or remastered, as an album's name or a title says it. */
    private val FULLER = Regex("""\b(deluxe|expanded|remaster\w*|anniversary|bonus|legacy|collector'?s?|super|special|complete|reissue|re-issue)\b""", RegexOption.IGNORE_CASE)
    private val REMASTER = Regex("""\bre-?master\w*\b""", RegexOption.IGNORE_CASE)
    /** Names a compilation goes by, beside the ones the matching knows. */
    private val GATHERED = Regex(
        """\b(greatest|hits|best|gold|platinum|essentials?|collections?|collected|anthology|singles|ultimate|definitive|retrospective|compilation|soundtrack|number (ones|1'?s)|now that'?s what|top \d+|playlist|box ?set|mixtape|mixed by|dj mix)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val VARIOUS = setOf("various artists", "various", "va", "varios artistas", "artisti vari", "verschiedene interpreten")

    private enum class Kind { PLAIN, FULLER, GATHERED, OTHER }

    /** An album that gathers songs, by its name or by whose it is. */
    private fun gathered(t: Track) = GATHERED.containsMatchIn(Matcher.stripDiacritics(t.album)) || t.albumArtist.trim().lowercase() in VARIOUS

    private fun kind(t: Track): Kind = when {
        t.album.isBlank() || Matcher.albumIsLive(t.album) || Matcher.normalizeAlbum(t.album).isEmpty() -> Kind.OTHER
        gathered(t) -> Kind.GATHERED
        // "(Acoustic Version)", "(Instrumental)": another recording, whatever its songs are called.
        Matcher.allMarkers(t.album).isNotEmpty() -> Kind.OTHER
        REMASTER.containsMatchIn(t.title) -> Kind.FULLER
        // The album's name as written against the name without its edition.
        Matcher.normalizeAlbum(t.album) == Matcher.normalizeTitle(t.album) && !FULLER.containsMatchIn(Matcher.subtitleOf(t.album)) -> Kind.PLAIN
        FULLER.containsMatchIn(Matcher.subtitleOf(t.album)) -> Kind.FULLER
        else -> Kind.OTHER
    }

    /**
     * [best], or the track of [found] that [wish] would rather have. [free]: whether a track may be added. [found]: what the
     * search brought. [policy] as the search used it.
     */
    fun edition(source: Track, best: Matcher.Scored, found: List<Track>, wish: Wish, policy: MatchPolicy, free: (Track) -> Boolean): Matcher.Scored {
        val wanted = when (wish.edition) { MatchPolicy.ORIGINAL -> Kind.PLAIN; MatchPolicy.DELUXE -> Kind.FULLER; else -> return best }
        val now = best.track
        if (source.kind.isNotEmpty() || best.score < policy.reviewThreshold) return best
        val from = kind(now)
        if (from == wanted || from == Kind.OTHER) return best
        return among(source, best, found, policy, free) { c -> kind(c) == wanted && album(now, from, c) } ?: best
    }

    /**
     * [c]'s album stands for [now]'s: the same one in another edition. For a song on a compilation, the album it came out on, only where
     * the service says enough to know it: the artist's own, not later than the compilation, and not a single named as the song.
     */
    private fun album(now: Track, from: Kind, c: Track): Boolean {
        val name = Matcher.normalizeAlbum(c.album)
        if (from != Kind.GATHERED) return name == Matcher.normalizeAlbum(now.album)
        return c.albumArtist.isNotBlank() && Matcher.artistScore(now.artists, listOf(c.albumArtist)) >= SAME_ARTIST &&
            c.year > 0 && now.year > 0 && c.year <= now.year && name != Matcher.normalizeTitle(c.title)
    }

    /** The same for the song or its video: [of] are the tracks of the kind asked for ([com.xlollx.songport.providers.MusicProvider.ofMedia]). */
    fun media(source: Track, best: Matcher.Scored, of: List<Track>, policy: MatchPolicy, free: (Track) -> Boolean): Matcher.Scored =
        if (of.isEmpty() || of.any { it.id == best.track.id } || best.score < policy.reviewThreshold) best else among(source, best, of, policy, free) { true } ?: best

    private const val SAME_ARTIST = 0.9

    private fun among(source: Track, best: Matcher.Scored, found: List<Track>, policy: MatchPolicy, free: (Track) -> Boolean, fits: (Track) -> Boolean): Matcher.Scored? {
        val now = best.track
        // One bar for all: what the rules say of it by itself, never above what they are sure of.
        return found.asSequence().filter { c ->
            c.id != now.id && c.available != false && free(c) && sameTake(now, c) && !Matcher.albumIsLive(c.album) && !gathered(c) && fits(c)
        }.map { c -> Matcher.verdict(source, c, policy, found).let { Matcher.Scored(c, it.score, it.rule) } }
            .filter { it.score >= policy.reviewThreshold }
            // The surest; between equals the one that came out first, then the service's own order.
            .sortedWith(compareByDescending<Matcher.Scored> { it.score }.thenBy { if (it.track.year > 0) it.track.year else Int.MAX_VALUE }).firstOrNull()
    }

    /** [c] is the recording [now] is: the title but for a remaster's word, the versions it names, the artists, the length, the explicit mark. */
    private fun sameTake(now: Track, c: Track): Boolean {
        fun versions(t: Track) = Matcher.versionMarkers(t.title) - "remaster" + MatchRules.moreMarkers(t.title) + MatchRules.looseMarkers(t.title).filterNot { REMASTER.containsMatchIn(it) }
        val a = Matcher.explicitOf(now); val b = Matcher.explicitOf(c)
        return Matcher.closeLength(now.durationMs, c.durationMs) && (a == null || b == null || a == b) && versions(now) == versions(c) &&
            Matcher.normalizeTitle(now.title) == Matcher.normalizeTitle(c.title) && Matcher.artistScore(now.artists, c.artists) >= SAME_ARTIST
    }
}
