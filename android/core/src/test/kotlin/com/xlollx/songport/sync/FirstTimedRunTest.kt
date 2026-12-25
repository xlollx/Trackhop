package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SavedSchedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The first run of a sync at a time of day: from when its time counts ([SyncJob.timedFrom]), so that
 * the time comes at all, and a sync from before that was noted starts at its next time, not at once.
 */
class FirstTimedRunTest {
    @get:Rule val tmp = TemporaryFolder()
    private val rome = ZoneId.of("Europe/Rome")
    private fun t(s: String, zone: ZoneId = rome) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), zone).toInstant().toEpochMilli()
    private val base = SyncJob(id = "j", name = "j", source = PlaylistRef("a", "p"), target = PlaylistRef("b", "q"))
    private val daily = Timing.apply(base, 1440, "07:30", emptyList())
    private val noon = t("2026-11-03T12:00")

    // ------------------------------------------------------------ when it is due

    @Test fun aSyncThatNeverRanIsDueAtItsFirstTimeSinceItWasMade() {
        val j = daily.copy(timedFrom = noon)
        assertEquals(t("2026-11-04T07:30"), Timing.nextRun(j, noon, rome))
        assertFalse(Timing.isDue(j, t("2026-11-04T07:29"), rome))
        assertTrue(Timing.isDue(j, t("2026-11-04T07:30"), rome))
        assertTrue("the phone looks every quarter of an hour", Timing.isDue(j, t("2026-11-04T07:44"), rome))
        assertTrue("off at its time: once it is on again", Timing.isDue(j, t("2026-11-06T18:00"), rome))
        // Once it ran, its last run counts and nothing else.
        assertFalse(Timing.isDue(j.copy(lastRunEpoch = t("2026-11-04T07:30")), t("2026-11-04T07:45"), rome))
    }

    @Test fun onChosenDaysTheFirstOfThem() {
        // Tuesday noon: Saturday at 09:00.
        val j = Timing.apply(base, 10080, "09:00", listOf(6)).copy(timedFrom = noon)
        assertFalse(Timing.isDue(j, t("2026-11-04T09:01"), rome))
        assertTrue(Timing.isDue(j, t("2026-11-07T09:00"), rome))
    }

    @Test fun withoutTheMomentItWaitsAsBefore() {
        // A sync of 2.4.6 not looked at yet, and one whose moment is ahead of a clock set back.
        for (from in listOf(0L, -5L, t("2027-01-01T00:00"))) {
            val j = daily.copy(timedFrom = from)
            assertEquals(t("2026-11-04T07:30"), Timing.nextRun(j, noon, rome))
            assertFalse(Timing.isDue(j, t("2026-11-04T07:31"), rome))
        }
        // By interval nothing changes: due at once, whatever the moment says.
        assertTrue(Timing.isDue(Timing.apply(base, 180, null, emptyList()).copy(timedFrom = noon), noon, rome))
    }

    @Test fun acrossTheChangesOfTheHour() {
        // Italy, 29 March 2026: 02:30 does not exist, it is 03:30 that day; 25 October: 02:30 comes twice, the first counts.
        val night = Timing.apply(base, 1440, "02:30", emptyList())
        val spring = night.copy(timedFrom = t("2026-03-28T12:00"))
        assertFalse(Timing.isDue(spring, t("2026-03-29T01:59"), rome))
        assertTrue(Timing.isDue(spring, t("2026-03-29T03:30"), rome))
        val autumn = night.copy(timedFrom = t("2026-10-24T12:00"))
        val first = t("2026-10-25T01:30") + 3_600_000L
        assertFalse(Timing.isDue(autumn, first - 60_000, rome))
        assertTrue(Timing.isDue(autumn, first, rome))
        assertFalse("not again an hour later", Timing.isDue(autumn.copy(lastRunEpoch = first), first + 3_600_000L, rome))
        // The time of day stays the clock's: 07:30 the day after either change.
        assertEquals(t("2026-03-29T07:30"), Timing.nextRun(daily.copy(timedFrom = t("2026-03-28T12:00")), t("2026-03-28T13:00"), rome))
        assertEquals(t("2026-10-25T07:30"), Timing.nextRun(daily.copy(timedFrom = t("2026-10-24T12:00")), t("2026-10-24T13:00"), rome))
    }

    @Test fun inAnotherTimeZoneItsTimeIsTheOneThere() {
        // Made in Rome at noon, then the phone lands in New York (06:00 there): 07:30 there, the same day.
        val ny = ZoneId.of("America/New_York")
        val j = daily.copy(timedFrom = noon)
        assertFalse(Timing.isDue(j, t("2026-11-03T07:29", ny), ny))
        assertTrue(Timing.isDue(j, t("2026-11-03T07:30", ny), ny))
        // And to Tokyo, where 07:30 of that day had passed: the next morning there.
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(t("2026-11-04T07:30", tokyo), Timing.nextRun(j, noon, tokyo))
    }

    // ------------------------------------------------------------ the moment, noted by the store

    private var now = noon
    private fun store(dir: File = tmp.newFolder()) = FileStore(dir).also { it.clock = { now } }
    private fun FileStore.from(id: String = "j") = job(id)!!.timedFrom

    @Test fun aNewSyncCountsFromNowWhateverItBrings() {
        val s = store()
        s.upsertJob(daily.copy(timedFrom = t("2026-01-01T00:00")))
        assertEquals("a moment from elsewhere is not taken", noon, s.from())
        s.upsertJob(Timing.apply(base.copy(id = "hours"), 180, null, emptyList()))
        s.upsertJob(base.copy(id = "manual"))
        s.upsertJob(daily.copy(id = "off", enabled = false))
        s.upsertJob(daily.copy(id = "ran", lastRunEpoch = noon - 1000, timedFrom = 7))
        for (id in listOf("hours", "manual", "off", "ran")) assertEquals(id, 0L, s.from(id))
    }

    @Test fun itStaysThroughOtherChangesAndStartsAgainWithANewTimeOrTurnedOn() {
        val s = store()
        s.upsertJob(daily)
        now = noon + 60_000
        s.changeJob("j") { it.copy(name = "Other", favorite = true, wifiOnly = true) }
        // A screen that saves the sync as it had read it, before the moment was noted.
        s.upsertJob(daily.copy(name = "Saved"))
        s.upsertJob(base.copy(id = "another"))
        assertEquals(noon, s.from())
        s.changeJob("j") { Timing.apply(it, 1440, "08:00", emptyList()) }
        assertEquals(now, s.from())
        now += 60_000
        s.changeJob("j") { Timing.apply(it, 10080, "08:00", listOf(2)) }
        assertEquals(now, s.from())
        s.changeJob("j") { it.copy(enabled = false) }
        assertEquals(0L, s.from())
        now += 60_000
        s.changeJob("j") { it.copy(enabled = true) }
        assertEquals(now, s.from())
        s.addReport(SyncReport("r", "j", "j", now + 5, 0))
        assertEquals("it ran: its last run counts", 0L, s.from())
    }

    @Test fun aSavedScheduleEditedCountsFromTheEdit() {
        val s = store()
        s.update { Schedules.save(it, SavedSchedule("m", "Morning", 1440, "07:30")) }
        s.upsertJob(daily.copy(scheduleId = "m"))
        now += 60_000
        s.update { Schedules.save(it, SavedSchedule("m", "Early", 1440, "07:30")) }
        assertEquals("only its name", noon, s.from())
        s.update { Schedules.save(it, SavedSchedule("m", "Early", 1440, "06:00")) }
        assertEquals("06:00", s.job("j")!!.at)
        assertEquals(now, s.from())
    }

    @Test fun aClockSetBackStartsTheCountAgain() {
        val s = store()
        s.upsertJob(daily)
        now = noon - 40L * 86_400_000
        s.armTimed()
        assertEquals(now, s.from())
    }

    // ------------------------------------------------------------ files of 2.4.6, and back to it

    /** [d] as 2.4.6 writes it: without the field it does not know. */
    private fun of246(d: StoreData) = json.encodeToString(StoreData.serializer(), d).replace(Regex(""","timedFrom":-?\d+"""), "").also { assertFalse("timedFrom" in it) }

    @Test fun oldSyncsAreReadAsTheyAreAndCountFromTheFirstLook() {
        val dir = tmp.newFolder()
        val old = StoreData(jobs = listOf(daily, daily.copy(id = "ran", lastRunEpoch = noon - 3_600_000), Timing.apply(base.copy(id = "hours"), 180, null, emptyList())))
        File(dir, "store.json").writeText(of246(old))
        val s = store(dir)
        assertEquals("reading changes nothing", old.jobs, s.data.jobs)
        s.armTimed()
        assertEquals(listOf(noon, 0L, 0L), s.data.jobs.map { it.timedFrom })
        val armed = s.data
        now += 60_000
        s.armTimed()
        assertSame("nothing left to note, nothing written", armed, s.data)
        // Kept across a restart: a time that passes while Trackhop is off is not lost.
        s.flush()
        assertEquals(noon, store(dir).from())
    }

    @Test fun goneBackTo246AndForthItStartsAtItsNextTime() {
        val dir = tmp.newFolder()
        store(dir).apply { upsertJob(daily); flush() }
        val written = File(dir, "store.json").readText()
        // What 2.4.6 reads leaves out what it does not know, and it writes the rest as it was.
        File(dir, "store.json").writeText(of246(json.decodeFromString(StoreData.serializer(), written)))
        now += 30L * 86_400_000
        val s = store(dir)
        assertEquals(daily, s.job("j"))
        s.armTimed()
        assertEquals(now, s.from())
    }
}
