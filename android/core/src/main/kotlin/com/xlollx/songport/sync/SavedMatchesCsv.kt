package com.xlollx.songport.sync

import com.xlollx.songport.model.Track

/**
 * Saved matches as a CSV file, any list of them (all, chosen by you, not found, ignored), written row
 * by row to whatever [Appendable] it is given: a list of twenty thousand never becomes one string.
 * The songs' names are those the app reads (reports, choices, playlists); a song with no name keeps
 * its id, which and the service are always there. A song that is several tracks on the target
 * ([SongParts]) has a row for each, and the file one more column, "part", saying which ("1/2"); a list without such a song has not.
 */
object SavedMatchesCsv {
    val HEADER = listOf(
        "kind", "source_service", "source_id", "source_title", "source_artist",
        "target_service", "target_id", "target_title", "target_artist", "decided_at",
    )
    const val PART = "part"

    /** How the rows of [kind] are named in the file. */
    fun kindName(kind: SavedMatches.Kind): String = when (kind) {
        SavedMatches.Kind.CHOSEN -> "chosen"; SavedMatches.Kind.AUTO -> "automatic"
        SavedMatches.Kind.NOT_FOUND -> "not_found"; SavedMatches.Kind.IGNORED -> "ignored"
    }

    /** The rows the Saved list shows for these filters: one target service, one kind, the words searched for (all optional). */
    fun select(entries: List<SavedMatches.Entry>, names: Map<String, Track>, kind: SavedMatches.Kind? = null, to: String? = null, query: String = ""): List<SavedMatches.Entry> =
        entries.filter { (to == null || it.targetService == to) && (kind == null || it.kind == kind) && SavedMatches.matches(it, names, query) }

    /** A kind as asked for by a word: all (or none given) is null; chosen, automatic, not_found or ignored; anything else is refused. */
    fun kindOf(word: String?): SavedMatches.Kind? {
        val w = word?.trim()?.lowercase()?.replace('-', '_').orEmpty()
        if (w.isEmpty() || w == "all") return null
        return SavedMatches.Kind.entries.firstOrNull { kindName(it) == w || it.name.lowercase() == w }
            ?: throw IllegalArgumentException("kind is all, chosen, automatic, not_found or ignored.")
    }

    private fun cell(v: String): String = CsvCodec.quote(v)

    /**
     * Writes the header and a row for each of [entries]; [service] names a family (for a multi-sync, the
     * group: it gets the song's key too). [progress] is told the rows done now and then; [cancelled]
     * is asked before each row and stops the writing with a [kotlinx.coroutines.CancellationException].
     * Returns how many matches were written.
     */
    fun write(
        out: Appendable, entries: Iterable<SavedMatches.Entry>, names: Map<String, Track>, service: (family: String, songKey: String?) -> String,
        cancelled: () -> Boolean = { false }, progress: (Int) -> Unit = {},
    ): Int {
        val several = entries.any { it.parts.size > 1 }
        out.append((if (several) HEADER + PART else HEADER).joinToString(",")).append("\r\n")
        var n = 0
        for (e in entries) {
            if (cancelled()) throw kotlinx.coroutines.CancellationException("Export cancelled")
            val src = names[SavedMatches.nameKey(e.source, e.sourceId)]
            val at = if (e.at > 0) java.time.Instant.ofEpochMilli(e.at).toString() else ""
            val parts = e.parts.ifEmpty { listOf(null) }
            for ((i, p) in parts.withIndex()) {
                val id = if (p == null) e.chosenId else p.id
                val dst = id?.let { names[SavedMatches.nameKey(e.target, it)] } ?: p?.track()
                out.append(listOfNotNull(
                    kindName(e.kind), service(e.source, e.sourceId), e.sourceId, src?.title.orEmpty(), src?.artistLine.orEmpty(),
                    service(e.target, null), id.orEmpty(), dst?.title.orEmpty(), dst?.artistLine.orEmpty(), at, if (!several) null else if (p == null) "" else "${i + 1}/${parts.size}",
                ).joinToString(",") { cell(it) }).append("\r\n")
            }
            if (++n % 500 == 0) progress(n)
        }
        progress(n)
        return n
    }
}
