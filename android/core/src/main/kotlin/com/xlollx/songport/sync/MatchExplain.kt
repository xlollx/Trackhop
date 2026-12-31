package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import kotlin.math.abs

/**
 * "Why wasn't this matched?" (2.2): a candidate's score as the matcher gives it ([Matcher.verdict], the
 * one that decides), and beside it the parts that make it up, each read with the matcher's own
 * public measures: how alike the titles and the artists are, and the factors for the length, the
 * version (live, remix…) and the album. Nothing here decides anything; it only tells.
 */
object MatchExplain {
    /** Something about a candidate that pulled its score down, or settled it. */
    enum class Reason {
        SAME_ISRC, SAME_RECORDING, OTHER_TITLE, OTHER_ARTIST, LENGTH, VERSION, ALBUM,
        /** The candidate is the plain song where a version of it was wanted. */
        PLAIN_SONG,
        /** A number only one title has: another piece. */
        OTHER_PIECE,
        /** Other words only one title has. */
        MORE_WORDS,
        /** One word of the title is another word. */
        ONE_WORD,
        /** The playlist holds it already, for another song. */
        HELD,
        /** Taken although the length, or the artist's name, differs: the rest agrees. */
        LENGTH_FORGIVEN, ARTIST_FORGIVEN,
        /** Taken although a word of the title differs: artist, album, length and the place on the album agree. */
        WORD_FORGIVEN,
    }

    /** A [reason] with the words it is told by, as the songs write them ("Extended Version", an artist's name), or "". */
    data class Note(val reason: Reason, val words: String = "")

    /**
     * [title] and [artist] are similarities (0 to 1); [length], [version] and [album] are factors the
     * score is multiplied by (1 = no effect). [lengthDiffMs]: the candidate's length minus the
     * source's, 0 where either is unknown. [score] is the matcher's; [matched] whether it reaches [threshold].
     */
    data class Explained(
        val track: Track,
        val score: Double,
        val threshold: Double,
        val title: Double,
        val artist: Double?,
        val length: Double,
        val lengthDiffMs: Long,
        val version: Double,
        val album: Double,
        val notes: List<Note>,
        /** The same title by the same artist, in this version or another. */
        val sameSong: Boolean = false,
    ) {
        val matched: Boolean get() = score >= threshold
        /** The [notes]' reasons, with the wider one ahead of a narrower ([Reason.VERSION], [Reason.OTHER_TITLE]) for who reads only those. */
        val reasons: List<Reason> get() = notes.flatMap {
            when {
                it.reason == Reason.PLAIN_SONG -> listOf(Reason.VERSION, it.reason)
                it.reason == Reason.ONE_WORD && title < 0.8 -> listOf(Reason.OTHER_TITLE, it.reason)
                else -> listOf(it.reason)
            }
        }
        /** It may be shown as the likeliest: not another version, not another act or piece, not a track the playlist holds for another song. */
        val likely: Boolean get() = notes.none { it.reason in NEVER_LIKELY }
        /** The reasons worth a line under a search result: none for a song with another title, which says it by itself. */
        val label: List<Note> get() = notes.filter { it.reason == Reason.HELD || (notes.none { n -> n.reason == Reason.OTHER_TITLE } && it.reason in LABELS) }
    }

    private val NEVER_LIKELY = setOf(Reason.VERSION, Reason.PLAIN_SONG, Reason.OTHER_PIECE, Reason.OTHER_ARTIST, Reason.HELD)
    private val LABELS = NEVER_LIKELY + setOf(Reason.LENGTH, Reason.ONE_WORD, Reason.MORE_WORDS)

    /** [among]: every candidate the search brought ([Matcher.verdict]); null where only this one is known. */
    fun explain(src: Track, cand: Track, policy: MatchPolicy = MatchPolicy(), among: List<Track>? = null): Explained {
        val verdict = Matcher.verdict(src, cand, policy, among)
        val title = Matcher.titleSimilarity(src.title, cand.title)
        val artist = if (src.artists.isEmpty() || cand.artists.isEmpty()) null else Matcher.artistScore(src.artists, cand.artists)
        val length = Matcher.durationFactor(src.durationMs, cand.durationMs)
        val diff = if (src.durationMs > 0 && cand.durationMs > 0) cand.durationMs - src.durationMs else 0L
        val version = Matcher.versionFactor(MatchRules.proper(src), MatchRules.proper(cand))
        val album = Matcher.albumFactor(src.album, cand.album, policy) * Matcher.liveAlbumFactor(src.album, cand.album, policy)
        val sameSong = MatchRules.sameSongOtherVersion(src, cand)
        val notes = buildList {
            val sameIsrc = src.isrcNorm != null && src.isrcNorm == cand.isrcNorm
            if (sameIsrc) add(Note(Reason.SAME_ISRC))
            if (src.mbids.isNotEmpty() && cand.mbids.any { it in src.mbids }) add(Note(Reason.SAME_RECORDING))
            if (!sameIsrc) {
                versionNote(src, cand)?.let(::add)
                val apart = if (version < 1.0) null else MatchRules.difference(src, cand, policy)
                val word = MatchRules.oneWordApart(src.title, cand.title)
                val own = if (word == null && verdict.rule == MatchRules.Rule.OTHER_WORD) MatchRules.wordsOfTheirOwn(Matcher.normalizeTitle(src.title), Matcher.normalizeTitle(cand.title)) else null
                when {
                    apart?.first == MatchRules.Rule.OTHER_PIECE -> add(Note(Reason.OTHER_PIECE, apart.second.joinToString(" ")))
                    apart?.first == MatchRules.Rule.MORE_WORDS -> add(Note(Reason.MORE_WORDS, MatchRules.versionWords(cand.title).ifEmpty { MatchRules.versionWords(src.title) }.ifEmpty { apart.second.joinToString(" ") }))
                    word != null -> add(Note(Reason.ONE_WORD, "${word.first} / ${word.second}"))
                    own != null -> add(Note(if (own.first.size + own.second.size == 2) Reason.ONE_WORD else Reason.MORE_WORDS, own.toList().joinToString(" / ") { it.joinToString(" ") }))
                    title < 0.8 && !sameSong -> add(Note(Reason.OTHER_TITLE))
                }
                val forgiven = verdict.rule == MatchRules.Rule.ARTIST_FORGIVEN
                if (artist != null && artist < 0.7 && !forgiven) add(Note(Reason.OTHER_ARTIST, cand.artistLine))
                if (length < 1.0 && diff != 0L) add(Note(Reason.LENGTH, signedLength(diff)))
                if (album < 1.0) add(Note(Reason.ALBUM))
                if (forgiven) add(Note(Reason.ARTIST_FORGIVEN, cand.artistLine))
                if (verdict.rule == MatchRules.Rule.LENGTH_FORGIVEN) add(Note(Reason.LENGTH_FORGIVEN))
                if (verdict.rule == MatchRules.Rule.WORD_FORGIVEN) add(Note(Reason.WORD_FORGIVEN))
            }
        }
        return Explained(cand, verdict.score, policy.acceptThreshold, title, artist, length, diff, version, album, notes, sameSong)
    }

    /** The version one side names and the other does not: the candidate's own comes first. */
    private fun versionNote(src: Track, cand: Track): Note? {
        val mine = MatchRules.proper(src); val theirs = MatchRules.proper(cand)
        val a = Matcher.allMarkers(mine); val b = Matcher.allMarkers(theirs)
        return when {
            a == b -> null
            (b - a).isNotEmpty() -> Note(Reason.VERSION, MatchRules.versionWords(theirs).ifEmpty { (b - a).joinToString(" ") })
            else -> Note(Reason.PLAIN_SONG, MatchRules.versionWords(mine).ifEmpty { (a - b).joinToString(" ") })
        }
    }

    /** Each of [candidates] explained, the best first, at most [limit]. [among]: all the search brought, when [candidates] leaves some out. */
    fun explainAll(src: Track, candidates: List<Track>, policy: MatchPolicy = MatchPolicy(), limit: Int = 5, among: List<Track> = candidates): List<Explained> =
        candidates.distinctBy { it.id }.map { explain(src, it, policy, among) }.sortedByDescending { it.score }.take(limit)

    /** The songs a search by hand brought, explained as it scored them (all it saw, not only what it lists), the best first. */
    fun explained(found: TargetSearch, src: Track, policy: MatchPolicy = MatchPolicy(), limit: Int = 5): List<Explained> =
        found.hits.distinctBy { it.track.id }.map { it.why ?: explain(src, it.track, policy) }.sortedByDescending { it.score }.take(limit)

    /**
     * Why [review] is to check. A pair the matcher finds sure by its names is in the review for one reason:
     * another song of the playlist holds that track, named where the store [d] knows it.
     */
    fun ofReview(d: StoreData, job: SyncJob, review: MatchReview, policy: MatchPolicy): List<Note> = ArtistPairs.with(d.settings) { reviewed(d, job, review, policy) }

    private fun reviewed(d: StoreData, job: SyncJob, review: MatchReview, policy: MatchPolicy): List<Note> {
        val e = explain(review.source, review.chosen, policy)
        val others = if (review.chosen.id.isBlank()) emptyMap() else HeldSongs.others(d, job, setOf(review.chosen.id), review.source)
        val held = if (others.isEmpty()) null else HeldSongs.note(others.values.first(), review.chosen, e.score, policy, unnamed = e.score >= policy.reviewThreshold)
        val notes = listOfNotNull(held) + e.notes.filter { it.reason != Reason.ALBUM }
        return notes.ifEmpty { e.notes }
    }

    private val MAYBE_TWO = setOf(Reason.VERSION, Reason.PLAIN_SONG, Reason.OTHER_PIECE, Reason.MORE_WORDS, Reason.ONE_WORD, Reason.OTHER_ARTIST)

    /** From this many on, the matches that may be two songs are one line of the review, kept with one tap. */
    const val GATHER_FROM = 5

    /** A match to check whose two songs may be two ([notes]: why it is to check): the review offers to say so. */
    fun maybeTwo(notes: List<Note>): Boolean = notes.any { it.reason in MAYBE_TWO } && notes.none { it.reason == Reason.HELD }

    /** Of the matches to check, each with why ([rows]), the ones that go in one line; none when they are few. */
    fun <T> gathered(rows: Map<T, List<Note>>): Set<T> = rows.filterValues(::maybeTwo).keys.takeIf { it.size >= GATHER_FROM }.orEmpty()

    /** "+0:50" / "-1:05": a length difference as people read it. */
    fun signedLength(ms: Long): String {
        val s = abs(ms) / 1000
        return (if (ms < 0) "-" else "+") + "%d:%02d".format(s / 60, s % 60)
    }

    /** The app's own text for a reason: its name among the strings, and what goes into it. */
    fun text(note: Note): Pair<String, List<String>> {
        val named = note.words.isNotEmpty()
        return when (note.reason) {
            Reason.SAME_ISRC -> "why_reason_same_isrc"
            Reason.SAME_RECORDING -> "why_reason_same_recording"
            Reason.OTHER_TITLE -> "why_reason_other_title"
            Reason.OTHER_ARTIST -> if (named) "why_reason_artist_named" else "why_reason_other_artist"
            Reason.LENGTH -> "why_reason_length"
            Reason.VERSION -> if (named) "why_reason_version_named" else "why_reason_version"
            Reason.ALBUM -> "why_reason_album"
            Reason.PLAIN_SONG -> "why_reason_plain_song"
            Reason.OTHER_PIECE -> "why_reason_other_piece"
            Reason.MORE_WORDS -> "why_reason_more_words"
            Reason.ONE_WORD -> "why_reason_one_word"
            Reason.HELD -> if (named) "why_reason_held_for" else "why_reason_held"
            Reason.LENGTH_FORGIVEN -> "why_reason_length_forgiven"
            Reason.ARTIST_FORGIVEN -> "why_reason_artist_forgiven"
            Reason.WORD_FORGIVEN -> "why_reason_word_forgiven"
        } to listOf(note.words).filter { named && note.reason != Reason.ARTIST_FORGIVEN }
    }

    /** One line in English for the reasons (the CLI and the log; the app and the pages say them with [text]). */
    fun reasonsLine(e: Explained): String = reasonsLine(e.notes)

    fun reasonsLine(notes: List<Note>): String = notes.joinToString(" · ") { n ->
        when (n.reason) {
            Reason.SAME_ISRC -> "same ISRC"
            Reason.SAME_RECORDING -> "same MusicBrainz recording"
            Reason.OTHER_TITLE -> "another title"
            Reason.OTHER_ARTIST -> "another artist: ${n.words}"
            Reason.LENGTH -> "length ${n.words}"
            Reason.VERSION -> "another version: ${n.words}"
            Reason.ALBUM -> "another album"
            Reason.PLAIN_SONG -> "the plain song, not: ${n.words}"
            Reason.OTHER_PIECE -> "a number only one title has: ${n.words}"
            Reason.MORE_WORDS -> "words only one title has: ${n.words}"
            Reason.ONE_WORD -> "one word of the title differs: ${n.words}"
            Reason.HELD -> if (n.words.isEmpty()) "already in this playlist for another song" else "already in this playlist for: ${n.words}"
            Reason.LENGTH_FORGIVEN -> "taken all the same: title, artist and album agree"
            Reason.ARTIST_FORGIVEN -> "artist written another way, the rest agrees"
            Reason.WORD_FORGIVEN -> "taken all the same: artist, album, length and track number agree"
        }
    }
}
