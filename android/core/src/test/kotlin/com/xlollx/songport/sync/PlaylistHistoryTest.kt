package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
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

    @After fun tearDown() { PlaylistHistory.maxBytes = null; Providers.testDoubles = emptyList() }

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

    /** A liked list counts videos deleted since, and lists the others: read whole all the same. The user's own files are not in its count. */
    @Test fun likedSongsOfWhichSomeAreDeletedAreKeptToo() = runBlocking {
        for ((deleted, files) in listOf(3 to 0, 0 to 3)) {
            val liked = object : MemoryService("liked") {
                override fun libraryEntries(ctx: Env, asTarget: Boolean): List<Playlist> = listOf(Playlist(MusicProvider.LIKED_ID, "Liked songs", 13))
                override suspend fun playlists(ctx: Env): List<Playlist> = emptyList()
                override fun stillCounted(playlistId: String): List<String> = List(deleted) { "gone$it" }
                override fun ownFiles(playlistId: String): List<OwnFile> = List(files) { OwnFile(OwnFiles.track("spotify:local:Band::Demo+$it:60", null, emptyList(), null, 0)!!, 0) }
            }
            liked.lists[MusicProvider.LIKED_ID] = (1..10).map { t(it) }.toMutableList()
            env = ContractEnv()
            LibraryTools.backupAll(env, liked)
            assertEquals("$deleted deleted, $files files", if (deleted > 0) 1 else 0, PlaylistHistory.versions(env, "liked", MusicProvider.LIKED_ID).size)
        }
    }

    @Test fun anUnchangedPlaylistWritesNothing() {
        note(now, 1, 2, 3)
        PlaylistHistory.settle()
        val f = PlaylistHistory.dir(env).listFiles()!!.first { it.name.endsWith(".gz") }
        f.setLastModified(1000)
        note(now + day, 1, 2, 3)
        PlaylistHistory.settle()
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
        try { note(now + 2, 1, 2, 3, 4); PlaylistHistory.settle() } finally { PlaylistHistory.maxBytes = null }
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

    /** The first dates of the rules start from the versions: what was there, what came, and what left for good and came back. */
    @Test fun theFirstDatesStartFromTheVersions() {
        note(now, 1, 2); note(now + day, 1, 2, 3); note(now + 2 * day, 1, 3); note(now + 3 * day, 1, 2, 3); note(now + 4 * day, 1, 2); note(now + 20 * day, 1, 2, 3)
        val b = SongDates.of(env, "svc", "p", (1..4).map { t(it) }, now + 21 * day, keep = false)
        assertEquals(now, b.since)
        assertEquals(0L to now, b.added(t(1)) to b.by(t(1)))
        assertEquals("missing for a day only", 0L to now, b.added(t(2)) to b.by(t(2)))
        assertEquals("gone for two weeks: added again", now + 20 * day, b.added(t(3)))
        assertEquals(now + 21 * day to null, b.added(t(4)) to b.by(t(4)))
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

    /** YouTube takes 50 units of the day's 10,000 for each move: the songs stay where they were added, and it is said. */
    @Test fun whereMovesCostQuotaTheOrderIsNotPutBackAndThatIsSaid() = runBlocking {
        var moves = 0
        svc = object : MemoryService("svc") {
            override val canReorder = true
            override val movesCostQuota = true
            override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { moves++ }
        }
        Providers.testDoubles = listOf(svc)
        note(now, 1, 2, 3, 4)
        svc.lists["p"] = mutableListOf(t(9), t(3), t(1))
        val r = TimeMachine.restore(env, svc, plan(0), TimeMachine.How.EXACT)
        assertEquals(listOf("time_machine_order_off"), r.failed.map { it.substringBefore('(') })
        assertEquals(listOf("s3", "s1", "s2", "s4") to 0, ids(svc.lists["p"]!!) to moves)
        svc.lists["p"] = mutableListOf(t(4), t(3), t(2), t(1))
        assertFalse("only the order differs: nothing to offer", TimeMachine.How.EXACT in TimeMachine.plan(env, svc, "p", "Mine", moments().last()).ways)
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

    // ------------------------------------------------------------------ what a service answers short (review of 23/12)

    private fun filled(n: Int) { PlaylistHistory.record(env, svc, "p", "Mine", (1..n).map { t(it) }, now); svc.lists["p"] = (1..n).map { t(it) }.toMutableList() }

    @Test fun aShortAnswerPutsNothingBackThatIsThere() = runBlocking {
        shrinkRereadMs = 0
        filled(100)
        svc.lists["p"]!!.removeAt(99)
        val m = moments().last()
        // Half of it, then the whole: read again before anything is said to have left.
        svc.shortReads += 50
        assertEquals(listOf("s100"), ids(TimeMachine.plan(env, svc, "p", "Mine", m).missing))
        val seen = PlaylistHistory.versions(env, "svc", "p").size
        for (short in listOf(50, 0)) {
            repeat(4) { svc.shortReads += short }
            val p = TimeMachine.plan(env, svc, "p", "Mine", m)
            assertEquals("time_machine_short(svc,$short,99)", p.problem)
            assertEquals("a copy touches nothing", setOf(TimeMachine.How.COPY), p.ways)
            svc.shortReads.clear()
        }
        assertEquals("a short answer is no version", seen, PlaylistHistory.versions(env, "svc", "p").size)
        assertEquals(99, svc.lists["p"]!!.size)
    }

    /** Apple Music, Synology, Lyrion and Mopidy do not say how many songs a playlist has: the last size known does. */
    @Test fun aServiceThatGivesNoCountIsReadAgainWhenItGivesLessThanBefore() = runBlocking {
        shrinkRereadMs = 0
        svc = object : MemoryService("svc") {
            override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, _) -> Playlist(id, id) }
        }
        Providers.testDoubles = listOf(svc)
        filled(100)
        svc.lists["p"]!!.removeAt(99)
        val m = moments().last()
        svc.shortReads += 50
        assertEquals("half, then the whole two times", listOf("s100"), ids(TimeMachine.plan(env, svc, "p", "Mine", m).missing))
        svc.shortReads += listOf(50, 70, 60)
        val p = TimeMachine.plan(env, svc, "p", "Mine", m)
        assertEquals("no two answers agree: nobody knows what is there", "time_machine_short(svc,60,99)", p.problem)
        assertEquals(setOf(TimeMachine.How.COPY), p.ways)
        // Fewer because the user took them off: the same twice, in whichever order.
        svc.lists["p"] = (1..60).map { t(it) }.toMutableList()
        assertEquals((61..100).map { "s$it" }, ids(TimeMachine.plan(env, svc, "p", "Mine", m).missing))
        // The page saw it whole; at the tap the service lists less, or as many as it was known to have and not yet all it has now.
        val page = TimeMachine.plan(env, svc, "p", "Mine", m)
        svc.shortReads += listOf(30, 40, 35)
        assertTrue(runCatching { TimeMachine.restore(env, svc, page, TimeMachine.How.MISSING) }.isFailure)
        svc.lists["p"]!! += (61..90).map { t(it) }
        svc.shortReads += 70
        assertEquals(10, TimeMachine.restore(env, svc, page, TimeMachine.How.MISSING).added)
        assertEquals((1..100).map { "s$it" }, ids(svc.lists["p"]!!))
    }

    /** The page was opened, then a sync put the songs back, or the service gives half of them: the tap adds none twice. */
    @Test fun whatIsWrittenIsWorkedOutAgainAtTheTap() = runBlocking {
        shrinkRereadMs = 0
        filled(40)
        svc.lists["p"] = (1..20).map { t(it) }.toMutableList()
        val p = TimeMachine.plan(env, svc, "p", "Mine", moments().last())
        assertEquals(20, p.missing.size)
        svc.lists["p"]!! += (21..38).map { t(it) }
        val r = TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING)
        assertEquals(2, r.added)
        assertEquals((1..40).map { "s$it" }, ids(svc.lists["p"]!!))
        assertEquals(0, TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING).added)
        repeat(4) { svc.shortReads += 10 }
        assertTrue(runCatching { TimeMachine.restore(env, svc, p, TimeMachine.How.EXACT) }.exceptionOrNull()?.message.orEmpty().startsWith("time_machine_short("))
        assertEquals(40, svc.lists["p"]!!.size)
    }

    /** Songs that came after the page said how many would go were never agreed to. */
    @Test fun onlyTheSongsThatWereShownAreTakenOut() = runBlocking {
        filled(4)
        svc.lists["p"]!! += t(50)
        val p = TimeMachine.plan(env, svc, "p", "Mine", moments().last())
        assertEquals(1, p.extra.size)
        svc.lists["p"]!! += t(51)
        val seen = p.shown
        assertFalse("a page that sends back what it showed is told apart", seen == TimeMachine.plan(env, svc, "p", "Mine", p.moment).shown)
        assertEquals(1, TimeMachine.restore(env, svc, p, TimeMachine.How.EXACT).removed)
        assertEquals(listOf("s1", "s2", "s3", "s4", "s51"), ids(svc.lists["p"]!!))
    }

    /** The block went in and only the answer was lost: one by one, its songs would go in twice. */
    @Test fun aLostAnswerDoublesNoSong() = runBlocking {
        shrinkRereadMs = 0
        val lossy = object : MemoryService("svc") {
            override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
                super.addTracks(ctx, playlistId, tracks)
                if (tracks.size > 1) throw java.io.IOException("timeout")
            }
        }
        svc = lossy; Providers.testDoubles = listOf(svc)
        filled(120)
        svc.lists["p"] = mutableListOf(t(1))
        val r = TimeMachine.restore(env, svc, plan(0), TimeMachine.How.MISSING)
        assertEquals(119, r.added)
        assertEquals((1..120).map { "s$it" }, ids(svc.lists["p"]!!))
    }

    /** The user's own files in a Spotify playlist: no service takes them back, so they are no part of a version. */
    @Test fun theUsersOwnFilesAreNeverKeptNorPutBack() = runBlocking {
        val own = (1..3).map { t(it, "spotify:local:Band:Album:Song+$it:200") }
        PlaylistHistory.record(env, svc, "p", "Mine", own + (1..4).map { t(it + 10) }, now)
        assertEquals(listOf("s11", "s12", "s13", "s14"), ids(PlaylistHistory.versions(env, "svc", "p").single().second))
        svc.lists["p"] = mutableListOf(t(11), t(12), t(13))
        DestinationCopies.take(env, svc, "before", now + 1)
        // A version of before this rule, or a backup, that holds them.
        val old = TimeMachine.Moment(now, TimeMachine.From.BACKUP, own + t(11) + t(14))
        val p = TimeMachine.plan(env, svc, "p", "Mine", old)
        assertEquals(listOf("s14"), ids(p.missing))
        TimeMachine.restore(env, svc, p, TimeMachine.How.MISSING)
        assertTrue(svc.lists["p"]!!.none { it.id.startsWith("spotify:local:") })
    }

    // ------------------------------------------------------------------ many playlists

    /** Two syncs writing two playlists while there is no more room waited for each other for ever. */
    @Test(timeout = 60_000) fun twoPlaylistsWrittenAtOnceOverTheRoomBothEnd() {
        PlaylistHistory.maxBytes = 45_000
        try {
            val both = listOf("a", "b").map { id ->
                Thread { for (i in 1..40) PlaylistHistory.record(env, svc, id, id, (1..300).map { t(it + i * 300) }, now + i) }.apply { isDaemon = true; start() }
            }
            both.forEach { it.join(40_000) }
            assertTrue("blocked", both.none { it.isAlive })
            PlaylistHistory.settle()
            assertTrue(PlaylistHistory.bytes(env) <= 45_000)
            assertEquals("the newest of both stays", listOf(now + 40, now + 40), PlaylistHistory.all(env).map { it.newest!!.at })
        } finally { PlaylistHistory.maxBytes = null }
    }

    /** What a change costs, counted in names cleaned up, which is nearly all the work: the old versions are not compared again. */
    @Test fun aChangeIsComparedOnceWhateverTheVersionsKept() {
        // The last changes of each day of a month and more, one song in ten different.
        for (d in 0 until 40) PlaylistHistory.record(env, svc, "p", "Mine", (1..1000).map { t(if (it % 10 == 0) it + d * 1000 else it) }, now + d * day)
        PlaylistHistory.settle()
        assertEquals(40, PlaylistHistory.versions(env, "svc", "p").size.let { if (it in 30..40) 40 else it })
        val was = SongSet.worked.get()
        PlaylistHistory.record(env, svc, "p", "Mine", (1..1000).map { t(if (it % 10 == 0) it + 50_000 else it) }, now + 40 * day)
        PlaylistHistory.settle()
        assertTrue("${SongSet.worked.get() - was} names", SongSet.worked.get() - was <= 1500)
        val v = PlaylistHistory.head(env, "svc", "p")!!.versions
        assertEquals(100 to 100, v.last().let { it.came to it.went })
        // Thinned out or not, each says what differs from the one before it.
        val all = PlaylistHistory.versions(env, "svc", "p")
        for (i in 1 until all.size) SongSet.difference(all[i - 1].second, all[i].second).let { assertEquals("$i", it.came.size to it.went.size, v[i].came to v[i].went) }
        val before = SongSet.worked.get()
        assertEquals(all.size, moments().size)
        assertTrue("the page: ${SongSet.worked.get() - before} names", SongSet.worked.get() - before <= 1000 + 41 * 100)
    }

    /** The sync only hands its listing over: a slow disk, or a long history, is not its time. */
    @Test fun whoReadsWaitsForWhatWasHandedOver() {
        for (i in 1..30) { note(now + i, *(1..i).toList().toIntArray()); assertEquals(i, PlaylistHistory.head(env, "svc", "p")!!.newest!!.count) }
        note(now + 40, 1); PlaylistHistory.setDays(env, 0)
        assertTrue("nothing comes back after it is turned off", PlaylistHistory.dir(env).listFiles().orEmpty().isEmpty())
    }

    @Test fun morePlaylistsThanFitAreSaidAndTheOthersKeepTheirPast() {
        PlaylistHistory.record(env, svc, "one", "one", (1..300).map { t(it) }, now); PlaylistHistory.settle()
        val one = PlaylistHistory.bytes(env)
        PlaylistHistory.clear(env)
        PlaylistHistory.maxBytes = one * 6
        for (round in 0 until 6) for (p in 1..12) PlaylistHistory.record(env, svc, "p$p", "P$p", (1..300).map { t(it + p * 1000 + if (it <= 30) round * 40_000 else 0) }, now + round * day)
        val room = PlaylistHistory.full(env)
        val kept = PlaylistHistory.all(env)
        assertTrue("${kept.size} followed", kept.size in 2..5)
        assertTrue(PlaylistHistory.bytes(env) <= one * 6 + 1000)
        assertEquals("the others are named", 12 - kept.size, room.refused.size)
        assertTrue(room.full)
        assertTrue("each with something to go back to: ${kept.map { it.versions.size }}", kept.all { it.versions.size >= 2 })
        // Room again: the others start.
        PlaylistHistory.maxBytes = null
        for (p in 1..12) PlaylistHistory.record(env, svc, "p$p", "P$p", listOf(t(p)), now + 7 * day)
        assertEquals(12, PlaylistHistory.all(env).size)
        assertTrue(PlaylistHistory.full(env).refused.isEmpty())
    }

    @Test fun aPlaylistThatLostItsOldVersionsForRoomSaysSo() {
        val t0 = System.currentTimeMillis()
        for (i in 1..8) PlaylistHistory.record(env, svc, "big", "Big", (1..400).map { t(it + i * 400) }, t0 - (9 - i) * day)
        assertFalse(PlaylistHistory.full(env).full)
        PlaylistHistory.maxBytes = PlaylistHistory.bytes(env) / 2
        PlaylistHistory.record(env, svc, "big", "Big", listOf(t(1)), t0)
        assertEquals(listOf("Big"), PlaylistHistory.full(env).cut)
        assertTrue(PlaylistHistory.cutShort(env, PlaylistHistory.head(env, "svc", "big")!!, t0))
        assertFalse("90 days later there is nothing missing", PlaylistHistory.cutShort(env, PlaylistHistory.head(env, "svc", "big")!!, t0 + 100 * day))
        // A year has more room than ninety days.
        PlaylistHistory.maxBytes = null
        val room = PlaylistHistory.room(env)
        PlaylistHistory.setDays(env, 365)
        assertTrue(PlaylistHistory.room(env) > room)
    }

    // ------------------------------------------------------------------ whose playlist it is, and who else uses it

    @Test fun somebodyElsesPlaylistIsOnlyCopied() = runBlocking {
        svc = object : MemoryService("svc") {
            override suspend fun playlists(ctx: Env) = super.playlists(ctx).map { it.copy(ownedByMe = false) }
        }
        Providers.testDoubles = listOf(svc)
        note(now, 1, 2)
        svc.lists["p"] = mutableListOf(t(1))
        assertEquals(setOf(TimeMachine.How.COPY), plan(0).ways)
    }

    /** Read by its link, it is not among the account's own: that is not "gone". */
    @Test fun aPlaylistReadByItsLinkIsNotGone() = runBlocking {
        svc = object : MemoryService("svc") {
            override val requiresAuth = true
            override suspend fun playlists(ctx: Env) = super.playlists(ctx).filter { it.id != "p" }
        }
        Providers.testDoubles = listOf(svc)
        note(now, 1, 2)
        svc.lists["p"] = mutableListOf(t(1))
        val p = plan(0)
        assertFalse(p.gone)
        assertEquals(listOf("s2") to setOf(TimeMachine.How.COPY), ids(p.missing) to p.ways)
        svc.lists.remove("p")
        assertTrue(TimeMachine.plan(env, svc, "p", "Mine", p.moment).gone)
    }

    @Test fun theOtherSyncsOfThePlaylistAreNamed() {
        note(now, 1, 2)
        svc.lists["p"] = mutableListOf(t(1), t(3))
        val here = PlaylistRef("svc", "p"); val x = PlaylistRef("svc", "x")
        env.store.upsertJob(SyncJob(id = "a", name = "Two ways", source = here, target = x, linkedJobId = "b", twoWayRemovals = true, mirrorRemovals = true))
        env.store.upsertJob(SyncJob(id = "b", name = "Two ways", source = x, target = here, linkedJobId = "a", twoWayRemovals = true, mirrorRemovals = true))
        env.store.upsertJob(SyncJob(id = "c", name = "Mirror of it", source = here, target = x, mirrorRemovals = true))
        env.store.upsertJob(SyncJob(id = "d", name = "Adds from it", source = here, target = x))
        env.store.upsertJob(SyncJob(id = "e", name = "Adds here", source = x, target = here))
        val p = plan(0)
        assertEquals(emptyList<String>(), p.undoneBy)
        assertEquals(setOf("Two ways", "Mirror of it", "Adds here"), p.others.toSet())
        assertTrue(p.kept)
        env.store.updateSettings { it.copy(historyDays = 0) }
        assertFalse("nothing will remember how it is now", runBlocking { TimeMachine.plan(env, svc, "p", "Mine", p.moment) }.kept)
    }

    @Test fun anotherAccountsLikesAreOnlyCopied() = runBlocking {
        var who = "anna"
        svc = object : MemoryService("svc") {
            override val supportsLikedSongs = true
            override val supportsLikedTarget = true
            override fun accountName(ctx: Env): String = who
        }
        Providers.testDoubles = listOf(svc)
        PlaylistHistory.record(env, svc, MusicProvider.LIKED_ID, "Liked", listOf(t(1), t(2)), now)
        PlaylistHistory.settle()
        who = "bruno"
        svc.lists[MusicProvider.LIKED_ID] = mutableListOf(t(9))
        val m = TimeMachine.moments(env, svc, MusicProvider.LIKED_ID, "Liked").single()
        assertEquals("anna", m.account)
        val p = TimeMachine.plan(env, svc, MusicProvider.LIKED_ID, "Liked", m)
        assertEquals("time_machine_account(anna)" to setOf(TimeMachine.How.COPY), p.problem to p.ways)
        who = "anna"
        assertTrue(TimeMachine.How.MISSING in TimeMachine.plan(env, svc, MusicProvider.LIKED_ID, "Liked", m).ways)
    }
}
