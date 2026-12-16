package com.xlollx.songport.ui

import androidx.compose.runtime.mutableLongStateOf
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.ui.hopback.CardClock
import com.xlollx.songport.ui.hopback.keyframes
import com.xlollx.songport.ui.hopback.storyImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Hopback story's own logic: the pictures it loads, its clock, its key frames, and the cards a Hopback gets. */
class HopbackStoryTest {
    private val listening = Wrapped.Saved(
        id = "l", madeAt = 1, year = 2026, trackCount = 40, age = 30, bornIn = 1996, period = "year", plays = 900, playsExact = true,
        topArtists = listOf(Wrapped.Artist("A", 0, 90, cover = "https://c/a"), Wrapped.Artist("B", 0, 50), Wrapped.Artist("C", 0, 20, cover = " ")),
        topTracks = listOf(Wrapped.Song("S", "A", plays = 30, cover = "https://c/s"), Wrapped.Song("T", "B", cover = "")),
        decades = listOf(Wrapped.Decade(2010, 20, 60)), covers = listOf("https://c/s", "https://c/x"), discoveries = listOf("B"),
    )

    @Test fun theStoryLoadsEachPictureOnce() {
        assertEquals(listOf("https://c/s", "https://c/x", "https://c/a"), storyImages(listening))
        assertTrue(storyImages(Wrapped.Saved(id = "e", madeAt = 1, year = 2026, trackCount = 0)).isEmpty())
    }

    @Test fun theClockStopsAtTheEndWithoutMotion() {
        val still = CardClock(mutableLongStateOf(CardClock.END), motion = false)
        assertEquals(1f, still.progress(500, 3400))
        assertEquals(0f, still.turn(33.3f))
        val t = mutableLongStateOf(0L)
        val running = CardClock(t, motion = true)
        assertEquals(0f, running.progress(500, 1000))
        t.longValue = 1000
        assertEquals(0.5f, running.progress(500, 1000))
        // 45 rpm: three quarters of a turn a second.
        assertEquals(270f, running.turn(45f), 0.01f)
    }

    @Test fun keyFramesHoldTheirEnds() {
        assertEquals(0f, keyframes(0f, 0f to 0f, 0.1f to 1f, 0.24f to 0f))
        assertEquals(1f, keyframes(0.1f, 0f to 0f, 0.1f to 1f, 0.24f to 0f))
        assertEquals(0f, keyframes(0.9f, 0f to 0f, 0.1f to 1f, 0.24f to 0f))
    }

    @Test fun aListeningHopbackTellsItsStoryInNineCards() {
        val cards = HopbackDeck.cards(listening)
        assertEquals(9, cards.size)
        assertEquals(HopbackDeck.Card.REWIND, cards.first())
        assertEquals(HopbackDeck.Card.LABEL, cards.last())
        // A library Hopback of one artist: no guess, no list, the No. 1 and its sides.
        val lib = Wrapped.Saved(id = "b", madeAt = 1, year = 2026, trackCount = 3, topArtists = listOf(Wrapped.Artist("A", 3)))
        assertEquals(
            listOf(HopbackDeck.Card.REWIND, HopbackDeck.Card.ROTATION, HopbackDeck.Card.COUNTER, HopbackDeck.Card.SIDES, HopbackDeck.Card.LABEL),
            HopbackDeck.cards(lib),
        )
    }
}
