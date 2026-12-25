package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LikedCount
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The time machine of a playlist that also holds the user's own files, which a sync takes as songs of
 * the source: they are in no version (nobody can write one back), so a restore asks for none.
 */
class OwnFilesInHistoryTest {
    private class WithFiles(id: String) : MemoryService(id) {
        val files = ArrayList<OwnFile>()
        /** Songs the service counts and does not list. */
        var lost = 0
        override fun ownFiles(playlistId: String): List<OwnFile> = files
        override suspend fun playlists(ctx: Env): List<Playlist> = lists.map { (id, t) -> Playlist(id, id, t.size + files.size + lost) }
        override suspend fun likedCount(ctx: Env) = LikedCount(lists[MusicProvider.LIKED_ID].orEmpty().size + files.size + lost, files.map { it.track })
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); super.addTracks(ctx, playlistId, tracks) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { OwnFiles.refuse(tracks, displayName); super.removeTracks(ctx, playlistId, tracks) }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: WithFiles
    private lateinit var b: MemoryService
    private lateinit var c: MemoryService

    @Before fun setUp() {
        env = ContractEnv(); a = WithFiles("spotify"); b = MemoryService("mb"); c = MemoryService("mc")
        Providers.testDoubles = listOf(a, b, c)
        for ((s, p) in listOf(a to "a", b to "b", c to "c")) s.catalogue += (1..12).map { Track("$p-$it", "Song $it", listOf("Band"), "Album", 200_000) } + Track("$p-demo", "Kitchen demo", listOf("Band"), "Album", 200_000)
        a.lists["pa"] = a.catalogue.take(10).toMutableList(); b.lists["pb"] = ArrayList(); c.lists["pc"] = c.catalogue.take(10).toMutableList()
        a.files += OwnFile(OwnFiles.track("spotify:local:Band:Album:Kitchen+demo:200", null, emptyList(), null, 0)!!, 3)
        env.store.upsertJob(SyncJob("out", "Out", PlaylistRef("spotify", "pa", "pa"), PlaylistRef("mb", "pb", "pb"), ownFiles = true))
        env.store.upsertJob(SyncJob("in", "In", PlaylistRef("mc", "pc", "pc"), PlaylistRef("spotify", "pa", "pa")))
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun run(id: String) = runBlocking { SyncEngine(env).run(env.store.job(id)!!, false) }.also { assertNull(it.error, it.error); PlaylistHistory.settle() }

    @Test fun noVersionHoldsAFileAndTheyDoNotTakeTurns() {
        repeat(2) { run("out"); run("in") }
        assertTrue("the file's song is on the other side", b.lists["pb"]!!.any { it.id == "b-demo" })
        val versions = PlaylistHistory.versions(env, "spotify", "pa")
        assertEquals("one state, whichever sync read it", 1, versions.size)
        assertEquals((1..10).map { "a-$it" }, versions.single().second.map { it.id })
    }

    @Test fun aRestoreAsksForTheSongsAlone() = runBlocking {
        run("out")
        a.lists["pa"]!!.removeAll { it.id == "a-4" }
        // One of before the files were left out of them, too.
        for (tracks in listOf(PlaylistHistory.versions(env, "spotify", "pa").first().second, a.catalogue.take(10) + a.files.map { it.track })) {
            a.lists["pa"]!!.removeAll { it.id == "a-4" }
            val plan = TimeMachine.plan(env, a, "pa", "pa", TimeMachine.Moment(1, TimeMachine.From.SEEN, tracks))
            assertEquals(listOf("a-4"), plan.missing.map { it.id })
            val r = TimeMachine.restore(env, a, plan, TimeMachine.How.EXACT)
            assertEquals(1, r.added); assertEquals(emptyList<String>(), r.failed)
        }
        assertEquals((1..10).map { "a-$it" }, a.lists["pa"]!!.map { it.id })
        assertEquals(1, a.files.size)
    }

    private fun files(n: Int) { while (a.files.size < n) a.files += OwnFile(OwnFiles.track("spotify:local:Me::Memo+${a.files.size}:60", null, emptyList(), null, 0)!!, 10) }

    /** The service counts the files among the playlist's songs: more than a few of them are no sign of a listing cut short. */
    @Test fun aPlaylistWithManyFilesIsStillReadWhole() = runBlocking {
        files(7)
        run("out"); run("in")
        assertEquals(1, PlaylistHistory.versions(env, "spotify", "pa").size)
        a.lists["pa"]!!.removeAll { it.id == "a-4" }
        val plan = TimeMachine.plan(env, a, "pa", "pa", TimeMachine.Moment(1, TimeMachine.From.SEEN, PlaylistHistory.versions(env, "spotify", "pa").first().second))
        assertEquals(null, plan.problem)
        assertEquals(TimeMachine.How.entries.toSet(), plan.ways)
        assertTrue((plan.now + plan.missing + plan.extra + plan.moment.tracks).none { OwnFiles.isOwn(it.id) })
    }

    /** Songs really missing beside the files: short all the same, in a playlist and in the liked songs, whose count leaves the files out by itself. */
    @Test fun filesDoNotHideSongsTheServiceLeftOut() = runBlocking {
        a.lists[MusicProvider.LIKED_ID] = a.catalogue.take(10).toMutableList()
        fun problem(id: String) = runBlocking { TimeMachine.plan(env, a, id, id, TimeMachine.Moment(1, TimeMachine.From.SEEN, a.catalogue.take(10))) }.problem
        for (id in listOf("pa", MusicProvider.LIKED_ID)) for ((files, lost) in listOf(3 to 5, 3 to 3, 7 to 3)) {
            files(files); a.lost = 0
            assertNull("$id, $files files", problem(id))
            a.lost = lost
            assertTrue("$id, $files files, $lost songs: ${problem(id)}", problem(id).orEmpty().startsWith("time_machine_short("))
        }
    }
}
