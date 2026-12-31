package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistFolder
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The whole account to another service: what is counted before, what is made, what comes later, and taking it back. */
class WholeAccountTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Account
    private lateinit var two: Account
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    class Account(id: String) : MemoryService(id) {
        val followed = HashSet<String>()
        var likes = true
        var albums = true
        val gone = ArrayList<String>()
        override val requiresAuth get() = true
        /** An id of its own for each one made, as the services give: a name says nothing of whose it is. */
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist {
            val id = "$serviceId-made-${lists.size}"
            lists[id] = ArrayList(); names[id] = name
            return Playlist(id, name, 0)
        }
        override val supportsLikedSongs get() = likes
        override val supportsLikedTarget get() = likes
        override val supportsAlbums get() = albums
        override val canRenamePlaylists get() = true
        /** How many songs the service says a playlist has, where that is not what it lists. */
        val whole = HashMap<String, Int>()
        var silent = false
        override suspend fun playlists(ctx: Env): List<Playlist> {
            if (silent) throw com.xlollx.songport.model.ProviderException("$serviceId does not answer")
            return super.playlists(ctx).map { it.copy(ownedByMe = it.id !in followed, trackCount = whole[it.id] ?: it.trackCount) }
        }
        override suspend fun deletePlaylist(ctx: Env, playlistId: String) { lists.remove(playlistId); gone += playlistId }
    }

    private fun songs(n: Int) = (1..n).map { Track(id = "s$it", title = "Song number $it", artists = listOf("Band $it")) }.toMutableList()

    @Before fun setUp() {
        env = ContractEnv(); FileStore.install(env.store)
        one = Account("one"); two = Account("two"); connected(env, one, two)
        one.lists["a"] = songs(3); one.lists["b"] = songs(4); one.lists["theirs"] = songs(9); one.followed += "theirs"
        two.catalogue += songs(4)
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun plan() = runBlocking { WholeAccount.plan(env, one, two) }
    private fun start(removals: Boolean = false, placing: FolderPlacing = FolderPlacing.NONE) = WholeAccount.start(env, one, two, plan(), placing = placing, removals = removals, now = now)!!
    private fun look(at: Long) = runBlocking { FolderSyncs.look(env, at) }

    @Test fun itSaysWhatItWouldCopyAndMakesNothing() {
        two.albums = false
        val p = plan()
        assertEquals(listOf("a", "b") to 7, p.playlists.map { it.id } to p.songs)
        assertEquals("only what both have", listOf(MusicProvider.LIKED_ID), p.library.map { it.id })
        assertTrue(env.store.data.jobs.isEmpty() && FolderSyncs.list(env).isEmpty())
        env.store.upsertJob(SyncJob("mine", "a", PlaylistRef("one", "a"), PlaylistRef("two", "x")))
        env.store.upsertJob(SyncJob("back", "b", PlaylistRef("two", "y"), PlaylistRef("one", "b")))
        assertEquals("one copied already, one that is itself a copy", emptyList<String>() to 2, plan().let { it.playlists.map { l -> l.id } to it.had })
    }

    @Test fun howLongIsMeasuredWhereItWasDone() {
        assertEquals(5_000L * 720, WholeAccount.time(env, two, 720))
        assertEquals("whole_hours(1)", WholeAccount.words(env, 3_600_000))
        assertEquals("whole_time_short", WholeAccount.words(env, 60_000))
        assertEquals("whole_days(3)", WholeAccount.words(env, 3 * day))
        env.store.upsertJob(SyncJob("j", "j", PlaylistRef("one", "z"), PlaylistRef("two", "z")))
        env.store.addReport(SyncReport("r", "j", "j", now, durationMs = 100_000, added = 100))
        assertEquals(1_000L * 720, WholeAccount.time(env, two, 720))
    }

    @Test fun ordinarySyncsAndThePlaylistsMadeLater() {
        val (k, jobs) = start()
        assertEquals(listOf("a", "b", MusicProvider.LIKED_ID, MusicProvider.ALBUMS_ID), jobs.map { it.source.playlistId })
        assertTrue("removals are off", jobs.none { it.mirrorRemovals })
        assertTrue(jobs.all { it.schedule == Schedule.DAILY })
        assertEquals(PlaylistRef("two", playlistName = "a") to MusicProvider.LIKED_ID, jobs[0].target to jobs[2].target.playlistId)
        assertEquals(KeptKind.ACCOUNT to 4, k.kind to k.made.size)
        assertTrue(look(now + day).isEmpty())
        one.lists["c"] = songs(2); one.lists["theirs2"] = songs(2); one.followed += "theirs2"; one.lists.remove("a")
        assertEquals("their own alone", listOf("c"), look(now + 2 * day).map { it.source.playlistId })
        assertEquals("nothing is removed", 5, env.store.data.jobs.size)
        assertEquals(5, FolderSyncs.list(env).single().made.size)
        (1..11).forEach { one.lists["n$it"] = songs(1) }
        assertTrue("many wait", look(now + 3 * day).isEmpty())
        assertEquals(11, runBlocking { FolderSyncs.answer(env, k.id, true) }.size)
        assertEquals(16, FolderSyncs.list(env).single().made.size)
    }

    @Test fun removalsOnlyInThePlaylistsAndForTheLaterOnesToo() {
        val (_, jobs) = start(removals = true)
        assertEquals(listOf(true, true, false, false), jobs.map { it.mirrorRemovals })
        one.lists["c"] = songs(2)
        assertTrue(look(now + day).single().mirrorRemovals)
    }

    /** Both accounts to each other: a copy is never copied back, not even before its sync has written where it is. */
    @Test fun aCopyIsNotCopiedBack() {
        start()
        val back = WholeAccount.start(env, two, one, runBlocking { WholeAccount.plan(env, two, one) }, now = now)!!
        assertTrue(back.second.isEmpty())
        two.lists["a"] = songs(3); two.lists["new"] = songs(1)
        assertEquals(listOf("new"), look(now + day).map { it.source.playlistId })
        assertFalse("told apart later", "a" in FolderSyncs.of(env, back.first.id)!!.known)
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.source.playlistId == "a") it.copy(target = it.target.copy(playlistId = "a")) else it }) }
        assertTrue(look(now + 2 * day).isEmpty())
        assertTrue("a" in FolderSyncs.of(env, back.first.id)!!.known)
    }

    // ---------------------------------------------------------------- taken back, after real runs of the engine

    private fun run(vararg jobs: SyncJob) = runBlocking { jobs.forEach { j -> val now = env.store.job(j.id)!!; assertNull(MusicProvider.madeWhere(now) { SyncEngine(env).run(now) }.error) } }
    private fun copy(j: SyncJob) = env.store.job(j.id)!!.target.playlistId!!
    private fun kept() = FolderSyncs.list(env).single()
    private fun back() = runBlocking { WholeAccount.takeBack(env, kept().id, copies = true) { "Deleted $it" } }
    private fun saved(name: String) = runBlocking { LocalFilesProvider.playlists(env).any { name in it.name } }

    @Test fun onlyWhatItsOwnRunsMadeIsDeleted() {
        // There before, with the same name and the same songs: nothing but its id tells it from the copy.
        two.lists["old"] = songs(3); two.names["old"] = "a"
        val (_, jobs) = start()
        run(jobs[0], jobs[1])
        assertEquals("a run never takes the one of the same name", setOf(copy(jobs[0]), copy(jobs[1])), kept().copies.toSet())
        assertFalse("old" in kept().copies)
        val copies = listOf(copy(jobs[0]), copy(jobs[1]))
        val t = back()
        assertEquals(listOf(4, 2, 0, WholeAccount.Staying()), listOf(t.syncs.size, t.playlists, t.failed, t.staying))
        assertEquals(copies.toSet() to setOf("old"), two.gone.toSet() to two.lists.keys.toSet())
        assertTrue("each saved first", saved("Deleted a") && saved("Deleted b"))
        assertTrue(FolderSyncs.list(env).isEmpty())
        assertTrue("until the platform deletes them they do not run", env.store.data.jobs.none { it.enabled })
    }

    @Test fun aSyncSentToAnotherPlaylistDeletesNeither() {
        two.lists["old"] = songs(3); two.names["old"] = "a"
        val (_, jobs) = start()
        run(jobs[0])
        val made = copy(jobs[0])
        env.store.upsertJob(env.store.job(jobs[0].id)!!.let { it.copy(target = it.target.copy(playlistId = "old")) })
        assertEquals(0, back().playlists)
        assertTrue(two.gone.isEmpty() && made in two.lists && "old" in two.lists)
    }

    @Test fun aCopyWithASongAddedByHandStaysAndIsSaid() {
        val (_, jobs) = start()
        run(jobs[0], jobs[1])
        assertEquals("all there came from here", WholeAccount.Staying(), WholeAccount.staying(env, kept()))
        two.lists.getValue(copy(jobs[1])) += Track(id = "byhand", title = "Another one", artists = listOf("Somebody"))
        run(jobs[1])
        assertEquals("said before", WholeAccount.Staying(byHand = 1), WholeAccount.staying(env, kept()))
        // Added after the last run: not known before, seen when it is read again.
        two.lists.getValue(copy(jobs[0])) += Track(id = "late", title = "Just now", artists = listOf("Somebody"))
        val t = back()
        assertEquals(0 to WholeAccount.Staying(byHand = 2), t.playlists to t.staying)
        assertTrue(two.gone.isEmpty())
        assertEquals("the syncs go all the same", 4, t.syncs.size)
    }

    @Test fun aSongTakenOutHereIsNotOneAddedByHandThere() {
        val (_, jobs) = start()
        run(jobs[1])
        one.lists.getValue("b").removeAt(0)
        run(jobs[1])
        assertEquals(4, two.lists.getValue(copy(jobs[1])).size)
        assertEquals(WholeAccount.Staying(), WholeAccount.staying(env, kept()))
        assertEquals(1, back().playlists)
    }

    @Test fun aCopyThatAnotherSyncUsesStaysAndIsSaid() {
        val (_, jobs) = start()
        run(jobs[0], jobs[1])
        env.store.upsertJob(SyncJob("mine", "from it", PlaylistRef("two", copy(jobs[0]), "a"), PlaylistRef("three", "x")))
        assertEquals(WholeAccount.Staying(shared = 1), WholeAccount.staying(env, kept()))
        val t = back()
        assertEquals(1 to WholeAccount.Staying(shared = 1), t.playlists to t.staying)
        assertEquals(listOf(copy(jobs[1])), two.gone)
        assertTrue("and that sync goes on", env.store.job("mine")!!.enabled)
    }

    @Test fun aCopyRenamedThereOrNotReadWholeOrBeingWrittenStays() {
        one.lists["c"] = songs(2); one.lists["d"] = songs(1)
        val (_, jobs) = start()
        run(jobs[0], jobs[1], jobs[2], jobs[3])
        two.names[copy(jobs[0])] = "Mine now"
        two.whole[copy(jobs[1])] = 9
        val writing = TargetLocks.key(env.store.job(jobs[2].id)!!.target)!!
        runBlocking { TargetLocks.lockRun(listOf(writing)) }
        val t = try { back() } finally { TargetLocks.unlockRun(listOf(writing)) }
        assertEquals(1 to 2, t.playlists to t.failed)
        assertEquals(listOf(copy(jobs[3])), two.gone)
        val lease = TargetLocks.take(TargetLocks.key(env.store.job(jobs[3].id)!!.target)!!, "test")
        assertTrue("nothing stays reserved", lease is TargetLocks.Answer.Taken)
        TargetLocks.release((lease as TargetLocks.Answer.Taken).lease.id)
    }

    /** To Files: the songs are written as they are here, and that is told apart from one put in the file by hand. */
    @Test fun toFilesToo() = runBlocking {
        val files = LocalFilesProvider
        connected(env, one, two, files)
        val (_, jobs) = WholeAccount.start(env, one, files, WholeAccount.plan(env, one, files), now = now)!!
        run(jobs[0], jobs[1])
        files.addTracks(env, copy(jobs[1]), listOf(Track(id = "byhand", title = "Another one", artists = listOf("Somebody"))))
        val t = back()
        assertEquals(1 to WholeAccount.Staying(byHand = 1), t.playlists to t.staying)
        val left = files.playlists(env).map { it.id }
        assertTrue(copy(jobs[1]) in left && copy(jobs[0]) !in left)
    }

    @Test fun aServiceThatDoesNotAnswerLeavesAllAsItIs() {
        val (_, jobs) = start()
        run(jobs[0])
        two.silent = true
        assertTrue(runCatching { back() }.isFailure)
        assertTrue(FolderSyncs.list(env).size == 1 && env.store.data.jobs.all { it.enabled } && two.gone.isEmpty())
    }

    @Test fun oneJoinedWithAnotherSinceIsTheUsers() {
        val (_, jobs) = start()
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.id == jobs[3].id) it.copy(linkedJobId = "twin") else it } + SyncJob("twin", "t", PlaylistRef("two", MusicProvider.ALBUMS_ID), PlaylistRef("one", MusicProvider.ALBUMS_ID), linkedJobId = jobs[3].id)) }
        assertEquals(jobs.take(3).map { it.id }.toSet(), back().syncs)
        assertTrue(env.store.job(jobs[3].id)!!.enabled)
    }

    @Test fun takenBackAloneDeletesNothingThere() = runBlocking {
        val (k, _) = start()
        two.lists["a"] = songs(3)
        assertEquals(0, WholeAccount.takeBack(env, k.id, copies = false) { it }.playlists)
        assertTrue(two.gone.isEmpty())
        assertNull(FolderSyncs.of(env, k.id))
    }

    @Test fun theFoldersOfTheAccountGoWithItWhenAsked() {
        val l = Playlist("a", "a", folders = listOf(PlaylistFolder("f", "Rock")))
        val made = WholeAccount.start(env, one, two, WholeAccount.Plan(listOf(l), emptyList(), 0, 0, 0), placing = FolderPlacing.PREFIX, now = now)!!.second.single()
        assertEquals("Rock / a", made.target.playlistName)
        one.lists["d"] = songs(1)
        assertEquals("the account itself is no folder", setOf("b", "d"), look(now + day).map { it.target.playlistName }.toSet())
    }

    @Test fun aBackupKeepsWhatItMade() {
        val (k, jobs) = start(removals = true)
        run(jobs[0])
        val file = ConfigBackup.export(env, "test")
        FolderSyncs.stop(env, k.id)
        ConfigBackup.import(env, ConfigBackup.read(file))
        val back = FolderSyncs.list(env).single()
        assertEquals(listOf(KeptKind.ACCOUNT, true, k.made, listOf(copy(jobs[0]))), listOf(back.kind, back.removals, back.made, back.copies))
    }
}
