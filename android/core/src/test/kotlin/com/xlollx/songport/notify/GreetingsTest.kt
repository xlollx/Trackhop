package com.xlollx.songport.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/** The season's greetings in the bell: by the local date only, once, from the day itself to the day after. */
class GreetingsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun history() = NotifyHistory(java.io.File(tmp.root, NotifyHistory.FILE))
    private fun day(m: Int, d: Int, y: Int = 2026) = LocalDate.of(y, m, d)

    @Test fun dueOnlyOnTheDayAndTheDayAfter() {
        assertNull(Greetings.due(day(12, 24)))
        assertEquals(Greetings.Kind.HOLIDAYS, Greetings.due(day(12, 25)))
        assertEquals(Greetings.Kind.HOLIDAYS, Greetings.due(day(12, 26)))
        assertNull(Greetings.due(day(12, 27)))
        assertNull(Greetings.due(day(12, 31)))
        assertEquals(Greetings.Kind.NEW_YEAR, Greetings.due(day(1, 1, 2027)))
        assertEquals(Greetings.Kind.NEW_YEAR, Greetings.due(day(1, 2, 2027)))
        assertNull(Greetings.due(day(1, 3, 2027)))
        assertNull(Greetings.due(day(7, 4)))
    }

    @Test fun theEmojiAreTheTreeAndTheFireworks() {
        assertEquals("🎄", Greetings.Kind.HOLIDAYS.emoji)
        assertEquals("🎆", Greetings.Kind.NEW_YEAR.emoji)
    }

    @Test fun postedOnceInTheHistoryEvenWhenAskedAgain() {
        val h = history()
        Greetings.post(h, day(12, 25))
        Greetings.post(h, day(12, 26))
        h.settle()
        val e = h.entries.value.single()
        assertEquals("🎄 Happy holidays from Trackhop", e.title)
        assertEquals("greeting", e.kind)
        assertNull(e.target)
    }

    @Test fun clearingTheBellDoesNotBringItBack() {
        val h = history()
        Greetings.post(h, day(12, 25)); h.settle()
        h.clear(); h.settle()
        Greetings.post(h, day(12, 26)); h.settle()
        assertEquals(0, h.entries.value.size)
        // Nor after a restart.
        val again = history(); again.settle()
        Greetings.post(again, day(12, 26)); again.settle()
        assertEquals(0, again.entries.value.size)
    }

    @Test fun theClockIsInjectable() {
        val h = history()
        Greetings.today = { day(1, 1, 2027) }
        try { Greetings.post(h) } finally { Greetings.today = { LocalDate.now() } }
        h.settle()
        assertEquals("\uD83C\uDF86 Happy New Year from Trackhop", h.entries.value.single().title)
    }

    @Test fun nothingPostedOnOtherDays() {
        val h = history()
        Greetings.post(h, day(12, 24)); Greetings.post(h, day(1, 3, 2027))
        h.settle()
        assertEquals(0, h.entries.value.size)
    }

    @Test fun eachSeasonGetsItsOwnGreeting() {
        val h = history()
        Greetings.post(h, day(12, 25)); Greetings.post(h, day(1, 1, 2027)); Greetings.post(h, day(12, 25, 2027))
        h.settle()
        assertEquals(3, h.entries.value.size)
    }
}
