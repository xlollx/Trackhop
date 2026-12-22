package com.xlollx.songport.notify

import com.xlollx.songport.data.Settings
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.ScheduleOffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the question about notifications follows a sync, and whom an update takes as asked already. */
class NotificationAskRulesTest {
    private fun report(ok: Boolean = true, partial: Boolean = false, empty: Boolean = false) =
        SyncReport(id = "r", jobId = "j", jobName = "Road Trip", startedEpoch = 1, durationMs = 1, sourceCount = 8, error = if (ok) null else "no", partial = partial, sourceEmpty = empty)

    private fun ran(vararg r: SyncReport, on: Boolean = true) = StoreData(settings = Settings(notifyOnSync = on), reports = r.toList())

    private fun due(d: StoreData, allowed: Boolean = false, refused: Boolean = false, done: Boolean = false) =
        NotificationAskRules.afterRun(d, allowed, refused, done)

    @Test fun theFirstRunThatWentWellAsks() {
        assertFalse("nothing has run", due(StoreData()))
        assertFalse("a failure is not the moment", due(ran(report(ok = false))))
        assertFalse("still going", due(ran(report(partial = true))))
        assertFalse("it did nothing", due(ran(report(empty = true))))
        assertTrue(due(ran(report())))
        assertTrue("a failure, then a good run", due(ran(report(), report(ok = false))))
    }

    @Test fun nobodyIsAskedTwiceNorForNothing() {
        assertFalse("allowed, or an older Android", due(ran(report()), allowed = true))
        assertFalse("answered No", due(ran(report()), refused = true))
        assertFalse("asked before, or Not now", due(ran(report()), done = true))
        assertFalse("switched off in the app", due(ran(report(), on = false)))
    }

    @Test fun anUpdateDoesNotAskWhoWasAskedByTheVersionBefore() {
        val job = SyncJob("j", "Road Trip", PlaylistRef("spotify", "a", "A"), PlaylistRef("deezer", "b", "B"))
        assertFalse("a fresh install", NotificationAskRules.askedByOlder(StoreData()))
        assertFalse("a sync never run nor scheduled", NotificationAskRules.askedByOlder(StoreData(jobs = listOf(job))))
        assertTrue("it ran, well or not", NotificationAskRules.askedByOlder(ran(report(ok = false))))
        val scheduled = ScheduleOffer.accepted(StoreData(jobs = listOf(job)), "j", ScheduleOffer.DAILY, 1)
        assertTrue("a schedule", NotificationAskRules.askedByOlder(scheduled))
    }
}
