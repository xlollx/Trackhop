package com.xlollx.songport.sync.matchbench

import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PartsOffers
import com.xlollx.songport.data.Settings
import com.xlollx.songport.sync.SplitSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SplitSong] counted over every saved case: the gold set as it is, and each of its songs made one of a pair "A / B" with a
 * library that holds the two tracks, then the same library wrong in one thing. A proposal is right when its tracks are the
 * very two, in order; any other is wrong, and one wrong is one too many.
 */
class SplitMeasureTest {
    private val gold = MatchBench.loadGold()
    private val songs = gold.flatMap { listOf(it.source) + it.candidates }.filter { it.durationMs > 60_000 && it.artists.isNotEmpty() && it.title.isNotBlank() && " / " !in it.title }.distinctBy { it.title.lowercase() to it.artists }

    @Test fun theGoldSetAsItIs() {
        val all = gold.flatMap { listOf(it.source) + it.candidates }
        val proposed = gold.filter { e -> SplitSong.of(e.source, e.candidates) != null || SplitSong.of(e.source, all) != null }
        println("SPLIT-MEASURE|gold: ${gold.size} songs, ${proposed.size} proposals")
        assertEquals(emptyList<String>(), proposed.map { it.id })
    }

    private class Count { var proposed = 0; var right = 0; var numbered = 0; var alone = 0; val wrong = ArrayList<String>() }

    @Test fun everySongOfTheGoldSetAsHalfOfAPair() {
        val counts = LinkedHashMap<String, Count>()
        var pairs = 0
        for ((i, first) in songs.withIndex()) for (step in listOf(1, 7, 31, 83)) {
            val other = songs[(i + step) % songs.size]
            if (other.title == first.title) continue
            pairs++
            val a = first.copy(id = "a", album = "Thin Weather", trackNo = 3, discNo = 1)
            val b = other.copy(id = "b", artists = first.artists, album = "Thin Weather", trackNo = 4, discNo = 1)
            val one = Track("w", "${a.title} / ${b.title}", a.artists, "Thin Weather", a.durationMs + b.durationMs)
            // What else the library holds: the songs next to them, and every other song of the gold set under this artist, on another album.
            val rest = listOf(a.copy(id = "n1", title = "Harbour Glass", trackNo = 2), b.copy(id = "n2", title = "Velvet Compass", trackNo = 5)) +
                (0 until 12).map { n -> songs[(i + 2 + n * 11) % songs.size].copy(id = "r$n", artists = first.artists, album = "Best Of", trackNo = n + 1) }.filter { it.title != a.title && it.title != b.title }
            fun see(shape: String, library: List<Track>, isOne: Boolean = false, song: Track = one) {
                val c = counts.getOrPut(shape) { Count() }
                val s = SplitSong.of(song, library + rest) ?: return
                c.proposed++; if (s.numbered) c.numbered++; if (PartsOffers.byItself(Settings(), "jellyfin", s)) c.alone++
                if (isOne && s.tracks.map { it.id } == listOf("a", "b")) c.right++ else c.wrong += "$shape: ${song.title} -> ${s.tracks}"
            }
            see("the two, numbered", listOf(b, a), isOne = true)
            see("the two, no numbers", listOf(b.copy(trackNo = 0), a.copy(trackNo = 0)), isOne = true)
            see("one missing", listOf(a)); see("the other missing", listOf(b))
            see("tracks 3 and 9", listOf(a, b.copy(trackNo = 9)))
            see("the other way round", listOf(a.copy(trackNo = 4), b.copy(trackNo = 3)))
            see("two discs", listOf(a, b.copy(discNo = 2)))
            see("two albums", listOf(a, b.copy(album = "Other Rooms")))
            see("four seconds longer", listOf(a, b.copy(durationMs = b.durationMs + 4_000)))
            see("four seconds shorter", listOf(a.copy(durationMs = a.durationMs - 4_000), b))
            see("a radio edit", listOf(a, b.copy(durationMs = b.durationMs * 3 / 5)))
            // Where a title says it already, a second "(Live)" is the same version.
            if (listOf(a, b).none { "live" in Matcher.allMarkers(it.title) }) see("live tracks", listOf(a.copy(title = a.title + " (Live)"), b.copy(title = b.title + " (Live)")))
            see("one a remix", listOf(a, b.copy(title = b.title + " (Night Drive Remix)")))
            see("another artist", listOf(a.copy(artists = listOf("Lumenfall")), b.copy(artists = listOf("Lumenfall"))))
            see("there as one too", listOf(a, b, one.copy(id = "x")))
            for (j in listOf(" - ", " & ", " + ", ", ", "/")) see("joined by \"$j\"", listOf(a, b), song = one.copy(title = "${a.title}$j${b.title}"))
        }
        counts.forEach { (shape, c) -> println("SPLIT-MEASURE|$shape: $pairs pairs, ${c.proposed} proposals (${c.numbered} numbered, ${c.alone} done by themselves on an own server), ${c.right} right, ${c.wrong.size} wrong") }
        assertTrue(pairs > 500)
        assertTrue("some are done", counts.getValue("the two, numbered").alone > 500)
        assertEquals("only the two themselves, with their places", counts.getValue("the two, numbered").alone, counts.values.sumOf { it.alone })
        assertEquals(emptyList<String>(), counts.values.flatMap { it.wrong }.distinct().take(40))
    }
}
