package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongSearchTest {
    private fun song(title: String, artist: String, album: String = "") = Track(id = title, title = title, artists = listOf(artist), album = album)

    private val list = listOf(
        song("Particles", "Nothing But Thieves", "Broken Machine (Deluxe)"),
        song("I Wanna Be Yours", "Arctic Monkeys", "AM"),
        song("Do I Wanna Know?", "Arctic Monkeys", "AM"),
        song("Don't Stop - Live", "The Beatles", "Città"),
        song("Metal Heart", "Accept", "Metal Heart"),
        song("Medal of Honor", "Someone", "Other"),
    )
    private fun find(q: String) = SongSearch.find(list.map(SongSearch::text), q).map { list[it].title }

    /** The report of 22/12/2026: "artic" over a playlist with Arctic Monkeys in it showed Particles alone. */
    @Test fun aLetterLeftOutStillFindsTheArtist() {
        assertEquals(listOf("Particles", "I Wanna Be Yours", "Do I Wanna Know?"), find("artic"))
        assertEquals(listOf("I Wanna Be Yours", "Do I Wanna Know?"), find("Artic Monkeys"))
    }

    @Test fun titleArtistAndAlbumTogetherInAnyOrder() {
        assertEquals(listOf("I Wanna Be Yours"), find("arctic yours"))
        assertEquals(listOf("Particles"), find("broken machine"))
        assertEquals(listOf("I Wanna Be Yours"), find("yours monkeys am"))
        assertEquals(emptyList<String>(), find("arctic beatles"))
    }

    @Test fun accentsApostrophesAndWhatFollowsADashAreFound() {
        assertEquals(listOf("Don't Stop - Live"), find("citta"))
        assertEquals(listOf("Don't Stop - Live"), find("don't"))
        assertEquals(listOf("Don't Stop - Live"), find("dont stop"))
        assertEquals(listOf("Don't Stop - Live"), find("live"))
        assertEquals(listOf("Don't Stop - Live"), find("the beatles"))
    }

    /** What is shown can be removed all at once: a search that found its word brings in no look-alike. */
    @Test fun aWordFoundAsTypedBringsInNoLookAlike() = assertEquals(listOf("Metal Heart"), find("metal"))

    @Test fun aBlankSearchShowsAll() {
        assertEquals(list.size, find("  ").size)
        assertEquals(list.size, find("?!").size)
    }

    @Test fun oneLetterAndNoMore() {
        assertTrue(SongSearch.near("artic", "arctic"))
        assertTrue(SongSearch.near("arcitc", "arctic"))
        assertTrue(SongSearch.near("arctiic", "arctic"))
        assertTrue(SongSearch.near("beatels", "beatles"))
        assertTrue(SongSearch.near("metalica", "metallica"))
        assertFalse(SongSearch.near("artic", "attack"))
        assertFalse(SongSearch.near("artic", "particles"))
        assertFalse(SongSearch.near("artic", "art"))
        assertFalse(SongSearch.near("artic", ""))
    }

    @Test fun otherScriptsAreSearchedAsTyped() {
        val jp = listOf(song("夜に駆ける", "YOASOBI"), song("Группа крови", "Кино"))
        assertEquals(listOf(0), SongSearch.find(jp.map(SongSearch::text), "夜に"))
        assertEquals(listOf(1), SongSearch.find(jp.map(SongSearch::text), "крови кино"))
    }

    @Test fun aLongListIsSearchedInABlink() {
        val many = (0 until 20_000).map { song("Song number $it", "Artist ${it % 700}", "Album ${it % 3000}") }
        val texts = many.map(SongSearch::text)
        val t = System.nanoTime()
        SongSearch.find(texts, "artsit numbre")
        assertTrue("${(System.nanoTime() - t) / 1_000_000} ms", System.nanoTime() - t < 1_500_000_000)
    }

    /** Every letter typed searches the whole list again: a song's words are not built again for each. */
    @Test fun aSongsWordsAreBuiltOnce() {
        val t = song("Do I Wanna Know?", "Arctic Monkeys", "AM")
        assertTrue(SongSearch.text(t) === SongSearch.text(t))
        assertFalse(SongSearch.text(t) == SongSearch.text(t.copy(title = "Fluorescent Adolescent")))
    }
}
