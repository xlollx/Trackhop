package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The quarter-hour wakes of a sync at a time of day ([SyncWorker]), at made-up moments: the first run
 * comes at its time by itself, without a run by hand before (it never did up to 2.4.6).
 */
class TimedWakeTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun t(s: String) = LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private var now = t("2026-11-03T12:00")
    private fun sync(id: String, at: String = "07:30", days: List<Int> = emptyList(), every: Int = 1440) =
        Timing.apply(SyncJob(id, id, PlaylistRef("spotify", "p"), PlaylistRef("deezer", "q")), every, at, days)

    private fun open(dir: File) = FileStore(dir).also { it.clock = { now } }

    /** WorkManager's wakes from now to [until], every quarter of an hour: when each sync ran. */
    private fun wakes(store: FileStore, until: String): List<Pair<String, String>> {
        val ran = ArrayList<Pair<String, String>>()
        while (now <= t(until)) {
            for (id in store.data.jobs.map { it.id }) if (SyncWorker.hasWork(store, id, now)) {
                ran += id to java.time.Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDateTime().toString()
                store.addReport(SyncReport("r-$id-$now", id, id, now, 0))
            }
            now += 15 * 60_000L
        }
        return ran
    }

    @Test fun aNewSyncRunsAtItsTimeEveryDay() {
        val store = open(tmp.newFolder())
        store.upsertJob(sync("daily"))
        store.upsertJob(sync("saturday", "09:10", listOf(6), 10080))
        assertEquals(
            listOf("daily" to "2026-11-04T07:30", "daily" to "2026-11-05T07:30", "daily" to "2026-11-06T07:30", "daily" to "2026-11-07T07:30", "saturday" to "2026-11-07T09:15"),
            wakes(store, "2026-11-07T23:00"),
        )
    }

    @Test fun syncsFromBeforeTheUpdateStartAtTheirNextTimeNotAllAtOnce() {
        val dir = tmp.newFolder()
        val old = StoreData(jobs = listOf(sync("morning"), sync("evening", "18:00"), sync("noon", "11:59")))
        File(dir, "store.json").writeText(json.encodeToString(StoreData.serializer(), old).replace(Regex(""","timedFrom":\d+"""), ""))
        assertEquals(
            listOf("evening" to "2026-11-03T18:00", "morning" to "2026-11-04T07:30", "noon" to "2026-11-04T12:00"),
            wakes(open(dir), "2026-11-04T12:00"),
        )
    }

    @Test fun aPhoneOffAtTheTimeRunsItOnceWhenItIsOn() {
        val dir = tmp.newFolder()
        open(dir).apply { upsertJob(sync("daily")); flush() }
        now = t("2026-11-04T10:07")
        assertEquals(listOf("daily" to "2026-11-04T10:07"), wakes(open(dir), "2026-11-04T23:00"))
    }

    @Test fun syncsByIntervalAreNotAskedForTheTime() {
        val store = open(tmp.newFolder())
        store.upsertJob(Timing.apply(sync("hours"), 180, null, emptyList()).copy(lastRunEpoch = now))
        assertTrue("WorkManager's own period counts", SyncWorker.hasWork(store, "hours", now))
    }
}
