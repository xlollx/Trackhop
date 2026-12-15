package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Tools › Statistics' numbers from the run history: days and weeks, what is not found as each day ends, each sync, the ones that fail most. */
class RunStatsTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val hour = 3_600_000L
    private val day = 24 * hour
    /** Tuesday 15 December 2026, noon UTC. */
    private val now = LocalDateTime.of(2026, 12, 15, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val syncs = listOf("a" to "Road trip", "b" to "Gym")

    private fun e(
        id: String, sync: String, at: Long, ok: Boolean = true, added: Int = 0, removed: Int = 0, notFound: Int = 0, source: Int = 0,
        skipped: Boolean = false, runs: Int = 1, error: String? = null, took: Long = 60_000, network: Boolean = false,
    ) = RunHistory.Entry(id, sync, "Sync $sync", at, at + took, ok, added, removed, notFound, 0, source, skipped, runs, error ?: if (ok) null else "Failed $id", network)

    @Test fun aPeriodIsCountedDayByDay() {
        val entries = listOf(
            e("1", "a", now - hour, added = 5, removed = 1, source = 50),
            e("2", "a", now - 2 * hour, ok = false),
            e("3", "b", now - day, skipped = true, runs = 6, took = 5 * hour),
            e("4", "b", now - 2 * day, added = 2, source = 20),
            // Before the 7 days: not counted.
            e("5", "a", now - 8 * day, added = 100, source = 50),
        )
        val s = RunStats.compute(entries, syncs, now, utc, days = 7)
        assertFalse(s.weekly)
        assertEquals(7, s.buckets.size)
        assertEquals(LocalDate.of(2026, 12, 9), s.from)
        assertEquals(LocalDate.of(2026, 12, 15), s.to)
        assertEquals(listOf(0, 0, 0, 0, 1, 6, 2), s.buckets.map { it.runs })
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 1), s.buckets.map { it.failed })
        assertEquals(listOf(0, 0, 0, 0, 0, 6, 0), s.buckets.map { it.skipped })
        assertEquals(listOf(0, 0, 0, 0, 2, 0, 5), s.buckets.map { it.added })
        assertEquals(9, s.runs); assertEquals(8, s.ok); assertEquals(1, s.failed); assertEquals(6, s.skipped)
        assertEquals(7, s.added); assertEquals(1, s.removed)
        assertEquals(8.0 / 9, s.successRate!!, 1e-9)
        assertEquals(entries.minOf { it.started }, s.since)
        // Nothing at all: no rate, nothing failing.
        val empty = RunStats.compute(emptyList(), syncs, now, utc)
        assertEquals(30, empty.buckets.size)
        assertNull(empty.successRate)
        assertNull(empty.notFoundRate)
        assertTrue(empty.failing.isEmpty())
        assertEquals(0, empty.since)
    }

    @Test fun notFoundIsHowEachDayEnds() {
        val d = { n: Int -> now - n * day }
        val entries = listOf(
            // Before the period: where "a" stands when it begins.
            e("a0", "a", d(9), notFound = 20, source = 100),
            e("a1", "a", d(5), notFound = 10, source = 100),
            // Skipped runs read nothing: the run before still says what is not found.
            e("a2", "a", d(4), skipped = true, runs = 3),
            e("b1", "b", d(3), notFound = 0, source = 50),
            // A run that failed before reading the source neither.
            e("a3", "a", d(2), ok = false),
            e("a4", "a", d(1), notFound = 5, source = 100),
        )
        val s = RunStats.compute(entries, syncs, now, utc, days = 7)
        assertEquals(listOf(20, 10, 10, 10, 10, 5, 5), s.buckets.map { it.notFound })
        assertEquals(listOf(100, 100, 100, 150, 150, 150, 150), s.buckets.map { it.sourceTracks })
        assertEquals(5.0 / 150, s.notFoundRate!!, 1e-9)
        assertEquals(0.2, s.buckets[0].notFoundRate!!, 1e-9)
        // One sync: its own line.
        val a = RunStats.compute(entries, syncs, now, utc, days = 7, sync = "a")
        assertEquals(listOf(20, 10, 10, 10, 10, 5, 5), a.buckets.map { it.notFound })
        assertEquals(listOf(100, 100, 100, 100, 100, 100, 100), a.buckets.map { it.sourceTracks })
        assertEquals(listOf("a"), a.syncs.map { it.id })
        // A sync nobody has: nothing.
        assertTrue(RunStats.compute(entries, syncs, now, utc, days = 7, sync = "zz").buckets.all { it.notFoundRate == null })
    }

    @Test fun aDeletedSyncCountsUntilItsLastRun() {
        val entries = listOf(
            e("c1", "c", now - 3 * day, notFound = 3, source = 30),
            e("a1", "a", now - 5 * day, notFound = 1, source = 10),
        )
        val s = RunStats.compute(entries, syncs, now, utc, days = 7)
        assertEquals(listOf(0, 1, 1, 4, 1, 1, 1), s.buckets.map { it.notFound })
        assertEquals(listOf(0, 10, 10, 40, 10, 10, 10), s.buckets.map { it.sourceTracks })
        val c = s.syncs.single { it.id == "c" }
        assertFalse(c.exists)
        assertEquals("Sync c", c.name)
        // The syncs there are come first, in their order, even without a run.
        assertEquals(listOf("a", "b", "c"), s.syncs.map { it.id })
        assertEquals(0, s.syncs[1].runs)
    }

    @Test fun eachSyncAndTheOnesThatFailMost() {
        val entries = listOf(
            e("a5", "a", now - 1 * hour, ok = false, error = "Spotify refused the request", network = true),
            e("a4", "a", now - 2 * hour, ok = false),
            e("a3", "a", now - 3 * hour, added = 4, notFound = 2, source = 40, took = 30_000),
            e("a2", "a", now - 4 * hour, skipped = true, runs = 5, took = 4 * hour),
            e("a1", "a", now - 40 * day, ok = false),
            e("b2", "b", now - 5 * hour, ok = false),
            e("b1", "b", now - 6 * hour, added = 1, removed = 2, source = 10, took = 90_000),
            e("c1", "c", now - 7 * hour, ok = false),
            e("c0", "c", now - 8 * hour, ok = false),
            e("c00", "c", now - 9 * hour, ok = false),
        )
        val s = RunStats.compute(entries, syncs, now, utc, days = 30)
        val a = s.syncs.first { it.id == "a" }
        // In the period: a1 is older than 30 days.
        assertEquals(8, a.runs); assertEquals(2, a.failed); assertEquals(5, a.skipped); assertEquals(4, a.added)
        assertEquals(0.25, a.failureRate!!, 1e-9)
        assertEquals(2, a.failingRuns)
        assertEquals("Spotify refused the request", a.lastError)
        assertEquals(now - hour + 60_000, a.lastFailure)
        assertEquals(now - 3 * hour + 30_000, a.lastOk)
        assertEquals(now - hour + 60_000, a.lastRun)
        assertEquals(2, a.notFound); assertEquals(40, a.sourceTracks); assertEquals(0.05, a.notFoundRate!!, 1e-9)
        // Skipped runs are left out of the time a run takes.
        assertEquals((60_000L + 60_000L + 30_000L) / 3, a.averageMs)
        // The deleted sync failed most: 3 of 3, failing still.
        assertEquals(listOf("c", "a", "b"), s.failing.map { it.id })
        val c = s.failing.first()
        assertEquals(3, c.failingRuns)
        assertEquals(0L, c.lastOk)
        val b = s.syncs.first { it.id == "b" }
        assertEquals(1, b.failingRuns)
        assertEquals(0.5, b.failureRate!!, 1e-9)
    }

    @Test fun longPeriodsAreCountedWeekByWeek() {
        val entries = listOf(e("1", "a", now - 10 * day, added = 3), e("2", "a", now, added = 1), e("3", "a", now - 400 * day, added = 9))
        val s = RunStats.compute(entries, syncs, now, utc, days = 365)
        assertTrue(s.weekly)
        assertEquals(52, s.buckets.size)
        assertEquals(s.to.minusDays(52 * 7 - 1), s.from)
        assertTrue(s.buckets.all { it.to == it.from.plusDays(6) })
        assertEquals(s.to, s.buckets.last().to)
        // 10 days ago is in the week before this one.
        assertEquals(3, s.buckets[50].added)
        assertEquals(1, s.buckets[51].added)
        assertEquals(4, s.added)
        // 90 days are still days; more than the history keeps is what it keeps.
        assertEquals(90, RunStats.compute(entries, syncs, now, utc, days = 90).buckets.size)
        assertEquals(RunHistory.KEEP_DAYS, RunStats.compute(entries, syncs, now, utc, days = 5000).days)
    }

    @Test fun daysFollowTheServersTimeZone() {
        // Summer time ends in Rome on Sunday 25 October 2026: that day has 25 hours.
        val rome = ZoneId.of("Europe/Rome")
        val at = { y: Int, m: Int, d: Int, h: Int, min: Int -> ZonedDateTime.of(y, m, d, h, min, 0, 0, rome).toInstant().toEpochMilli() }
        val entries = listOf(
            e("1", "a", at(2026, 10, 25, 0, 30), added = 1),
            e("2", "a", at(2026, 10, 25, 23, 30), added = 2),
            e("3", "a", at(2026, 10, 26, 0, 15), added = 4),
        )
        val s = RunStats.compute(entries, syncs, at(2026, 10, 27, 9, 0), rome, days = 3)
        assertEquals(listOf(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 10, 26), LocalDate.of(2026, 10, 27)), s.buckets.map { it.from })
        assertEquals(listOf(3, 4, 0), s.buckets.map { it.added })
        // In UTC the last run of the 25th is already the 25th's 22:30, and the first is the 24th's 22:30.
        val inUtc = RunStats.compute(entries, syncs, at(2026, 10, 27, 9, 0), utc, days = 4)
        assertEquals(listOf(1, 6, 0, 0), inUtc.buckets.map { it.added })
    }
}
