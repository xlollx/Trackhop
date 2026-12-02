package com.xlollx.songport.sync

import java.time.LocalDate

/**
 * "Make playlists from your library" (#92): a filter over the songs of an Apple Music / iTunes library
 * (or a rekordbox collection). Every field that is set must hold (the genres are alternatives: any one
 * of them); a field left empty is not asked. The result is the songs of the file that pass, ready to be
 * saved as a File playlist and used as a source of syncs.
 *
 * Kotlin and java only: the same filter serves the app, Desktop, Docker and the CLI.
 */
data class LibraryFilter(
    /** Any of these genres (compared without case). */
    val genres: Set<String> = emptySet(),
    /** From and to, both included; 0 for open. */
    val yearFrom: Int = 0,
    val yearTo: Int = 0,
    /**
     * At least this many stars (1..5). A song nobody rated counts with the stars iTunes derived from
     * its album ([ItunesLibrary.Info.computedRating], the hollow stars), so an album's stars reach its songs.
     */
    val minStars: Int = 0,
    /** Only the N most played (0: all); songs never played are not among them. */
    val mostPlayed: Int = 0,
    /** Played at least this many times (0: any). */
    val minPlays: Int = 0,
    /** Added in the last N months (0: any time). */
    val addedMonths: Int = 0,
    /** The artist or the composer contains this (without case). */
    val text: String = "",
    val bpmFrom: Int = 0,
    val bpmTo: Int = 0,
) {
    /** True when nothing is asked: every song would pass. */
    val isEmpty: Boolean
        get() = genres.isEmpty() && yearFrom == 0 && yearTo == 0 && minStars == 0 && mostPlayed == 0 && minPlays == 0 &&
            addedMonths == 0 && text.isBlank() && bpmFrom == 0 && bpmTo == 0

    internal fun apply(all: Collection<ItunesLibrary.Info>, today: Int): List<ItunesLibrary.Info> {
        val wanted = genres.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val needle = text.trim().lowercase()
        val since = if (addedMonths > 0) LocalDate.ofEpochDay(today.toLong()).minusMonths(addedMonths.toLong()).toEpochDay() else Long.MIN_VALUE
        val hit = all.filter { i ->
            (wanted.isEmpty() || i.genre.lowercase() in wanted) &&
                (yearFrom == 0 || i.year >= yearFrom) && (yearTo == 0 || (i.year in 1..yearTo)) &&
                (yearFrom == 0 || i.year > 0) &&
                (minStars == 0 || stars(i) >= minStars) &&
                (minPlays == 0 || i.playCount >= minPlays) &&
                (mostPlayed == 0 || i.playCount > 0) &&
                (addedMonths == 0 || (i.addedDay > 0 && i.addedDay >= since)) &&
                (needle.isEmpty() || i.artist.lowercase().contains(needle) || i.composer.lowercase().contains(needle)) &&
                (bpmFrom == 0 || i.bpm >= bpmFrom) && (bpmTo == 0 || (i.bpm in 1..bpmTo)) && (bpmFrom == 0 || i.bpm > 0)
        }
        // Stable sort: songs with the same count stay in the file's order.
        return if (mostPlayed > 0) hit.sortedByDescending { it.playCount }.take(mostPlayed) else hit
    }

    /** A name to propose, from what is asked: "Dance · 1990s · 4★+"; empty for an empty filter. */
    fun suggestedName(): String = buildList {
        if (genres.isNotEmpty()) add(genres.joinToString(" + "))
        if (yearFrom > 0 || yearTo > 0) add(
            when {
                yearFrom > 0 && yearFrom % 10 == 0 && yearTo == yearFrom + 9 -> "${yearFrom}s"
                yearFrom > 0 && yearTo > 0 && yearFrom != yearTo -> "$yearFrom–$yearTo"
                yearFrom > 0 && yearTo > 0 -> "$yearFrom"
                yearFrom > 0 -> "$yearFrom+"
                else -> "–$yearTo"
            },
        )
        if (minStars > 0) add("$minStars★+")
        if (mostPlayed > 0) add("Top $mostPlayed played")
        if (minPlays > 0) add("$minPlays+ plays")
        if (addedMonths > 0) add("added in $addedMonths months")
        if (text.isNotBlank()) add(text.trim())
        if (bpmFrom > 0 || bpmTo > 0) add(if (bpmFrom > 0 && bpmTo > 0) "$bpmFrom–$bpmTo BPM" else if (bpmFrom > 0) "$bpmFrom+ BPM" else "up to $bpmTo BPM")
    }.joinToString(" · ")

    companion object {
        /** The stars a song counts with: its own, else the ones derived from its album. */
        internal fun stars(i: ItunesLibrary.Info): Int = if (i.rating > 0) i.rating else i.computedRating

        fun today(): Int = LocalDate.now().toEpochDay().toInt()

        /** Days since 1970-01-01 of an ISO date or date-time ("2019-03-04T10:11:12Z", "2019-03-04"); 0 when it is not one. */
        fun dayOf(date: String?): Int {
            val d = date?.trim()?.takeIf { it.length >= 10 } ?: return 0
            val y = d.substring(0, 4).toIntOrNull() ?: return 0
            val m = d.substring(5, 7).toIntOrNull() ?: return 0
            val day = d.substring(8, 10).toIntOrNull() ?: return 0
            return runCatching { LocalDate.of(y, m, day).toEpochDay().toInt() }.getOrDefault(0)
        }

        /**
         * A filter from simple text values, as Desktop, Docker, the REST call and the CLI take them:
         * [year] and [bpm] as "1990-1999", "1990" or "1990-" ("-1999"); [genre] separated by commas.
         * Throws [IllegalArgumentException] naming the value that is not understood.
         */
        fun parse(
            genre: String? = null, year: String? = null, rating: String? = null, mostPlayed: String? = null, playedAtLeast: String? = null,
            addedMonths: String? = null, artist: String? = null, bpm: String? = null,
        ): LibraryFilter {
            fun int(name: String, v: String?, max: Int = Int.MAX_VALUE): Int =
                v?.trim()?.takeIf { it.isNotEmpty() }?.let { s -> s.toIntOrNull()?.takeIf { it in 0..max } ?: throw IllegalArgumentException("$name \"$v\" is not a number") } ?: 0
            fun range(name: String, v: String?): Pair<Int, Int> {
                val s = v?.trim()?.replace('–', '-')?.takeIf { it.isNotEmpty() } ?: return 0 to 0
                val parts = s.split('-', limit = 2)
                val a = int(name, parts[0]); val b = if (parts.size > 1) int(name, parts[1]) else a
                if (a > 0 && b > 0 && a > b) throw IllegalArgumentException("$name \"$v\" goes backwards")
                return a to b
            }
            val (yf, yt) = range("year", year)
            val (bf, bt) = range("bpm", bpm)
            return LibraryFilter(
                genres = genre?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty(),
                yearFrom = yf, yearTo = yt,
                minStars = int("rating", rating?.removeSuffix("+")?.removeSuffix("★"), 5),
                mostPlayed = int("mostPlayed", mostPlayed), minPlays = int("playedAtLeast", playedAtLeast),
                addedMonths = int("addedMonths", addedMonths),
                text = artist.orEmpty().trim(),
                bpmFrom = bf, bpmTo = bt,
            )
        }
    }
}
