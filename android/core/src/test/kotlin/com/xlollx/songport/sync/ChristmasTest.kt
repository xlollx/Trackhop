package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.RuleList.Missing
import com.xlollx.songport.sync.RuleList.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Christmas songs and the tempo in the playlists by rules, and "owner:me" over a list of playlists. */
class ChristmasTest {
    private fun t(title: String, album: String = "", genre: String = "", bpm: Int = 0) = Track(id = title, title = title, artists = listOf("A"), album = album, genre = genre, bpm = bpm)

    @Test fun whatSaysItAndWhatDoesNot() {
        for (yes in listOf("All of Us at Christmas", "Xmas Time", "X-Mas Party", "Weihnachtslieder", "Bianco Natale", "Canzone di Natale", "Noël ensemble", "The First Noel", "Feliz Navidad", "Jingle Bells (Remix)", "Рождественская песня", "クリスマスの夜", "圣诞快乐", "Świąteczna noc", "Let It Snow!"))
            assertTrue(yes, Christmas.about(t(yes)))
        for (no in listOf("Natalie", "Santa Fe", "Holiday", "Snow", "Bells", "December", "Noel's Song", "The Kerstin Song", "Christina", "Natal Chart"))
            assertFalse(no, Christmas.about(t(no)))
        assertTrue("by its album", Christmas.about(t("Bells", album = "A Christmas Album")))
        assertTrue("by its genre", Christmas.about(t("Bells", genre = "Pop; Holiday")))
    }

    private val rules = RuleList(id = "r", name = "R", from = listOf(RuleInput("a", "1")))
    private fun RuleList.of(vararg songs: Track) = of(listOf(songs.toList()), emptyList(), 0)

    @Test fun onlyThemOrNoneOfThem() {
        val songs = arrayOf(t("White Christmas"), t("Summer"))
        assertEquals(listOf("White Christmas"), rules.copy(christmas = true).of(*songs).tracks.map { it.title })
        assertEquals(listOf("Summer"), rules.copy(christmas = false).of(*songs).tracks.map { it.title })
        assertEquals(2, rules.of(*songs).tracks.size)
    }

    @Test fun byTempoThoseWithoutOneLastAndNamed() {
        val songs = arrayOf(t("fast", bpm = 170), t("none"), t("slow", bpm = 70), t("mid", bpm = 120))
        val r = rules.copy(order = Order.TEMPO_SLOW).of(*songs)
        assertEquals(listOf("slow", "mid", "fast", "none"), r.tracks.map { it.title })
        assertEquals(listOf("fast", "mid", "slow", "none"), rules.copy(order = Order.TEMPO_FAST).of(*songs).tracks.map { it.title })
        assertEquals(mapOf("none" to setOf(Missing.TEMPO)), rules.copy(order = Order.TEMPO_SLOW, limit = 3).of(*songs).unjudged.associate { it.track.title to it.missing })
    }

    @Test fun theTempoStaysInTheCsv() {
        val csv = CsvCodec.encode(listOf(t("fast", bpm = 170), t("none")))
        assertEquals(listOf(170, 0), CsvCodec.parse(csv).map { it.bpm })
        assertFalse("no column without one", "bpm" in CsvCodec.encode(listOf(t("none"))).lineSequence().first())
        assertEquals(listOf(120, 0, 120), listOf("119.98", "0", "119,98").map { CsvCodec.bpm(it) })
    }

    @Test fun myPlaylistsOrTheOthers() {
        val all = listOf("Road trip" to true, "Road songs" to false, "Quiet" to true)
        fun find(q: String) = PlaylistSearch.filter(all, q, { it.second }) { it.first }.map { it.first }
        assertEquals(listOf("Road trip", "Quiet"), find("owner:me"))
        assertEquals(listOf("Road trip"), find("Owner:Me road")); assertEquals(listOf("Road trip"), find("road owner:me"))
        assertEquals(listOf("Road songs"), find("owner:others")); assertEquals(3, find("").size); assertEquals(2, find("road").size)
        assertEquals("another word is words", emptyList<String>(), find("owner:mee"))
    }
}
