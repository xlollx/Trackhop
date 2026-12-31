package com.xlollx.songport.contract

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.sync.HopbackNotice
import com.xlollx.songport.sync.Wrapped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/** The monthly notice of Hopback: off until it is turned on, once a month, in its first days, by day, and not where a Hopback was made already. */
class HopbackNoticeContractTest : ContractTest() {
    private fun at(month: Int, day: Int, hour: Int = 11, year: Int = 2027) = LocalDateTime.of(year, month, day, hour, 0)
    private fun due(now: LocalDateTime) = HopbackNotice.due(env, now)

    @Test fun nothingIsToldUnlessItIsTurnedOn() {
        assertFalse(HopbackNotice.on(env))
        assertNull(due(at(2, 1)))
    }

    @Test fun onceAMonthInItsFirstDays() {
        HopbackNotice.turn(env, true, at(1, 3))
        assertNull("the month it was turned on in", due(at(1, 4)))
        assertNull("not in the night", due(at(2, 1, hour = 9)))
        assertEquals(YearMonth.of(2027, 1), due(at(2, 1)))
        assertEquals("the phone was off", YearMonth.of(2027, 1), due(at(2, HopbackNotice.LAST_DAY)))
        assertNull("too late by now", due(at(2, HopbackNotice.LAST_DAY + 1)))
        HopbackNotice.markTold(env, at(2, 1))
        assertNull("told", due(at(2, 2)))
        assertEquals("the year changes too", YearMonth.of(2027, 12), due(at(1, 1, year = 2028)))
        // Turned on again while it is on: nothing is told twice, nor skipped.
        HopbackNotice.turn(env, true, at(3, 1))
        assertEquals(YearMonth.of(2027, 2), due(at(3, 1)))
        HopbackNotice.turn(env, false)
        assertNull(due(at(3, 1)))
    }

    @Test fun whoMadeOneThisMonthIsNotTold() {
        HopbackNotice.turn(env, true, at(1, 3))
        fun made(t: LocalDateTime) = Wrapped.Saved("w", madeAt = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), year = 2027, trackCount = 1)
        env.store.update { it.copy(wrapped = listOf(made(at(1, 31)))) }
        assertEquals(YearMonth.of(2027, 1), due(at(2, 2)))
        env.store.update { it.copy(wrapped = listOf(made(at(2, 1, hour = 1)))) }
        assertNull(due(at(2, 2)))
    }

    @Test fun theChannelsThatTookAnyEventTakeIt() {
        env.keyValues("notify")["channels"] = """[{"id":"a","kind":"gotify","name":"A","enabled":true,"events":["changes"],"v":2,"settings":{"server":"https://a.example","token":"x"}},
            {"id":"b","kind":"gotify","name":"B","enabled":true,"events":[],"v":2,"settings":{"server":"https://b.example","token":"x"}},
            {"id":"c","kind":"gotify","name":"C","enabled":true,"events":["changes"],"v":3,"settings":{"server":"https://c.example","token":"x"}}]"""
        assertEquals("one with no event asks for none, one saved since says what it wants", listOf("a"), HopbackNotice.channels(env).map { it.id })
        assertFalse(Notify.Event.PLAYLISTS in Notify.channel(env, "a")!!.events)
    }
}
