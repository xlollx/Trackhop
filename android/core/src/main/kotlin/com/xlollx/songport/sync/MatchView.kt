package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track

/**
 * "See matches" (2.3): one sync's songs, track by track: the source song, the song matched to it on
 * the target (or "not found", "to review"), and how it was matched. Read from what is already kept,
 * so opening it asks no service: the match caches ([SavedMatches]), the choices of the review, the
 * sync's last report, and the songs' names those hold. Pure Kotlin.
 *
 * The caches record that a song was matched, not by which rule; [how] tells it again from the two
 * songs (the same ISRC, the same file path, the same words, how close), and a song the user chose is
 * "manual" whatever the words say.
 */
object MatchView {

    enum class State { MATCHED, TO_REVIEW, NOT_FOUND, IGNORED, NOT_SEARCHED }

    enum class How { MANUAL, ISRC, PATH, EXACT, FUZZY }

    enum class Filter { ALL, NOT_FOUND, TO_REVIEW, LOW }

    /** A match scored under this is "low confidence", even if the run did not ask about it. */
    const val LOW_BELOW = 0.92

    /** At or over this the two songs read the same, whatever else (the length, the album) differs. */
    const val EXACT_FROM = 0.985

    /**
     * One source song. [entry] is what the caches hold for it ([SavedMatches] acts on it: change,
     * forget); one is made up for a song they hold nothing about, so every row can be acted on.
     * [percent] is how close the two songs read (null: not known, or chosen by hand).
     */
    data class Row(
        val source: Track,
        val state: State,
        val target: Track?,
        val how: How?,
        val percent: Int?,
        val entry: SavedMatches.Entry,
        /** Known only because both playlists have it: nothing is remembered of it that could be changed or forgotten. */
        val there: Boolean = false,
    ) {
        val key: String get() = entry.key
        /** The two songs' lengths where both are known and apart by more than one recording's are: said beside the match. */
        val lengths: Pair<Long, Long>? get() {
            val a = source.durationMs; val b = target?.durationMs ?: 0L
            return if (state != State.MATCHED && state != State.TO_REVIEW || a <= 0 || b <= 0 || Matcher.durationFactor(a, b) >= 1.0) null else a to b
        }
        val low: Boolean get() = state == State.TO_REVIEW || (state == State.MATCHED && how == How.FUZZY && (percent ?: 100) < Math.round(LOW_BELOW * 100).toInt())
    }

    /** The syncs' sides as the caches name them. */
    fun sourceFamily(job: SyncJob) = FileStore.family(job.source.provider)
    fun targetFamily(job: SyncJob) = FileStore.family(FileStore.matchTarget(job.target.provider, job.target.playlistId))

    /** The same title (a live or remastered one is another) and the same artists once folded. */
    private fun sameWords(a: Track, b: Track): Boolean =
        a.title.trim().equals(b.title.trim(), ignoreCase = true) &&
            a.artists.map(Matcher::normalizeArtist).toSet() == b.artists.map(Matcher::normalizeArtist).toSet()

    /** How [target] matches [source]: by hand, the ISRC, the file, the words; null when too little is known of the two. */
    fun how(source: Track, target: Track, manual: Boolean, job: SyncJob): Pair<How, Int?>? {
        if (manual) return How.MANUAL to null
        if (source.title.isBlank() || target.title.isBlank()) return null
        // As a run scores on this target, and as the run left it: a length it forgave, with the whole album before it, stays forgiven.
        val policy = if (Wanted.isServer(job.target.provider)) job.policy.copy(fileNames = true) else job.policy
        val s = Matcher.verdict(source, target, policy, listOf(target)).score
        val pct = Math.round(s.coerceIn(0.0, 1.0) * 100).toInt()
        val how = when {
            PathMatch.same(source.path, target.path) -> How.PATH
            source.isrcNorm != null && source.isrcNorm == target.isrcNorm -> How.ISRC
            sameWords(source, target) || s >= EXACT_FROM -> How.EXACT
            else -> How.FUZZY
        }
        return how to pct
    }

    /**
     * The rows of [job]. [names] are the songs known by name ([SavedMatches.names], plus any read
     * since); [members] the source song ids of its playlist in order, where they were read: without
     * them the rows are the songs remembered between the two services plus those the last run
     * reported, which may include songs of another sync between the same two. [there]: songs known to be in both
     * playlists, by their id on the source, and [out]: songs a choice made elsewhere keeps out (a multi sync's, [com.xlollx.songport.shared.MultiMatches]).
     */
    fun rows(d: StoreData, job: SyncJob, names: Map<String, Track>, members: Collection<String>? = null, now: Long = System.currentTimeMillis(), there: Map<String, String> = emptyMap(), out: Set<String> = emptySet()): List<Row> {
        val srcFam = sourceFamily(job)
        val dstFam = targetFamily(job)
        val report = d.reports.firstOrNull { it.id == job.lastReportId && !it.partial }
        val review = report?.reviewTracks?.associateBy { it.source.id }.orEmpty()
        val unmatched = report?.unmatchedTracks?.associateBy { it.id }.orEmpty()
        val entries = SavedMatches.entries(d, now).filter { it.source == srcFam && it.target == dstFam }.associateBy { it.sourceId }
        val ids = LinkedHashSet<String>()
        if (members != null) { ids += members; ids += review.keys; ids += unmatched.keys } else { ids += entries.keys; ids += review.keys; ids += unmatched.keys }
        val rows = ids.map { id ->
            val e = entries[id] ?: SavedMatches.Entry(srcFam, id, dstFam, SavedMatches.Kind.NOT_FOUND, null, 0, emptySet())
            val src = names[SavedMatches.nameKey(srcFam, id)] ?: review[id]?.source ?: unmatched[id] ?: Track(id = id, title = "")
            fun named(tid: String) = names[SavedMatches.nameKey(dstFam, tid)] ?: Track(id = tid, title = "")
            val made = entries[id]
            when {
                made?.kind == SavedMatches.Kind.IGNORED -> Row(src, State.IGNORED, null, null, null, e)
                made?.chosenId != null -> {
                    val tgt = if (made.parts.isNotEmpty()) SavedMatches.chosen(made, names) ?: named(made.chosenId) else named(made.chosenId).let { if (it.title.isBlank()) review[id]?.chosen?.takeIf { c -> c.id == it.id } ?: it else it }
                    val manual = made.kind == SavedMatches.Kind.CHOSEN
                    val h = how(src, tgt, manual, job)
                    // A match the run asked about and nobody settled yet.
                    val asked = !manual && id in review
                    val pct = h?.second ?: review[id]?.takeIf { asked }?.score?.let { Math.round(it.coerceIn(0.0, 1.0) * 100).toInt() }
                    Row(src, if (asked) State.TO_REVIEW else State.MATCHED, tgt, h?.first ?: if (manual) How.MANUAL else null, pct, e)
                }
                id in out -> Row(src, State.IGNORED, null, null, null, e)
                id in there && id !in unmatched -> named(there.getValue(id)).let { tgt -> how(src, tgt, false, job).let { h -> Row(src, State.MATCHED, tgt, h?.first, h?.second, e, there = true) } }
                id in unmatched || made?.kind == SavedMatches.Kind.NOT_FOUND -> Row(src, State.NOT_FOUND, null, null, null, e)
                else -> Row(src, State.NOT_SEARCHED, null, null, null, e)
            }
        }
        // What needs a look first; the playlist's own order within each group.
        return rows.sortedBy { when (it.state) { State.NOT_FOUND -> 0; State.TO_REVIEW -> 1; else -> 2 } }
    }

    /** A song chosen for [sourceId] settles what the run asked about it: it leaves the last report's songs to review. */
    fun clearReview(store: FileStore, job: SyncJob, sourceId: String) = store.update { d ->
        d.copy(reports = d.reports.map { r -> if (r.id == job.lastReportId && r.reviewTracks.any { it.source.id == sourceId }) r.copy(reviewTracks = r.reviewTracks.filter { it.source.id != sourceId }) else r })
    }

    fun matches(r: Row, f: Filter): Boolean = when (f) {
        Filter.ALL -> true
        Filter.NOT_FOUND -> r.state == State.NOT_FOUND
        Filter.TO_REVIEW -> r.state == State.TO_REVIEW
        Filter.LOW -> r.low
    }

    fun count(rows: List<Row>, f: Filter) = rows.count { matches(it, f) }

    /** [rows] under [filter] and a typed search over both songs' titles, artists and albums ([SongSearch]), or a song's id. */
    fun select(rows: List<Row>, filter: Filter, query: String = ""): List<Row> {
        val kept = rows.filter { matches(it, filter) }
        if (SongSearch.words(query).isEmpty()) return kept
        val found = SongSearch.find(kept.map { r -> SongSearch.text(r.source) + r.target?.let(SongSearch::text).orEmpty() }, query).toHashSet()
        return kept.filterIndexed { i, r -> i in found || r.source.id.equals(query.trim(), ignoreCase = true) }
    }
}
