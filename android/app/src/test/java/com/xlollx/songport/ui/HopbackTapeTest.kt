package com.xlollx.songport.ui

import com.xlollx.songport.ui.hopback.HopbackLabel
import com.xlollx.songport.ui.hopback.Tape
import com.xlollx.songport.ui.hopback.VideoPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/** The cassette's rules (the site's hopback-cards.js has the same): its choice, its video's reels, its hand, its lines. */
class HopbackTapeTest {
    private fun content(songs: Int) = HopbackLabel.Content(
        year = 2026, heading = "Year Rewind · 2026", artists = listOf("A"), stats = "", detail = "", speed = "", side = "SIDE", rpm = "RPM",
        name = "HOPBACK", site = "trackhop.org/hopback", songs = (1..songs).map { "Song $it" to "Artist $it" },
    )

    @Test fun theCassetteIsShownWhenChosenWithThreeSongsOrMore() {
        val songs = HopbackLabel.Look(songs = true, tape = "case")
        assertEquals(Tape.Style.CASE, songs.tape(content(5)))
        assertEquals(Tape.Style.CASE, songs.tape(content(3)))
        // Too few songs: the record, whatever was kept.
        assertNull(songs.tape(content(2)))
        assertNull(HopbackLabel.Look(songs = false, tape = "case").tape(content(5)))
        // A style not known (or nothing kept yet): the clear cassette.
        assertEquals(Tape.Style.CASSETTE, HopbackLabel.Look(songs = true, tape = "").tape(content(5)))
        assertEquals(Tape.Style.CASSETTE, Tape.Style.of("reel"))
        assertEquals(listOf("cassette", "case", "player"), Tape.Style.entries.map { it.key })
        assertFalse(HopbackLabel.Look().songs)
    }

    @Test fun theReelsTurnWholeSpokesSoTheVideoLoops() {
        val n = VideoPlan.FRAMES
        val spoke = 360f / Tape.SPOKES
        assertEquals(0f to 0f, Tape.reels(0))
        assertEquals(Tape.reels(0), Tape.reels(n))
        // Over the video: 480° and 720°, whole spokes (60°): the frame after the last looks like the first.
        for (total in listOf(360f * Tape.LEFT_TURNS, 360f * Tape.RIGHT_TURNS)) assertEquals(0f, total / spoke - (total / spoke).roundToInt(), 1e-4f)
        assertEquals(480f, 360f * Tape.LEFT_TURNS, 1e-3f)
        assertEquals(720f, 360f * Tape.RIGHT_TURNS, 1e-3f)
        // Clockwise and steady, the last step into the loop too.
        for (i in 1..n) {
            val (l0, r0) = Tape.reels(i - 1)
            val (l, r) = if (i == n) Tape.reels(n - 1).let { (a, b) -> a + 480f / n to b + 720f / n } else Tape.reels(i)
            assertEquals(480f / n, l - l0, 1e-3f)
            assertEquals(720f / n, r - r0, 1e-3f)
            if (i == n) { assertEquals(0f, (l / spoke) - (l / spoke).roundToInt(), 1e-3f); assertEquals(0f, (r / spoke) - (r / spoke).roundToInt(), 1e-3f) }
        }
        // On screen at the same speeds, kept within a spoke (the same picture).
        val (l, r) = Tape.reelsAt(1250)
        assertEquals(100f % spoke, l, 1e-3f)
        assertEquals(150f % spoke, r, 1e-3f)
        assertTrue(abs(Tape.reelsAt(6000).first) < 1e-3f)
    }

    @Test fun caveatWritesLatinAndCyrillicAndOutfitTheRest() {
        for (t in listOf("Master of Puppets – Metallica", "Straße", "Łódź", "Güzel Şarkı", "Кино — Группа крови", "Café…", "Ångström", "Cafe\u0301")) assertTrue(t, Tape.handwritten(t))
        for (t in listOf("夜に駆ける", "あ", "한국", "Ωmega", "Song 中", "Ελλάδα")) assertFalse(t, Tape.handwritten(t))
    }

    @Test fun aSongsLineShrinksThenCutsTheArtistThenTheTitle() {
        val width = { t: String, a: String, size: Float -> (t.length + if (a.isNotEmpty()) a.length + 1 else 0) * size }
        assertEquals(Tape.Fitted("Hit", "Band", 10f), Tape.fitSong("Hit", "Band", 100f, 10f, 8f, width = width))
        assertEquals(Tape.Fitted("Hit", "Bando", 8.5f), Tape.fitSong("Hit", "Bando", 80f, 10f, 8f, width = width))
        val a = Tape.fitSong("Title", "A long artist", 100f, 10f, 8f, width = width)
        assertEquals(8f, a.size)
        assertEquals("Title", a.title)
        assertTrue(a.artist.endsWith("…") && a.artist.length >= 4)
        assertTrue(width(a.title, a.artist, a.size) <= 100f)
        val t = Tape.fitSong("A very very long title indeed", "Artist", 100f, 10f, 8f, width = width)
        assertEquals("", t.artist)
        assertTrue(t.title.endsWith("…") && width(t.title, "", t.size) <= 100f)
        assertEquals(Tape.Fitted("Thirteen char", "", 8f), Tape.fitSong("Thirteen char", "Artist name", 104f, 8f, 8f, width = width))
        for (n in 1 until 80 step 7) {
            val f = Tape.fitSong("x".repeat(n), "y".repeat(n), 120f, 12f, 9f, width = width)
            assertTrue("$n", width(f.title, f.artist, f.size) <= 120f)
        }
        val (one, size) = Tape.fitText("Seitenüberschrift", 60f, 10f, 6f) { x, s -> x.length * s }
        assertTrue(one.length * size <= 60f && size == 6f && one.endsWith("…"))
        assertEquals("trackhop-hopback-tape-2026.mp4", VideoPlan.fileName(2026, tape = true))
    }
}
