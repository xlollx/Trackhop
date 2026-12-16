package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

class PlaylistOpsTest {

    private fun t(id: String, title: String, artist: String, album: String = "") = Track(id, title, listOf(artist), album)

    @Test fun mergeKeepsOrderAndDropsDuplicates() {
        val a = listOf(t("1", "Get Lucky", "Daft Punk"), t("2", "Around the World", "Daft Punk"))
        val b = listOf(t("1", "Get Lucky", "Daft Punk"), t("3", "One More Time", "Daft Punk"))
        assertEquals(listOf("1", "2", "1", "3"), PlaylistOps.merge(listOf(a, b), dropDuplicates = false).map { it.id })
        assertEquals(listOf("1", "2", "3"), PlaylistOps.merge(listOf(a, b), dropDuplicates = true).map { it.id })
    }

    @Test fun splitsInParts() {
        val list = (1..7).map { t("$it", "T$it", "A") }
        val parts = PlaylistOps.split(list, 3)
        assertEquals(listOf(3, 3, 1), parts.map { it.size })
        assertEquals("7", parts.last().single().id)
        assertEquals(7, PlaylistOps.split(list, 0).size) // size below 1 is clamped, not a crash
    }

    @Test fun sortsByArtistThenAlbumThenTitle() {
        val list = listOf(
            t("1", "Zebra", "Beatles", "Abbey Road"),
            t("2", "Anthem", "beatles", "Abbey Road"),
            t("3", "Song", "Abba", "Gold"),
            t("4", "Émile", "Beatles", "1"),
        )
        val sorted = PlaylistOps.sort(list, PlaylistOps.SortKey.ARTIST, Locale.ENGLISH)
        assertEquals(listOf("3", "4", "2", "1"), sorted.map { it.id })
        assertEquals(listOf("2", "4", "3", "1"), PlaylistOps.sort(list, PlaylistOps.SortKey.TITLE, Locale.ENGLISH).map { it.id })
        assertEquals(listOf("4", "3", "2", "1"), PlaylistOps.sort(list, PlaylistOps.SortKey.REVERSE).map { it.id })
    }

    @Test fun shuffleKeepsEveryTrackAndSpreadsArtists() {
        val list = (1..6).map { t("a$it", "T$it", "Same") } + (1..6).map { t("b$it", "T$it", "Other") }
        val out = PlaylistOps.shuffle(list, Random(7))
        assertEquals(list.toSet(), out.toSet())
        assertEquals(list.size, out.size)
        // Two artists, six tracks each: a spread shuffle alternates them without a single repeat.
        assertTrue(out.zipWithNext().none { (x, y) -> x.artists == y.artists })
    }

    @Test fun sortsByYearAddedAndDurationWithUnknownsLast() {
        val list = listOf(
            Track("1", "A", listOf("X"), year = 2010, addedAt = 300, durationMs = 200_000),
            Track("2", "B", listOf("X"), year = 0, addedAt = 100, durationMs = 0),
            Track("3", "C", listOf("X"), year = 1999, addedAt = 0, durationMs = 100_000),
        )
        assertEquals(listOf("3", "1", "2"), PlaylistOps.sort(list, PlaylistOps.SortKey.YEAR).map { it.id })
        assertEquals(listOf("2", "1", "3"), PlaylistOps.sort(list, PlaylistOps.SortKey.ADDED).map { it.id })
        assertEquals(listOf("3", "1", "2"), PlaylistOps.sort(list, PlaylistOps.SortKey.DURATION).map { it.id })
    }

    @Test fun groupBringsScatteredSongsTogetherKeepingFirstPlaces() {
        val list = listOf(
            t("1", "a", "Queen", "Jazz"), t("2", "b", "Abba", "Gold"), t("3", "c", "queen ", "Opera"),
            t("4", "d", "", ""), t("5", "e", "Abba", "Arrival"), t("6", "f", "Queen", "Jazz"),
        )
        // Queen's three songs where the first was, in their order; Abba next; the song with no artist keeps its slot among the groups.
        assertEquals(listOf("1", "3", "6", "2", "5", "4"), PlaylistOps.group(list, PlaylistOps.GroupKey.ARTIST).map { it.id })
        assertEquals(listOf("1", "6", "2", "3", "4", "5"), PlaylistOps.group(list, PlaylistOps.GroupKey.ALBUM).map { it.id })
        assertEquals(emptyList<Track>(), PlaylistOps.group(emptyList(), PlaylistOps.GroupKey.ALBUM))
        assertEquals(listOf("Queen" to 3, "Abba" to 2), PlaylistOps.valuesOf(list, PlaylistOps.GroupKey.ARTIST))
    }

    @Test fun sortsOnTwoLevelsKeepingTheListOrderOnTies() {
        val list = listOf(
            t("1", "Zeta", "B", "Two"), t("2", "Alpha", "A", "Two"), t("3", "Mid", "B", "One"),
            t("4", "Beta", "A", "One"), t("5", "Last", "A", "One"),
        )
        assertEquals(listOf("4", "5", "2", "3", "1"), PlaylistOps.sort(list, PlaylistOps.SortKey.ARTIST, PlaylistOps.SortKey.ALBUM, Locale.ENGLISH).map { it.id })
        // Album, then the list order: the songs of one album stay as they were added.
        assertEquals(listOf("3", "4", "5", "1", "2"), PlaylistOps.sort(list, PlaylistOps.SortKey.ALBUM, null, Locale.ENGLISH).map { it.id })
        assertEquals(listOf("4", "5", "3", "2", "1"), PlaylistOps.sort(list, PlaylistOps.SortKey.ALBUM, PlaylistOps.SortKey.ARTIST, Locale.ENGLISH).map { it.id })
        assertEquals(listOf("2", "4", "5", "3", "1"), PlaylistOps.sort(list, PlaylistOps.SortKey.ARTIST, PlaylistOps.SortKey.TITLE, Locale.ENGLISH).map { it.id })
        assertTrue(runCatching { PlaylistOps.sort(list, PlaylistOps.SortKey.ARTIST, PlaylistOps.SortKey.REVERSE) }.isFailure)
    }

    @Test fun splitIntoNamedPartsGivesEachSongToOnePart() {
        val list = listOf(
            t("1", "a", "Queen", "Jazz"), t("2", "b", "Abba", "Gold"), t("3", "c", "Queen", "Opera"),
            t("4", "d", "Toto", "IV"), t("5", "e", "abba", "Arrival"),
        )
        val split = PlaylistOps.splitInto(
            list,
            listOf(
                PlaylistOps.Part("Rock", artists = setOf("queen", "Abba")),
                PlaylistOps.Part("Albums", albums = setOf("Jazz", "Gold ")), // the album wins over the artist picked before it
                PlaylistOps.Part("Picked", artists = setOf("Abba"), songs = setOf(4)), // the song wins over everything
            ),
        )
        assertEquals(listOf("Rock", "Albums", "Picked"), split.parts.map { it.first })
        assertEquals(listOf(listOf("3"), listOf("1", "2"), listOf("5")), split.parts.map { p -> p.second.map { it.id } })
        assertEquals(listOf("4"), split.rest.map { it.id })
        val withRest = PlaylistOps.splitInto(list, listOf(PlaylistOps.Part("Queen", artists = setOf("Queen"))), restName = "The rest")
        assertEquals(listOf("Queen" to 2, "The rest" to 3), withRest.parts.map { it.first to it.second.size })
        // An empty part is not made.
        assertEquals(listOf("Queen"), PlaylistOps.splitInto(list, listOf(PlaylistOps.Part("Queen", artists = setOf("Queen")), PlaylistOps.Part("None", artists = setOf("Nobody")))).parts.map { it.first })
        assertTrue(runCatching { PlaylistOps.splitInto(list, listOf(PlaylistOps.Part("One"))) }.isFailure)
        assertTrue(runCatching { PlaylistOps.splitInto(list, (1..5).map { PlaylistOps.Part("P$it") }, restName = "Rest") }.isFailure)
    }

    @Test fun rankedPutsTheBiggestFirstAndKeepsTiesInOrder() {
        val list = listOf(
            t("1", "a", "Abba", "Gold"), t("2", "b", "Queen", "Jazz"), t("3", "c", "Toto", "IV"),
            t("4", "d", "queen ", "Jazz"), t("5", "e", "Toto", "IV"), t("6", "f", "Queen", "Opera"), t("7", "g", "", ""),
        )
        assertEquals(listOf("Queen" to 3, "Toto" to 2, "Abba" to 1), PlaylistOps.ranked(list, PlaylistOps.GroupKey.ARTIST))
        assertEquals(listOf("Jazz" to 2, "IV" to 2, "Gold" to 1, "Opera" to 1), PlaylistOps.ranked(list, PlaylistOps.GroupKey.ALBUM))
        assertEquals(emptyList<Pair<String, Int>>(), PlaylistOps.ranked(emptyList(), PlaylistOps.GroupKey.ARTIST))
    }

    @Test fun defaultPicksAndTheCapCountTheRest() {
        val ranked = listOf("A" to 9, "B" to 5, "C" to 4, "D" to 1)
        assertEquals(listOf("A", "B", "C"), PlaylistOps.defaultPicks(ranked, restAsPart = true))
        assertEquals(listOf("A", "B"), PlaylistOps.defaultPicks(ranked.take(2), restAsPart = false))
        assertEquals(listOf("A", "B", "C", "D"), PlaylistOps.defaultPicks(ranked, restAsPart = true, wanted = 9))
        assertEquals(4, PlaylistOps.maxPicks(restAsPart = true))
        assertEquals(5, PlaylistOps.maxPicks(restAsPart = false))
        assertTrue(PlaylistOps.canSplit(1, restAsPart = true))
        assertTrue(!PlaylistOps.canSplit(1, restAsPart = false))
        assertTrue(!PlaylistOps.canSplit(0, restAsPart = true))
        assertTrue(PlaylistOps.canSplit(5, restAsPart = false))
        assertTrue(!PlaylistOps.canSplit(5, restAsPart = true))
    }

    @Test fun placeOfCountsEveryPartEvenAnEmptyOne() {
        val list = listOf(t("1", "a", "Queen", "Jazz"), t("2", "b", "Abba", "Gold"), t("3", "c", "Queen", "Opera"), t("4", "d", "Toto", "IV"))
        val parts = listOf(
            PlaylistOps.Part("Q", artists = setOf("queen")), PlaylistOps.Part("Nobody", artists = setOf("Nobody")),
            PlaylistOps.Part("Picked", songs = setOf(0)), PlaylistOps.Part("Gold", albums = setOf(" GOLD")),
        )
        // Song 0 is picked by itself, so it goes to "Picked" even though Queen came first.
        assertEquals(listOf(2, 3, 0, -1), PlaylistOps.placeOf(list, parts).toList())
        assertEquals(listOf(-1, -1, -1, -1), PlaylistOps.placeOf(list, emptyList()).toList())
    }
}
