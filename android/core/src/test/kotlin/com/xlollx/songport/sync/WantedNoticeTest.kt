package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** "N new songs missing on <server>": only what a run newly puts on the Missing on my server list is news. */
class WantedNoticeTest {
    private val store = FileStore(Files.createTempDirectory("wantednotice").toFile())
    private val t0 = 1_780_000_000_000L
    private val day = 86_400_000L
    private val toServer = SyncJob("a", "Sync a", PlaylistRef("spotify", "p", "From"), PlaylistRef("jellyfin", "t", "To"))
    private val toStreaming = SyncJob("s", "Sync s", PlaylistRef("spotify", "p", "From"), PlaylistRef("deezer", "t", "To"))

    private fun t(n: Int) = Track("sp$n", "Song $n", listOf("Band $n"))
    private fun run(job: SyncJob, at: Long, vararg missing: Track) =
        SyncReport("r-${job.id}-$at", job.id, job.name, at, 1000, sourceCount = 10, unmatched = missing.map { it.toString() }, unmatchedTracks = missing.toList())
    private fun put(reports: List<SyncReport>) = store.update { d -> d.copy(jobs = listOf(toServer, toStreaming), reports = reports.sortedByDescending { it.startedEpoch }) }

    @Test fun onlyWhatTheRunAddedToTheListIsNews() {
        put(listOf(run(toServer, t0, t(1), t(2))))
        // The first look ever: all of it is old news.
        assertTrue(Wanted.refresh(store, now = t0).isEmpty())
        put(listOf(run(toServer, t0 + day, t(1), t(2), t(3), t(4))))
        val news = WantedNotice.of(toServer, Wanted.refresh(store, now = t0 + day))
        assertEquals(WantedNotice.Notice(2, "a", "jellyfin"), news)
        // The same misses again: nothing new, no notice.
        put(listOf(run(toServer, t0 + 2 * day, t(1), t(2), t(3), t(4))))
        assertNull(WantedNotice.of(toServer, Wanted.refresh(store, now = t0 + 2 * day)))
        // Fewer missing: nothing new either.
        put(listOf(run(toServer, t0 + 3 * day, t(1))))
        assertNull(WantedNotice.of(toServer, Wanted.refresh(store, now = t0 + 3 * day)))
    }

    @Test fun aSongAnotherSyncAlreadyMissedIsNotNews() {
        val other = toServer.copy(id = "b", name = "Sync b")
        store.update { it.copy(jobs = listOf(toServer, other)) }
        put0(run(toServer, t0, t(1)))
        Wanted.refresh(store, now = t0)
        store.update { d -> d.copy(jobs = listOf(toServer, other), reports = listOf(run(other, t0 + day, t(1), t(9)), run(toServer, t0, t(1)))) }
        val news = Wanted.refresh(store, now = t0 + day)
        // Song 1 was on the list already; only song 9 is new, and it is "b"'s.
        assertEquals(1, news.size)
        assertEquals(WantedNotice.Notice(1, "b", "jellyfin"), WantedNotice.of(other, news))
        assertNull(WantedNotice.of(toServer, news))
    }

    private fun put0(r: SyncReport) = store.update { d -> d.copy(reports = listOf(r)) }

    @Test fun aSyncToAStreamingServiceHasNoNotice() {
        put(listOf(run(toServer, t0, t(1))))
        Wanted.refresh(store, now = t0)
        put(listOf(run(toServer, t0 + day, t(1), t(2))))
        val news = Wanted.refresh(store, now = t0 + day)
        assertNull(WantedNotice.of(toStreaming, news))
    }

    @Test fun itFollowsTheNotificationSettingsAndOnlyTellsScheduledRuns() {
        assertTrue(WantedNotice.enabled(Settings(), scheduled = true))
        assertFalse(WantedNotice.enabled(Settings(), scheduled = false))
        assertFalse(WantedNotice.enabled(Settings(notifyWanted = false), scheduled = true))
        assertFalse(WantedNotice.enabled(Settings(notifyOnSync = false), scheduled = true))
    }
}
