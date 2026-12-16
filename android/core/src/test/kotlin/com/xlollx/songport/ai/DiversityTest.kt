package com.xlollx.songport.ai

import com.xlollx.songport.model.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
        val out = Diversity.diversify(listOf(t("A", 1), t("B", 1), t("B", 2)))
        assertEquals(listOf("A", "B"), artists(out))
    }

    @Test fun spellingOfTheArtistIsOneArtist() {
        val out = Diversity.diversify(listOf(t("Beyoncé", 1), t("beyonce", 2), t("BEYONCÉ", 3)), maxPerArtist = 2)
        assertTrue(out.size <= 2)
    }

    @Test fun emptyAndReasons() {
        assertTrue(Diversity.diversify(emptyList()).isEmpty())
        assertEquals("Radiohead", Diversity.likedArtist(Diversity.likeReason("Radiohead")))
        assertTrue(Diversity.likedArtist("") == null)
    }
}
