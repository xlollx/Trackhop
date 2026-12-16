package com.xlollx.songport.ai

import com.xlollx.songport.model.Track
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class DiversityTest {
    private fun t(artist: String, n: Int) = Track(id = "$artist$n", title = "Song $n", artists = listOf(artist))

    private fun artists(l: List<Track>) = l.map { it.artists.first() }

    @Test fun atMostTwoPerArtist() {
        val out = Diversity.diversify(listOf(t("A", 1), t("B", 1), t("A", 2), t("B", 2), t("A", 3), t("C", 1)))
        assertEquals(2, artists(out).count { it == "A" })
        assertEquals(listOf("A", "B", "A", "B", "C"), artists(out))
    }

    @Test fun neverTheSameArtistInARow() {
        val out = Diversity.diversify(listOf(t("A", 1), t("A", 2), t("B", 1), t("C", 1), t("B", 2)))
        assertEquals(5, out.size)
        assertTrue(artists(out).zipWithNext().none { (a, b) -> a == b })
    }

    @Test fun artistThatCannotBeSeparatedIsLeftOut() {
        // B, A, B keeps all three; the third B has nothing left to go between.
        assertEquals(listOf("B", "A", "B"), artists(Diversity.diversify(listOf(t("A", 1), t("B", 1), t("B", 2)))))
        val out = Diversity.diversify(listOf(t("A", 1), t("B", 1), t("B", 2), t("B", 3)), maxPerArtist = 3)
        assertEquals(listOf("B", "A", "B"), artists(out))
    }

    @Test fun spellingOfTheArtistIsOneArtist() {
        val out = Diversity.diversify(listOf(t("Beyoncé", 1), t("beyonce", 2), t("BEYONCÉ", 3)), maxPerArtist = 2)
        assertTrue(out.size <= 2)
    }

    private fun noNeighbours(l: List<Track>) = artists(l).zipWithNext().none { (a, b) -> a == b }

    @Test fun twoArtistsStillFillTheSizeAsked() {
        val tracks = (1..10).map { t("A", it) } + (1..10).map { t("B", it) }
        val out = Diversity.diversify(tracks, target = 15)
        assertEquals(15, out.size)
        assertTrue(noNeighbours(out))
        assertEquals(8, artists(out).count { it == "A" })
    }

    @Test fun oneArtistKeepsAllTheSongsAsked() {
        val out = Diversity.diversify((1..5).map { t("A", it) }, target = 5)
        assertEquals(5, out.size)
        // Without a size to keep, the songs that cannot be separated are left out.
        assertEquals(1, Diversity.diversify((1..5).map { t("A", it) }).size)
    }

    @Test fun unevenArtistsStillFillTheSizeAsked() {
        val tracks = (1..8).map { t("A", it) } + (1..6).map { t("B", it) } + (1..6).map { t("C", it) }
        val out = Diversity.diversify(tracks, target = 20)
        assertEquals(20, out.size)
        assertTrue(noNeighbours(out))
        assertEquals(8, Diversity.capFor(20, listOf(8, 6, 6)))
    }

    @Test fun manyArtistsStillCapAtTwo() {
        val tracks = (1..10).flatMap { a -> (1..5).map { t("A$a", it) } }
        val out = Diversity.diversify(tracks, target = 20)
        assertEquals(20, out.size)
        assertTrue(artists(out).groupingBy { it }.eachCount().values.all { it <= 2 })
        assertTrue(noNeighbours(out))
        assertEquals(2, Diversity.capFor(20, List(10) { 5 }))
    }

    @Test fun shortOfArtistsTheNeighboursAreAsFewAsPossible() {
        // Five songs of C and two others: C, A, C, B, C, then the two C that nothing can separate.
        val out = Diversity.diversify(listOf(t("A", 1), t("B", 1)) + (1..5).map { t("C", it) }, target = 7)
        assertEquals(listOf("C", "A", "C", "B", "C", "C", "C"), artists(out))
    }

    @Test fun findsAnOrderWheneverThereIsOne() {
        // C, C, C after A, B: the first-come order would end with C next to C; C, A, C, B, C does not.
        assertEquals(listOf("C", "A", "C", "B", "C"), artists(Diversity.diversify(listOf(t("A", 1), t("B", 1)) + (1..3).map { t("C", it) }, target = 5)))
        val random = java.util.Random(5)
        repeat(500) {
            val tracks = List(1 + random.nextInt(9)) { t("ABCD"[random.nextInt(4)].toString(), it) }
            val out = Diversity.diversify(tracks, target = tracks.size)
            assertEquals(tracks.size, out.size)
            val most = artists(tracks).groupingBy { it }.eachCount().values.max()
            // An order without neighbours exists exactly when no artist has more than half (rounded up).
            if (most <= (tracks.size + 1) / 2) assertTrue(artists(tracks).toString(), noNeighbours(out))
        }
    }

    @Test fun songsBeyondTwoWaitAsideAndFillOnlyWhenArtistsAreFew() {
        // An AI answer with ten songs of A among fifteen other artists: two of A fit, eight wait aside.
        val answer = (1..10).map { t("A", it) } + (1..15).map { t("O$it", 1) }
        val (fit, over) = Diversity.fitting(emptyList(), answer)
        assertEquals(17, fit.size)
        assertEquals(8, over.size)
        assertEquals(0, Diversity.fitting(fit, listOf(t("A", 11))).first.size)
        // The next round brought eight more artists: A keeps two.
        val more = (1..8).map { t("N$it", 1) }
        val full = Diversity.diversify(fit + more + over, target = 25)
        assertEquals(25, full.size)
        assertEquals(2, artists(full).count { it == "A" })
        // It brought nothing new: A fills the list, still never twice in a row.
        val short = Diversity.diversify(fit + over, target = 25)
        assertEquals(25, short.size)
        assertEquals(10, artists(short).count { it == "A" })
        assertTrue(noNeighbours(short))
    }

    @Test fun emptyAndReasons() {
        assertTrue(Diversity.diversify(emptyList()).isEmpty())
        assertEquals("Radiohead", Diversity.likedArtist(Diversity.likeReason("Radiohead")))
        assertTrue(Diversity.likedArtist("") == null)
    }
}
