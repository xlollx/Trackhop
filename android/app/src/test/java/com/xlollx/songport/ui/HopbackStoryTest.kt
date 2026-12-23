package com.xlollx.songport.ui

import androidx.compose.runtime.mutableLongStateOf
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.ui.hopback.CardClock
import com.xlollx.songport.ui.hopback.HOPBACK_SITE
import com.xlollx.songport.ui.hopback.NEEDLE_CENTER
import com.xlollx.songport.ui.hopback.NEEDLE_R
import com.xlollx.songport.ui.hopback.ROTATION_CENTER
import com.xlollx.songport.ui.hopback.ROTATION_R
import com.xlollx.songport.ui.hopback.needleArm
import com.xlollx.songport.ui.hopback.rotationArm
import com.xlollx.songport.ui.hopback.HopbackLabel
import com.xlollx.songport.ui.hopback.keyframes
import com.xlollx.songport.ui.hopback.listReveal
import com.xlollx.songport.ui.hopback.storyImages
import com.xlollx.songport.ui.hopback.DecadeOther
import com.xlollx.songport.ui.hopback.DecadeRamp
import com.xlollx.songport.ui.hopback.contrast
import com.xlollx.songport.ui.hopback.decadeColour
import com.xlollx.songport.ui.hopback.decadeInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun theListsCountDownToTheNo1() {
        // As the site's countdown(): the No. 5 first, 650 ms apart, the No. 1 last after a longer pause.
        assertEquals(listOf(3250L, 2250L, 1600L, 950L, 300L), listReveal(5))
        assertEquals(listOf(300L), listReveal(1))
        val r = listReveal(4)
        assertTrue((0 until 3).all { r[it] > r[it + 1] })
        // Without motion every row is in at once: the clock stands at its end.
        val still = CardClock(mutableLongStateOf(CardClock.END), motion = false)
        assertTrue(listReveal(5).all { still.progress(it, 600) == 1f })
        val t = mutableLongStateOf(2000L)
        val running = CardClock(t, motion = true)
        listOf(0f, 0f, 2 / 3f, 1f, 1f).zip(listReveal(5)).forEach { (p, at) -> assertEquals(p, running.progress(at, 600), 0.001f) }
    }

    @Test fun everyCardSaysItsSite() = assertEquals("trackhop.org/hopback", HOPBACK_SITE)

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

    @Test fun theLabelSaysAllTimeOrTheYear() {
        assertEquals("2026", HopbackLabel.span(listening, "All time"))
        assertEquals("Year Rewind · 2026", HopbackLabel.heading(listening, "Year Rewind", "All time"))
        val all = listening.copy(period = "all")
        assertEquals("All time", HopbackLabel.span(all, "All time"))
        assertEquals("All time", HopbackLabel.heading(all, "Year Rewind", "All time"))
    }

    @Test fun aRankingTellsItsStoryWithoutTheCounter() {
        // Spotify's top lists: 50 songs and 50 artists are the list's length, not counts. No counter, eight cards.
        val spotify = listening.copy(trackCount = 50, artistCount = 50, plays = 0, playsExact = false, countsExact = false)
        assertFalse(HopbackDeck.Card.COUNTER in HopbackDeck.cards(spotify))
        assertEquals(8, HopbackDeck.cards(spotify).size)
    }

    @Test fun theNeedleLandsOnTheRecordAndLiftsOffIt() {
        for (u in listOf(1f, 2.75f, 3.5f)) {
            val c = NEEDLE_CENTER * u
            val r = NEEDLE_R * u
            val down = needleArm(u, 1f)
            val dist = (down.stylus - c).getDistance()
            // On the outer grooves: inside the record, outside its label (0.4 of it).
            assertTrue(dist < 0.92f * r && dist > 0.6f * r)
            // The tube stays off the record (and its mat, 6 wider): only the headshell reaches onto it.
            assertTrue((down.bend - c).getDistance() > r + 6 * u)
            // Lifted: the stylus well off the record, still on the plinth (304 × 208).
            val up = needleArm(u, 0f)
            assertTrue((up.stylus - c).getDistance() > r + 6 * u)
            assertTrue(up.stylus.x < 304 * u && up.stylus.y < 208 * u)
            // The pivot at the top right.
            assertTrue(down.pivot.x > c.x + r && down.pivot.y < c.y - r / 2)
        }
    }

    @Test fun heavyRotationsArmLandsOnTheRecordFromInsideTheCard() {
        val down = rotationArm(1f, 0f)
        val dist = (down.stylus - ROTATION_CENTER).getDistance()
        assertTrue(dist < 0.92f * ROTATION_R && dist > 0.5f * ROTATION_R)
        // Swung in from -22°: its stylus stays on the card (the stage is 312 wide, 24 in from the card's edges).
        val start = rotationArm(1f, -22f)
        assertTrue(start.stylus.x < 312f + 24f - 4f)
    }

    @Test fun theLabelsTracklistStaysInsideTheLabel() {
        val lr = 106.56f
        // About half an em a character, as Outfit sets Latin type.
        val measure = { t: String, size: Float -> t.length * size * 0.55f }
        val names = listOf("Bring Me The Horizon", "My Chemical Romance", "Salmo", "Gemitaiz", "Marracash featuring Guè and Sfera Ebbasta")
        val lines = HopbackLabel.trackLines(names, lr, measure)
        assertEquals(5, lines.size)
        for (l in lines) {
            val half = measure(l.text, l.size) / 2
            // Its far corners inside 0.74 of the radius: clear of the rim's print (0.8 and out), at any turn.
            val corner = kotlin.math.sqrt(half * half + (l.y + 0.02f * lr) * (l.y + 0.02f * lr))
            assertTrue(l.text, corner <= 0.745f * lr)
            assertTrue(l.size >= 0.068f * lr - 0.001f)
            // Under the year and side, clear of the spindle hole.
            assertTrue(l.y - l.size > 0.1f * lr)
        }
        assertTrue(lines.last().text.endsWith("…"))
        assertEquals("3 Salmo", lines[2].text)
    }

    @Test fun theDecadesFiguresReadOnEveryBlock() {
        // Every colour a block can take, with the ink its figure gets: 4.5:1 or better.
        for (c in DecadeRamp + DecadeOther) assertTrue("$c", contrast(c, decadeInk(c)) >= 4.5f)
        // The top decade is the gold one, the others' block the darkest.
        assertEquals(DecadeRamp[0], decadeColour(HopbackDeck.DecadeBlock(2020, 43, 0)))
        assertEquals(DecadeOther, decadeColour(HopbackDeck.DecadeBlock(0, 1, -1)))
        assertEquals(DecadeRamp.last(), decadeColour(HopbackDeck.DecadeBlock(1980, 3, 9)))
    }
}
