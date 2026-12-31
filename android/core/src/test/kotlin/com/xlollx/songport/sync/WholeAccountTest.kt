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
        override val supportsLikedSongs get() = likes
        override val supportsLikedTarget get() = likes
        override val supportsAlbums get() = albums
        override val canRenamePlaylists get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(ownedByMe = it.id !in followed) }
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

    @Test fun takenBackWithItsSyncsAloneOrItsCopiesToo() = runBlocking {
        val (k, jobs) = start()
        // As the runs leave it: each knows its copy; the one of b has another name now, and the user made c themselves.
        two.lists["A2"] = songs(3); two.names["A2"] = "a"; two.lists["B2"] = songs(4); two.names["B2"] = "Mine now"; two.lists["c"] = songs(1)
        env.store.update { d -> d.copy(jobs = d.jobs.map { j -> if (j.source.playlistId == "a") j.copy(target = j.target.copy(playlistId = "A2")) else if (j.source.playlistId == "b") j.copy(target = j.target.copy(playlistId = "B2")) else j }) }
        env.store.upsertJob(SyncJob("other", "x", PlaylistRef("one", "x"), PlaylistRef("two", "x")))
        // One joined both ways since is the user's.
        env.store.update { d -> d.copy(jobs = d.jobs.map { if (it.source.playlistId == MusicProvider.ALBUMS_ID) it.copy(linkedJobId = "twin") else it } + SyncJob("twin", "t", PlaylistRef("two", MusicProvider.ALBUMS_ID), PlaylistRef("one", MusicProvider.ALBUMS_ID), linkedJobId = jobs[3].id)) }
        val t = WholeAccount.takeBack(env, k.id, copies = true) { "Deleted $it" }
        assertEquals(jobs.take(3).map { it.id }.toSet() to 1, t.syncs to t.playlists)
        assertEquals(listOf("A2"), two.gone)
        assertTrue("saved first", LocalFilesProvider.playlists(env).any { "Deleted a" in it.name })
        assertTrue(FolderSyncs.list(env).isEmpty())
        assertTrue("until the platform deletes them they do not run", env.store.data.jobs.filter { it.id in t.syncs }.none { it.enabled })
        assertTrue(env.store.job("other")!!.enabled)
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
        val (k, _) = start(removals = true)
        val file = ConfigBackup.export(env, "test")
        FolderSyncs.stop(env, k.id)
        ConfigBackup.import(env, ConfigBackup.read(file))
        val back = FolderSyncs.list(env).single()
        assertEquals(listOf(KeptKind.ACCOUNT, true, k.made), listOf(back.kind, back.removals, back.made))
    }
}
