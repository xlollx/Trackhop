package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.DailyStop
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.RadioSource
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.shared.SharedProvider
import com.xlollx.songport.update.ReviewPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Keep it up to date on its own?": once per sync, after the first run by hand that went well, of a
 * sync with no schedule; never on the occasion of the Play review prompt.
 */
class ScheduleOfferTest {
    private val now = 1_800_000_000_000L
    private val never = ReviewPolicy.State(lastAskedMs = 0, done = false)

    private fun job(id: String = "j1", block: (SyncJob) -> SyncJob = { it }) =
        block(SyncJob(id, "Sync $id", PlaylistRef("spotify", "p$id", "Source $id"), PlaylistRef("ytm", "q$id", "Target $id")))

    /** A run that went well; [n] makes its id (and so its place) its own. */
    private fun ran(jobId: String = "j1", n: Int = 1, block: (SyncReport) -> SyncReport = { it }) =
        block(SyncReport(id = "r$jobId-$n", jobId = jobId, jobName = "Sync $jobId", startedEpoch = n * 1000L, durationMs = 5, sourceCount = 40, added = 40))

    /** The store as a run leaves it: the report on top and the sync pointing at it, as FileStore.addReport does. */
    private fun ended(d: StoreData, report: SyncReport): StoreData = d.copy(
        reports = listOf(report) + d.reports.filter { it.id != report.id },
        jobs = d.jobs.map { if (it.id == report.jobId) it.copy(lastRunEpoch = report.startedEpoch, lastReportId = report.id) else it },
    )

    private fun armed(d: StoreData, report: SyncReport, byHand: Boolean = true): Boolean {
        val after = ScheduleOffer.after(ended(d, report), report, byHand)
        return after.scheduleOffer == report.id
    }

    private val start = StoreData(jobs = listOf(job()))

    // ----------------------------------------------------------------------------------- when it is made

    @Test fun afterTheFirstRunByHandThatWentWell() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        assertEquals(r.id, d.scheduleOffer)
        assertEquals("j1", ScheduleOffer.open(d)?.id)
        // Asked is only said when it is answered: the card is there until then.
        assertTrue(d.scheduleOffered.isEmpty())
    }

    @Test fun neverAfterARunTheScheduleMade() {
        assertFalse("a scheduled run, Sync all or a batch is not a run by hand", armed(start, ran(), byHand = false))
    }

    @Test fun neverAfterARunThatDidNotGoWell() {
        val bad = mapOf<String, (SyncReport) -> SyncReport>(
            "failed" to { r -> r.copy(error = "boom") },
            "no internet" to { r -> r.copy(error = "offline", netError = "OFFLINE") },
            "still running" to { r -> r.copy(partial = true) },
            "nothing read, nothing written" to { r -> r.copy(sourceCount = 0, added = 0) },
            "an empty source" to { r -> r.copy(sourceCount = 0, added = 0, sourceEmpty = true) },
            "stopped before writing (target much smaller)" to { r -> r.copy(targetShrunkFrom = 80) },
            "stopped before writing (no copy of the target)" to { r -> r.copy(copyFailed = true) },
            "went ahead without the copy" to { r -> r.copy(copyWarning = "no copy") },
            "removals held back" to { r -> r.copy(heldBack = 12) },
            "the search was interrupted" to { r -> r.copy(searchInterrupted = true) },
            "the target did not take some" to { r -> r.copy(notAdded = listOf("A – B")) },
        )
        for ((what, make) in bad) assertFalse(what, armed(start, ran(block = make)))
        // Songs not found are normal, and so are notes and tracks to double-check.
        assertTrue(armed(start, ran { it.copy(unmatched = listOf("X – Y"), reviewTracks = emptyList(), notes = listOf("note")) }))
    }

    /** As YouTube's limit of the day leaves it: 100 songs copied, the rest goes on by itself (DailyResume). */
    private val byTheLimit: (SyncReport) -> SyncReport = { it.copy(added = 100, searchInterrupted = true, dailyStop = DailyStop("youtube", 9_000L)) }

    @Test fun aRunStoppedByTheDaysLimitWentWellSoFar() {
        val first = ran(n = 1, block = byTheLimit)
        assertTrue(armed(start, first))
        assertFalse("nothing copied yet", armed(start, ran { byTheLimit(it).copy(added = 0) }))
        assertFalse("removals held back", armed(start, ran { byTheLimit(it).copy(heldBack = 3) }))
        // Not answered: the card is there after each day's run, and after the last one.
        var d = ScheduleOffer.after(ended(start, first), first, byHand = true)
        for (last in listOf(ran(n = 2, block = byTheLimit), ran(n = 3, block = byTheLimit), ran(n = 4, block = byTheLimit), ran(n = 5))) {
            d = ScheduleOffer.after(ended(d, last), last, byHand = false)
            assertEquals(last.id, d.scheduleOffer)
            assertEquals("j1", ScheduleOffer.open(d)?.id)
        }
        // From there on as any other: the next run ends it.
        d = ScheduleOffer.after(ended(d, ran(n = 6)), ran(n = 6), byHand = false)
        assertNull(d.scheduleOffer)
        assertEquals(setOf("j1"), d.scheduleOffered)
    }

    @Test fun answeredDuringTheCopyItIsNotAskedAgain() {
        val first = ran(n = 1, block = byTheLimit)
        var d = ScheduleOffer.after(ended(start, first), first, byHand = true)
        d = ScheduleOffer.answered(d, "j1")
        for (last in listOf(ran(n = 2, block = byTheLimit), ran(n = 3))) d = ScheduleOffer.after(ended(d, last), last, byHand = false)
        assertNull(d.scheduleOffer)
        // Nor after a day that failed.
        d = ScheduleOffer.after(ended(start, first), first, byHand = true)
        val failed = ran(n = 2) { it.copy(error = "boom") }
        d = ScheduleOffer.after(ended(d, failed), failed, byHand = false)
        assertNull(d.scheduleOffer)
    }

    @Test fun neverForASyncThatHasASchedule() {
        val scheduled = listOf<(SyncJob) -> SyncJob>(
            { it.copy(everyMinutes = 1440, at = "09:00") },
            { it.copy(everyMinutes = 60) },
            { it.copy(days = listOf(6), at = "09:00") },
            { it.copy(schedule = Schedule.DAILY) },
            { it.copy(schedule = Schedule.WEEKLY) },
            { it.copy(everyMinutes = 1440, at = "07:30", scheduleId = "s-1") },
        )
        for (make in scheduled) assertFalse(armed(StoreData(jobs = listOf(job(block = make))), ran()))
        // "Manual only", however it was written, is a sync with no schedule.
        assertTrue(armed(StoreData(jobs = listOf(job { it.copy(everyMinutes = 0) })), ran()))
        assertTrue(armed(StoreData(jobs = listOf(job { it.copy(schedule = Schedule.MANUAL) })), ran()))
    }

    @Test fun neverForASyncThatIsNotKeptUpToDateByASchedule() {
        val others = mapOf<String, (SyncJob) -> SyncJob>(
            "a one-off transfer" to { j -> j.copy(oneOff = true) },
            "a radio" to { j -> j.copy(radio = RadioSource("Station", "https://example.org/stream")) },
            "the stars of a library" to { j -> j.copy(starsOnly = true) },
            "a playlist the AI wrote" to { j -> j.copy(aiPrompt = "road trip") },
            "a two-way pair's half" to { j -> j.copy(twin = true, linkedJobId = "j2") },
            "a two-way pair" to { j -> j.copy(linkedJobId = "j2") },
            "a shared playlist" to { j -> j.copy(target = PlaylistRef(SharedProvider.ID, "g1", "Group")) },
            "a file kept here" to { j -> j.copy(source = PlaylistRef(LocalFilesProvider.serviceId, "pl", "Imported")) },
            "a sync that is off" to { j -> j.copy(enabled = false) },
        )
        for ((what, make) in others) assertFalse(what, armed(StoreData(jobs = listOf(job(block = make))), ran()))
        // A file as the target (a backup of a playlist) is kept up to date as any.
        assertTrue(armed(StoreData(jobs = listOf(job { it.copy(target = PlaylistRef(LocalFilesProvider.serviceId, "pl", "Backup")) })), ran()))
        // One handed over to the user's own server runs there, not here.
        val handed = start.copy(handedOver = mapOf("j1" to HandedOver("srv-1", 1L)))
        assertFalse(armed(handed, ran()))
    }

    @Test fun onlyTheFirstRunThatWentWell() {
        val earlier = ran(n = 1)
        val d = ended(start, earlier)
        // Its second good run is not the first one.
        assertFalse(armed(d, ran(n = 2)))
        // After a failure, the good run is.
        val failed = ran(n = 1) { it.copy(error = "boom") }
        assertTrue(armed(ended(start, failed), ran(n = 2)))
        // A run of another sync does not count against this one.
        assertTrue(armed(ended(start.copy(jobs = start.jobs + job("j2")), ran("j2")), ran("j1")))
        // An empty source that was read is not yet a run that went well: the next one with songs is.
        val empty = ran(n = 1) { it.copy(sourceCount = 0, added = 0, sourceEmpty = true) }
        assertTrue(armed(ended(start, empty), ran(n = 2)))
    }

    @Test fun onceForEachSync() {
        val r = ran()
        val opened = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val answered = ScheduleOffer.answered(opened, "j1")
        assertNull(answered.scheduleOffer)
        assertEquals(setOf("j1"), answered.scheduleOffered)
        assertNull(ScheduleOffer.open(answered))
        // Never again, whatever runs follow: not even after a failure and a new good run.
        val failed = ScheduleOffer.after(ended(answered, ran(n = 2) { it.copy(error = "boom") }), ran(n = 2) { it.copy(error = "boom") }, byHand = true)
        assertFalse(armed(failed, ran(n = 3)))
    }

    // ----------------------------------------------------------------------- the review prompt's own count

    @Test fun neverOnTheOccasionOfTheReviewPrompt() {
        // From 1 run on record up to a few more than the review waits for: wherever the offer is made, the review is not due then.
        for (runs in 1..ReviewPolicy.GOOD_RUNS + 3) {
            val others = (1 until runs).map { ran("old", it) }
            val d = StoreData(jobs = listOf(job("old"), job("j1")), reports = others)
            val r = ran("j1", 1)
            val after = ScheduleOffer.after(ended(d, r), r, byHand = true)
            val reports = ended(d, r).reports
            val offered = after.scheduleOffer != null
            val reviewDue = ReviewPolicy.due(reports, never, now)
            assertEquals("$runs runs on record: the review's turn", runs >= ReviewPolicy.GOOD_RUNS, reviewDue)
            assertFalse("$runs runs on record: not both on one occasion", offered && reviewDue)
            assertEquals("$runs runs on record", runs < ReviewPolicy.GOOD_RUNS, offered)
        }
    }

    @Test fun theReviewCountIsTheReportsOnRecordThatAreNotPartial() {
        // Partial reports (a run in progress) are not runs for the review either: they do not count here.
        val others = (1 until ReviewPolicy.GOOD_RUNS - 1).map { ran("old", it) } + ran("old", 99) { it.copy(partial = true) }
        val d = StoreData(jobs = listOf(job("old"), job("j1")), reports = others)
        assertTrue(armed(d, ran("j1", 1)))
        // One more finished run on record, and it is the review's turn, not the offer's.
        val full = d.copy(reports = d.reports + ran("old", 50))
        assertFalse(armed(full, ran("j1", 1)))
    }

    @Test fun anOpenCardGoesBeforeTheReviewCanBeDue() {
        val r = ran()
        var d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        assertNotNull(ScheduleOffer.open(d))
        // Runs of other syncs end meanwhile, up to the number the review waits for.
        d = d.copy(jobs = d.jobs + job("j2"))
        for (n in 1 until ReviewPolicy.GOOD_RUNS) d = d.copy(reports = d.reports + ran("j2", n))
        assertNull("the card is not there when the review may be asked", ScheduleOffer.open(d))
    }

    // ------------------------------------------------------------------------------------ the card's life

    @Test fun theCardEndsWithTheSyncsNextRun() {
        val r = ran(n = 1)
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        assertNotNull(ScheduleOffer.open(d))
        // Any later run of that sync: the moment has passed, and the sync is not asked again.
        val next = ran(n = 2)
        val later = ScheduleOffer.after(ended(d, next), next, byHand = true)
        assertNull(later.scheduleOffer)
        assertNull(ScheduleOffer.open(later))
        assertEquals(setOf("j1"), later.scheduleOffered)
    }

    @Test fun theCardEndsWhenTheSyncIsScheduledAnotherWay() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val byHand = d.copy(jobs = d.jobs.map { Timing.apply(it, 360, null, emptyList()) })
        assertNull(ScheduleOffer.open(byHand))
        val off = d.copy(jobs = d.jobs.map { it.copy(enabled = false) })
        assertNull(ScheduleOffer.open(off))
    }

    @Test fun theCardGoesWithTheSync() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val gone = FileStore.withoutJob(d, "j1")
        assertNull(ScheduleOffer.open(gone))
        assertNull(gone.scheduleOffer)
        val answered = FileStore.withoutJob(ScheduleOffer.answered(d, "j1"), "j1")
        assertTrue(answered.scheduleOffered.isEmpty())
    }

    @Test fun aNewOffersTakesTheOpenOnesPlace() {
        val a = ran("j1")
        val two = StoreData(jobs = listOf(job("j1"), job("j2")))
        val first = ScheduleOffer.after(ended(two, a), a, byHand = true)
        val b = ran("j2")
        val second = ScheduleOffer.after(ended(first, b), b, byHand = true)
        assertEquals(b.id, second.scheduleOffer)
        assertEquals("j2", ScheduleOffer.open(second)?.id)
        // The first had its turn: it is not asked again.
        assertEquals(setOf("j1"), second.scheduleOffered)
    }

    @Test fun aFailedRunOfAnotherSyncLeavesTheCardAlone() {
        val a = ran("j1")
        val two = StoreData(jobs = listOf(job("j1"), job("j2")))
        val first = ScheduleOffer.after(ended(two, a), a, byHand = true)
        val b = ran("j2") { it.copy(error = "boom") }
        val second = ScheduleOffer.after(ended(first, b), b, byHand = true)
        assertEquals(a.id, second.scheduleOffer)
        assertEquals("j1", ScheduleOffer.open(second)?.id)
        // A scheduled run ending meanwhile does not take it either.
        val c = ran("j2", 2)
        val third = ScheduleOffer.after(ended(second, c), c, byHand = false)
        assertEquals("j1", ScheduleOffer.open(third)?.id)
    }

    @Test fun nothingChangesWhenNothingIsDue() {
        // The worker asks after every run: the same data back means no write.
        val r = ran()
        val d = ended(start, r)
        assertSame(d, ScheduleOffer.after(d, r, byHand = false))
        val failed = ran(n = 2) { it.copy(error = "boom") }
        val e = ended(d, failed)
        assertSame(e, ScheduleOffer.after(e, failed, byHand = true))
    }

    // ---------------------------------------------------------------------------------------- answering

    @Test fun everyDaySchedulesItAt0900AndClosesTheOffer() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val set = ScheduleOffer.accepted(d, "j1", ScheduleOffer.DAILY, weekday = 3)
        val j = set.jobs.single()
        assertTrue(Timing.scheduled(j))
        assertEquals(1440, Timing.interval(j))
        assertEquals("09:00", j.at)
        assertTrue(j.days.isEmpty())
        assertNull(set.scheduleOffer)
        assertEquals(setOf("j1"), set.scheduleOffered)
        assertNull(ScheduleOffer.open(set))
    }

    @Test fun everyWeekSchedulesItOnTodaysWeekday() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val set = ScheduleOffer.accepted(d, "j1", ScheduleOffer.WEEKLY, weekday = 6)
        val j = set.jobs.single()
        assertTrue(Timing.scheduled(j))
        assertEquals(10080, Timing.interval(j))
        assertEquals(listOf(6), j.days)
        assertEquals("09:00", j.at)
        assertNull(set.scheduleOffer)
        assertEquals(setOf("j1"), set.scheduleOffered)
        // The sync runs by the same rule the editor's own timing gives it (a time of day, so it wakes at that time).
        assertTrue(Timing.timed(j))
    }

    @Test fun noThanksOnlyClosesIt() {
        val r = ran()
        val d = ScheduleOffer.after(ended(start, r), r, byHand = true)
        val no = ScheduleOffer.answered(d, "j1")
        assertEquals(d.jobs, no.jobs)
        assertNull(no.scheduleOffer)
        assertEquals(setOf("j1"), no.scheduleOffered)
    }

    // ------------------------------------------------------------------------------------- in the store

    @Test fun theWorkersCallWritesOnlyWhenItOpensTheOffer() {
        val store = FileStore(java.nio.file.Files.createTempDirectory("schedule-offer").toFile())
        store.upsertJob(job())
        val ran = ran()
        store.addReport(ran)
        // Not by hand: nothing is armed.
        ScheduleOffer.offer(store, ran, byHand = false)
        assertNull(store.data.scheduleOffer)
        // By hand: the card is there, from the store, with no other state to keep.
        ScheduleOffer.offer(store, ran, byHand = true)
        assertEquals(ran.id, store.data.scheduleOffer)
        assertEquals("j1", ScheduleOffer.open(store.data)?.id)
        store.flush()
    }
}
