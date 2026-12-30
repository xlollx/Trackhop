package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A service whose liked list has the day of each like; [step] above 0: one that takes the day too. */
internal class Likes(id: String, var step: Long = 0) : MemoryService(id) {
    override val supportsLikedSongs = true
    override val supportsLikedTarget = true
    override val likesComeWhole = true
    override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks)
    override fun likeDateStep(ctx: Env) = step
}

/** Likes written by the day they were liked (LikeOrder). */
class LikeOrderTest {

    private lateinit var env: ContractEnv
    private lateinit var src: Likes
    private lateinit var dst: Likes
    private val liked = MusicProvider.LIKED_ID
    private fun day(n: Int) = java.time.Instant.parse("2026-01-01T12:00:00Z").toEpochMilli() + (n - 1) * 86_400_000L

    @Before fun setUp() {
        env = ContractEnv()
        src = Likes("msrc"); dst = Likes("mdst")
        Providers.testDoubles = listOf(src, dst)
        dst.lists[liked] = ArrayList()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun song(name: String, at: Long) = Track(id = "s$name", title = "Song $name", artists = listOf("Band $name"), durationMs = 200_000, addedAt = at)

    private fun likes(vararg songs: Track) {
        src.lists[liked] = songs.toMutableList()
        dst.catalogue.clear()
        dst.catalogue += songs.map { it.copy(id = "d" + it.id, addedAt = 0) }
    }

    private fun job(id: String = "l", from: String = liked) =
        SyncJob(id = id, name = id, source = PlaylistRef("msrc", from, "from"), target = PlaylistRef("mdst", liked, "Liked"))

    private fun run(j: SyncJob = job()) = runBlocking {
        env.store.upsertJob(j)
        SyncEngine(env).run(j)
        dst.lists[liked]!!.map { it.id }
    }

    /** The service lists its likes in an order of its own: their days decide, the newest is written last. */
    @Test fun writtenFromTheOldestByTheirDays() {
        likes(song("b", day(2)), song("d", day(4)), song("a", day(1)), song("c", day(3)))
        assertEquals(listOf("dsa", "dsb", "dsc", "dsd"), run())
        assertTrue("the service takes no day: none is given", dst.lists[liked]!!.all { it.addedAt == 0L })
    }

    @Test fun aSongWithNoDayStaysBesideItsNeighbour() {
        likes(song("d", day(4)), song("x", 0), song("b", day(2)), song("a", day(1)), song("y", 0))
        assertEquals(listOf("dsy", "dsa", "dsb", "dsx", "dsd"), run())
    }

    /** A day no like can have is no day: the song goes in all the same, beside its neighbour. */
    @Test fun aWrongDayLosesNoSong() {
        dst.step = 1_000
        likes(song("c", day(3)), song("x", 86_400_000), song("z", System.currentTimeMillis() + 86_400_000L * 400), song("a", day(1)))
        assertEquals(listOf("dsa", "dsz", "dsx", "dsc"), run())
        assertEquals(listOf(day(1), 0, 0, day(3)), dst.lists[liked]!!.map { it.addedAt })
        // The second run adds nothing and takes nothing away.
        assertEquals(4, run().size)
    }

    @Test fun aServiceThatTakesTheDayGetsIt() {
        dst.step = 1_000
        likes(song("b", day(2)), song("a", day(1)))
        run()
        assertEquals(listOf(day(1), day(2)), dst.lists[liked]!!.map { it.addedAt })
    }

    /** Where likes are ordered by the minute, each gets a minute of its own, the newest keeps its day. */
    @Test fun likesOfOneMinuteAreSpreadBack() {
        dst.step = 60_000
        likes(song("c", day(3) + 2_000), song("b", day(3) + 1_000), song("a", day(3)))
        assertEquals(listOf("dsa", "dsb", "dsc"), run())
        val at = dst.lists[liked]!!.map { it.addedAt }
        assertEquals(listOf(day(3) - 120_000, day(3) - 60_000, day(3) + 2_000), at)
    }

    /** Another two-way sync reads the same likes and goes by their days: it is told none of the past. */
    @Test fun noDayIsGivenWhereAnotherTwoWaySyncComparesThem() {
        dst.step = 1_000
        env.store.upsertJob(SyncJob(id = "o1", name = "o", source = PlaylistRef("msrc", "other", "o"), target = PlaylistRef("mdst", liked, "Liked"), linkedJobId = "o2"))
        env.store.upsertJob(SyncJob(id = "o2", name = "o", source = PlaylistRef("mdst", liked, "Liked"), target = PlaylistRef("msrc", "other", "o"), linkedJobId = "o1"))
        likes(song("b", day(2)), song("a", day(1)))
        assertEquals(listOf("dsa", "dsb"), run())
        assertEquals(listOf(0L, 0L), dst.lists[liked]!!.map { it.addedAt })
    }

    /** The day a song came into a playlist is not the day it was liked: as before, the first of the list ends on top. */
    @Test fun aPlaylistGoesInAsItIsListed() {
        dst.step = 1_000
        likes(song("a", day(1)), song("c", day(3)), song("b", day(2)))
        src.lists["p"] = src.lists[liked]!!
        assertEquals(listOf("dsb", "dsc", "dsa"), run(job(from = "p")))
        assertEquals(listOf(0L, 0L, 0L), dst.lists[liked]!!.map { it.addedAt })
    }
}
