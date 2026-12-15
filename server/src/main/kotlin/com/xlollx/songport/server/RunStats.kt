package com.xlollx.songport.server

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Tools › Statistics' numbers, worked out from the run history ([RunHistory]): a period's runs day by
 * day (week by week beyond [WEEKS_AFTER_DAYS] days), each sync's, the syncs that fail most. It is given
 * the lines, the syncs and the time, so the page, the API and the tests all get the same.
 */
internal object RunStats {
    const val DEFAULT_DAYS = 30
    /** The periods the page offers; the API takes any from 1 to [RunHistory.KEEP_DAYS] days. */
    val PERIODS = listOf(7, 30, 90, 365)
    /** Longer periods are counted week by week (the last 7 days, the 7 before…): a bar a day would be too thin. */
    const val WEEKS_AFTER_DAYS = 92
    /** How many syncs "Fail most often" lists. */
    const val FAILING_MAX = 5

    /**
     * One day, or one week: [from] to [to], both included. [runs] to [removed] count the runs that
     * started in it; [notFound] of [sourceTracks] is the state at its end: for each sync, its latest
     * run that read its source (a skipped run, which reads nothing, leaves the one before in place).
     */
    class Bucket(val from: LocalDate, val to: LocalDate) {
        var runs = 0
        var ok = 0
        var failed = 0
        var skipped = 0
        var added = 0
        var removed = 0
        var notFound = 0
        var sourceTracks = 0
        val notFoundRate: Double? get() = rate(notFound, sourceTracks)
    }

    /**
     * One sync: [runs] to [removed] in the period; the latest run, the latest that ended well or failed,
     * the failures in a row and what is not found now are its latest, whenever that was.
     */
    class SyncLine(val id: String, val name: String, val exists: Boolean) {
        var runs = 0
        var ok = 0
        var failed = 0
        var skipped = 0
        var added = 0
        var removed = 0
        var lastRun = 0L
        var lastOk = 0L
        var lastFailure = 0L
        var lastError: String? = null
        /** Failed runs in a row up to the latest: 0 when the latest ended well. */
        var failingRuns = 0
        /** Its latest run that read the source: the tracks it could not find, of how many, and the matches it left to check. */
        var notFound = 0
        var sourceTracks = 0
        var toReview = 0
        internal var timedMs = 0L
        internal var timed = 0
        val failureRate: Double? get() = if (runs > 0) failed.toDouble() / runs else null
        val notFoundRate: Double? get() = rate(notFound, sourceTracks)
        /** The average time of the period's runs that did something (a skipped run takes a moment). */
        val averageMs: Long? get() = if (timed > 0) timedMs / timed else null
    }

    class Result(
        val days: Int,
        val from: LocalDate,
        val to: LocalDate,
        val weekly: Boolean,
        val buckets: List<Bucket>,
        /** The syncs there are (in their order), then deleted ones that ran in the period. */
        val syncs: List<SyncLine>,
        /** The oldest line of the history (epoch ms), 0 when there is none: nothing before it is known. */
        val since: Long,
    ) {
        val runs: Int get() = buckets.sumOf { it.runs }
        val ok: Int get() = buckets.sumOf { it.ok }
        val failed: Int get() = buckets.sumOf { it.failed }
        val skipped: Int get() = buckets.sumOf { it.skipped }
        val added: Int get() = buckets.sumOf { it.added }
        val removed: Int get() = buckets.sumOf { it.removed }
        /** Runs that ended well, of all (skipped ones too); null without runs. */
        val successRate: Double? get() = if (runs > 0) ok.toDouble() / runs else null
        /** Not found now: the last bucket's state. */
        val notFound: Int get() = buckets.lastOrNull()?.notFound ?: 0
        val sourceTracks: Int get() = buckets.lastOrNull()?.sourceTracks ?: 0
        val notFoundRate: Double? get() = rate(notFound, sourceTracks)
        /** The syncs with failed runs in the period, the most failures first. */
        val failing: List<SyncLine> get() = syncs.filter { it.failed > 0 }
            .sortedWith(compareByDescending<SyncLine> { it.failed }.thenByDescending { it.failureRate ?: 0.0 }.thenByDescending { it.lastFailure })
            .take(FAILING_MAX)
    }

    /**
     * The period of [days] days up to [now]'s day in [zone], for [sync] (an id) or all syncs. [syncs]
     * are the syncs there are, as (id, name), in their order.
     */
    fun compute(
        entries: List<RunHistory.Entry>,
        syncs: List<Pair<String, String>>,
        now: Long,
        zone: ZoneId,
        days: Int = DEFAULT_DAYS,
        sync: String? = null,
    ): Result {
        val period = days.coerceIn(1, RunHistory.KEEP_DAYS)
        val weekly = period > WEEKS_AFTER_DAYS
        val size = if (weekly) 7L else 1L
        val count = if (weekly) period / 7 else period
        val to = day(now, zone)
        val from = to.minusDays(count * size - 1)
        val buckets = (0 until count).map { i -> from.plusDays(i * size).let { Bucket(it, it.plusDays(size - 1)) } }
        fun bucketOf(at: Long): Bucket? = day(at, zone).takeIf { !it.isBefore(from) && !it.isAfter(to) }
            ?.let { buckets[((it.toEpochDay() - from.toEpochDay()) / size).toInt()] }

        val mine = entries.filter { sync == null || it.sync == sync }.sortedByDescending { it.started }
        val bySync = mine.groupBy { it.sync }
        val known = syncs.map { it.first }.toSet()
        val lines = LinkedHashMap<String, SyncLine>()
        syncs.filter { sync == null || it.first == sync }.forEach { (id, name) -> lines[id] = SyncLine(id, name, exists = true) }

        for (e in mine) {
            val b = bucketOf(e.started) ?: continue
            val l = lines.getOrPut(e.sync) { SyncLine(e.sync, e.name, exists = false) }
            b.runs += e.runs; l.runs += e.runs
            if (e.ok) { b.ok += e.runs; l.ok += e.runs } else { b.failed += e.runs; l.failed += e.runs }
            if (e.skipped) { b.skipped += e.runs; l.skipped += e.runs } else { l.timedMs += e.durationMs; l.timed++ }
            b.added += e.added; l.added += e.added
            b.removed += e.removed; l.removed += e.removed
        }
        for (l in lines.values) {
            val own = bySync[l.id].orEmpty()
            own.firstOrNull()?.let { l.lastRun = it.ended }
            own.firstOrNull { it.ok }?.let { l.lastOk = it.ended }
            own.firstOrNull { !it.ok }?.let { l.lastFailure = it.ended; l.lastError = it.error }
            l.failingRuns = own.takeWhile { !it.ok }.size
            own.firstOrNull { it.sourceTracks > 0 }?.let { l.notFound = it.notFound; l.sourceTracks = it.sourceTracks; l.toReview = it.toReview }
        }

        // Not found at the end of each bucket: each sync's latest run that had read its source by then.
        // A deleted sync counts up to the bucket of its last run, not after.
        val starts = buckets.map { it.from.atStartOfDay(zone).toInstant().toEpochMilli() }
        val ends = buckets.map { it.to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
        for ((id, own) in bySync) {
            val reads = own.filter { it.sourceTracks > 0 }.sortedBy { it.started }
            if (reads.isEmpty()) continue
            val last = if (id in known) Long.MAX_VALUE else own.first().started
            var i = -1
            buckets.forEachIndexed { k, b ->
                if (starts[k] > last) return@forEachIndexed
                while (i + 1 < reads.size && reads[i + 1].started < ends[k]) i++
                val r = reads.getOrNull(i) ?: return@forEachIndexed
                b.notFound += r.notFound
                b.sourceTracks += r.sourceTracks
            }
        }
        return Result(period, from, to, weekly, buckets, lines.values.toList(), entries.minOfOrNull { it.started } ?: 0)
    }

    private fun day(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    private fun rate(part: Int, whole: Int): Double? = if (whole > 0) part.toDouble() / whole else null
}
