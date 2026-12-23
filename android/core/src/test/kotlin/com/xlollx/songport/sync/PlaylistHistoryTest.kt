package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The versions of a playlist noted as it is read, and the time machine over them, the copies and the backups. */
class PlaylistHistoryTest {
    private lateinit var env: ContractEnv
    private lateinit var svc: MemoryService
    private val day = 24 * 60 * 60_000L
    private val now = 1_800_000_000_000L

    private fun t(n: Int, id: String = "s$n") = Track(id = id, title = "Song number $n", artists = listOf("Band $n"), album = "Album", durationMs = 200_000L + n * 5_000)

    @Before fun setUp() {
        env = ContractEnv()
        svc = object : MemoryService("svc") {
            override val supportsLikedSongs = true
            override val supportsLikedTarget = true
        }
        Providers.testDoubles = listOf(svc)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun note(at: Long, vararg songs: Int) = PlaylistHistory.record(env, svc, "p", "Mine", songs.map { t(it) }, at)
    private fun ids(m: List<Track>) = m.map { it.id }

    @Test fun everyVersionComesBackAsItWasInItsOrder() {
        val lists = listOf(
            intArrayOf(1, 2, 3, 4, 5), intArrayOf(9, 1, 2, 3, 4, 5), intArrayOf(9, 1, 3, 5), intArrayOf(5, 3, 1, 9),
            intArrayOf(20, 21, 22), intArrayOf(5, 5, 3, 20, 5), intArrayOf(1, 2, 3, 4, 5, 20, 21, 22),
        )
        lists.forEachIndexed { i, l -> note(now + i * 1000, *l) }
        val v = PlaylistHistory.versions(env, "svc", "p")
        assertEquals(lists.map { l -> l.map { "s$it" } }, v.map { ids(it.second) })
        assertEquals("Song number 21", v[4].second[1].title)
        assertEquals(PlaylistHistory.Version(now + 1000, 6, came = 1, went = 0), PlaylistHistory.head(env, "svc", "p")!!.versions[1])
        assertEquals(2, PlaylistHistory.head(env, "svc", "p")!!.versions[2].went)
    }

    @Test fun anUnchangedPlaylistWritesNothing() {
        note(now, 1, 2, 3)
        val f = PlaylistHistory.dir(env).listFiles()!!.first { it.name.endsWith(".gz") }
        f.setLastModified(1000)
        note(now + day, 1, 2, 3)
        assertEquals(1000, f.lastModified())
        assertEquals(1, PlaylistHistory.versions(env, "svc", "p").size)
    }

    @Test fun onlyTheDifferencesTakeRoom() {
        val songs = (1..3000).map { t(it) }
        PlaylistHistory.record(env, svc, "p", "Mine", songs, now)
        val one = PlaylistHistory.bytes(env)
        (1..30).forEach { i -> PlaylistHistory.record(env, svc, "p", "Mine", (1..i).map { t(9000 + it) } + songs.drop(i), now + i * 1000L) }
        assertEquals(31, PlaylistHistory.versions(env, "svc", "p").size)
        assertTrue("${PlaylistHistory.bytes(env)} for 31 versions, $one for one", PlaylistHistory.bytes(env) < one * 13 / 10)
    }

    @Test fun olderVersionsThinOutAndTheStateAtTheStartOfTheSpanStays() {
        // Four changes a day for 200 days.
        (0 until 800).map { i -> (now - 200 * day + i * day / 4) to listOf(t(i)) }.let { all ->
            val kept = PlaylistHistory.thin(all, now, 90)
            assertEquals(all.last(), kept.last())
            assertTrue("the last two days whole", all.takeLast(7).all { it in kept })
            val month = kept.filter { it.first in (now - 29 * day)..(now - 3 * day) }
            assertTrue("one a day: ${month.size}", month.size in 25..27)
            val older = kept.filter { it.first < now - 31 * day }
            assertTrue("one a week: ${older.size}", older.size in 8..10)
            assertTrue("what it was 90 days ago is known", kept.first().first <= now - 90 * day + 7 * day)
        }
        // Unchanged for a year, then changed today: how it was all that time is not lost.
        val still = listOf(now - 400 * day to listOf(t(1)), now to listOf(t(2)))
        assertEquals(still, PlaylistHistory.thin(still, now, 30))
        assertEquals(1, PlaylistHistory.thin(listOf(now - 400 * day to listOf(t(1)), now - 100 * day to listOf(t(2))), now, 30).size)
    }

    @Test fun pastTheRoomItHasTheBiggestPlaylistsOldestVersionsGoFirst() {
        (1..8).forEach { i -> PlaylistHistory.record(env, svc, "big", "Big", (1..400).map { t(it + i * 400) }, now + i) }
        note(now, 1, 2); note(now + 1, 1, 2, 3)
        val full = PlaylistHistory.bytes(env)
        PlaylistHistory.maxBytes = full / 2
        try { note(now + 2, 1, 2, 3, 4) } finally { PlaylistHistory.maxBytes = PlaylistHistory.MAX_BYTES }
        val big = PlaylistHistory.versions(env, "svc", "big")
        assertTrue("${big.size}", big.size in 1..4)
        assertEquals("the newest stays", now + 8, big.last().first)
        assertEquals(big.map { it.first }, PlaylistHistory.head(env, "svc", "big")!!.versions.map { it.at })
        assertEquals(3, PlaylistHistory.versions(env, "svc", "p").size)
    }

    @Test fun anEmptyListingIsBelievedOnlyADayLater() {
        note(now, 1, 2, 3)
        note(now + 1000)
        note(now + 60 * 60_000L)
        assertEquals(1, PlaylistHistory.versions(env, "svc", "p").size)
        note(now + 2 * 60 * 60_000L, 1, 2, 3)
        note(now + 30 * 60 * 60_000L)
        assertEquals("back in between: it starts again", 1, PlaylistHistory.versions(env, "svc", "p").size)
        note(now + 60 * 60 * 60_000L)
        assertEquals(listOf(3, 0), PlaylistHistory.head(env, "svc", "p")!!.versions.map { it.count })
    }

    @Test fun offKeepsNothingAndFilesAreNotFollowed() {
        note(now, 7)
        PlaylistHistory.setDays(env, 0)
        note(now, 1)
        assertTrue(PlaylistHistory.all(env).isEmpty())
        PlaylistHistory.setDays(env, 30)
        PlaylistHistory.record(env, LocalFilesProvider, "p", "File", listOf(t(1)), now)
        assertTrue(PlaylistHistory.all(env).isEmpty())
        note(now, 1)
        assertEquals("Mine", PlaylistHistory.all(env).single().name)
        PlaylistHistory.clear(env)
        assertTrue(PlaylistHistory.all(env).isEmpty())
    }

    @Test fun firstSeenTellsWhatWasThereFromWhatCame() {
        note(now, 1, 2); note(now + day, 1, 2, 3); note(now + 2 * day, 1, 3); note(now + 3 * day, 1, 2, 3)
        val s = PlaylistHistory.firstSeen(env, "svc", "p")!!
        assertEquals(now, s.since)
        assertTrue(s.wasThere("s1"))
        assertNull(s.at["s1"])
        assertEquals(now + day, s.at["s3"])
        assertEquals("left and came back", now + 3 * day, s.at["s2"])
    }

    @Test fun aSyncNotesBothSidesAndADamagedFileIsNoError() = runBlocking {
        svc.lists["p"] = mutableListOf(t(1), t(2))
        svc.lists["t"] = mutableListOf(t(1))
        val job = SyncJob(id = "j", name = "J", source = PlaylistRef("svc", "p", "Mine"), target = PlaylistRef("svc", "t", "Other")).also { env.store.upsertJob(it) }
        assertNull(SyncEngine(env).run(job).error)
        assertEquals(setOf("Mine" to 2, "Other" to 1), PlaylistHistory.all(env).map { it.name to it.newest!!.count }.toSet())
        PlaylistHistory.dir(env).listFiles()!!.forEach { it.writeText("broken") }
        svc.lists["p"]!! += t(3)
        assertNull(SyncEngine(env).run(job).error)
        assertEquals(listOf(3), PlaylistHistory.versions(env, "svc", "p").map { it.second.size })
    }

    /** A listing the service counts longer than it gives is not how the playlist was. */
    @Test fun aShortListingIsNotAVersion() = runBlocking {
        val short = object : MemoryService("short") {
            override fun leftOut(playlistId: String) = 5
        }
        Providers.testDoubles = listOf(svc, short)
        short.lists["p"] = mutableListOf(t(1), t(2)); svc.lists["t"] = mutableListOf()
        svc.catalogue += t(1); svc.catalogue += t(2)
        val job = SyncJob(id = "j", name = "J", source = PlaylistRef("short", "p", "Mine"), target = PlaylistRef("svc", "t", "Other"), mirrorRemovals = true).also { env.store.upsertJob(it) }
        assertNull(SyncEngine(env).run(job).error)
        assertNull(PlaylistHistory.head(env, "short", "p"))
        assertNotNull(PlaylistHistory.head(env, "svc", "t"))
    }

    // ------------------------------------------------------------------ the time machine

    private fun moments() = TimeMachine.moments(env, svc, "p", "Mine")

    @Test fun theCopiesAndBackupsAlreadyThereAreMomentsToo() = runBlocking {
        svc.lists["p"] = mutableListOf(t(1), t(2), t(3))
        DestinationCopies.take(env, svc, "before", now)
        PlaylistHistory.clear(env)
        LocalFilesProvider.writeBackup(env, LibraryTools.backupService(svc), "Mine", listOf(t(1), t(2)), emptySet(), now - 10 * day)
        LocalFilesProvider.writeBackup(env, LibraryTools.backupService(svc), "Mine too", listOf(t(8)), emptySet(), now - 9 * day)
        note(now + day, 1, 3)
        // The same songs again, from another place: one line, not two.
        LocalFilesProvider.writeBackup(env, LibraryTools.backupService(svc), "Mine", listOf(t(1), t(3)), emptySet(), now + 2 * day)
        val m = moments()
        assertEquals(listOf(TimeMachine.From.SEEN, TimeMachine.From.COPY, TimeMachine.From.BACKUP), m.map { it.from })
        assertEquals(listOf(2, 3, 2), m.map { it.count })
        assertEquals(listOf(0 to 1, 1 to 0, 0 to 0), m.map { it.came to it.went })
    }

    private fun plan(id: Int, name: String = "Mine") = runBlocking { TimeMachine.plan(env, svc, "p", name, moments()[id]) }

    @Test fun onlyTheSongsThatLeftComeBack() = runBlocking {
        note(now, 1, 2, 3, 4)
        svc.lists["p"] = mutableListOf(t(1), t(9), t(3))
        val p = plan(0)
        assertEquals(listOf("s2", "s4"), ids(p.missing))
        assertEquals(listOf("s9"), ids(p.extra))
        val r = TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING)
        assertEquals(2 to 0, r.added to r.removed)
        assertEquals(listOf("s1", "s9", "s3", "s2", "s4"), ids(svc.lists["p"]!!))
    }

    @Test fun theWholePlaylistGoesBackAndForthAgain() = runBlocking {
        val ordered = object : MemoryService("svc") {
            override val canReorder = true
            override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        }
        svc = ordered
        Providers.testDoubles = listOf(svc)
        note(now, 1, 2, 3, 4)
        svc.lists["p"] = mutableListOf(t(9), t(3), t(1))
        TimeMachine.restore(env, svc, plan(0), TimeMachine.How.EXACT).let { assertEquals(emptyList<String>(), it.failed); assertEquals(1, it.removed) }
        assertEquals(listOf("s1", "s2", "s3", "s4"), ids(svc.lists["p"]!!))
        // How it was before going back is a version of its own.
        val before = moments().first { it.count == 3 }
        TimeMachine.restore(env, svc, TimeMachine.plan(env, svc, "p", "Mine", before), TimeMachine.How.EXACT)
        assertEquals(listOf("s9", "s3", "s1"), ids(svc.lists["p"]!!))
    }

    @Test fun nothingIsTakenOutWhenLittleCouldBePutBack() = runBlocking {
        note(now, 1, 2, 3, 4)
        svc.lists["p"] = mutableListOf(t(8), t(9))
        svc.refuseIds = setOf("s1", "s2", "s3")
        val r = TimeMachine.restore(env, svc, plan(0), TimeMachine.How.EXACT)
        assertEquals(1 to 0, r.added to r.removed)
        assertEquals(4, r.failed.size)
        assertEquals(listOf("s8", "s9", "s4"), ids(svc.lists["p"]!!))
    }

    @Test fun aServiceThatStopsPartWayGetsNoSongTwiceAndLosesNone() = runBlocking {
        PlaylistHistory.record(env, svc, "p", "Mine", (1..120).map { t(it) }, now)
        svc.lists["p"] = mutableListOf(t(500), t(501))
        svc.limitAfter = 70
        val r = TimeMachine.restore(env, svc, plan(0), TimeMachine.How.EXACT)
        assertEquals("most is back, so the two that came since go", 70, r.added)
        assertEquals(50, r.failed.size)
        assertEquals((1..70).map { "s$it" }.toSet(), ids(svc.lists["p"]!!).toSet())
        assertEquals("the rest was not asked for", 2, svc.addCalls)
    }

    @Test fun anEmptyVersionNeverEmptiesThePlaylist() = runBlocking {
        note(now)
        svc.lists["p"] = mutableListOf(t(1), t(2))
        assertTrue(TimeMachine.plan(env, svc, "p", "Mine", moments().last()).ways.isEmpty())
    }

    @Test fun aPlaylistGoneFromTheServiceIsMadeAgain() = runBlocking {
        note(now, 1, 2)
        svc.lists["other"] = mutableListOf()
        val p = plan(0)
        assertTrue(p.gone)
        assertEquals(setOf(TimeMachine.How.COPY), p.ways)
        val r = TimeMachine.restore(env, svc, p, TimeMachine.How.COPY)
        assertEquals(listOf("s1", "s2"), ids(svc.lists[r.playlistId]!!))
        assertEquals(DestinationCopies.copyName("Mine", now), r.name)
    }

    @Test fun aBackupsSongsAreFoundByNameAndTheOthersAreNamed() = runBlocking {
        LocalFilesProvider.writeBackup(env, LibraryTools.backupService(svc), "Mine", listOf(t(1), t(2), t(3), t(4)), emptySet(), now - day)
        note(now, 1, 2)
        svc.lists["p"] = mutableListOf(t(1))
        svc.catalogue += t(3)
        val p = TimeMachine.plan(env, svc, "p", "Mine", moments().last())
        assertEquals(TimeMachine.From.BACKUP, p.moment.from)
        val r = TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING)
        assertEquals(listOf("s1", "s2", "s3"), ids(svc.lists["p"]!!))
        assertEquals(listOf(t(4).toString()), r.failed)
    }

    @Test fun aMirrorThatWouldUndoItIsNamed() {
        note(now, 1, 2)
        svc.lists["p"] = mutableListOf(t(1))
        val j = SyncJob(id = "j", name = "The mirror", source = PlaylistRef("svc", "x"), target = PlaylistRef("svc", "p"), mirrorRemovals = true)
        env.store.upsertJob(j)
        env.store.upsertJob(j.copy(id = "k", name = "Adds only", mirrorRemovals = false))
        assertEquals(listOf("The mirror"), plan(0).undoneBy)
    }

    @Test fun likedSongsComeBackWithTheOldestFirst() = runBlocking {
        PlaylistHistory.record(env, svc, MusicProvider.LIKED_ID, "Liked", listOf(t(1), t(2), t(3)), now)
        svc.lists[MusicProvider.LIKED_ID] = mutableListOf(t(3))
        val m = TimeMachine.moments(env, svc, MusicProvider.LIKED_ID, "Liked").single()
        val p = TimeMachine.plan(env, svc, MusicProvider.LIKED_ID, "Liked", m)
        assertFalse(p.gone)
        TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING)
        assertEquals(listOf("s3", "s2", "s1"), ids(svc.lists[MusicProvider.LIKED_ID]!!))
    }

    @Test fun aServerThatGaveItsSongsNewIdsDidNotLoseThem() {
        note(now, 1, 2, 3)
        PlaylistHistory.record(env, svc, "p", "Mine", listOf(t(1, "x1"), t(2, "x2"), t(3, "x3"), t(4, "x4")), now + day)
        assertEquals(PlaylistHistory.Version(now + day, 4, came = 1, went = 0), PlaylistHistory.head(env, "svc", "p")!!.newest)
    }

    @Test fun aFailedReadingOfTheServiceIsSaid() {
        note(now, 1)
        svc.lists["p"] = mutableListOf(t(1))
        val m = moments()[0]
        svc.failure = ProviderException("down")
        assertEquals("down", runCatching { runBlocking { TimeMachine.plan(env, svc, "p", "Mine", m) } }.exceptionOrNull()?.message)
    }
}
