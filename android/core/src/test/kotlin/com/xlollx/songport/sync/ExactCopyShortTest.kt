package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * An exact copy of a multi sync whose playlist lists fewer songs than it holds: it has no common state, so what it is
 * known to hold is remembered as for any sync from one playlist to another ([TargetSongs]). What it removes stays as it was.
 */
class ExactCopyShortTest {
    private class Slow(id: String) : MemoryService(id) {
        val late = HashSet<String>()
        override val requiresAuth get() = true
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = super.tracks(ctx, playlistId).filter { it.id !in late }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private val main = Slow("eca")
    private val copy = Slow("ecb")
    private val reread = shrinkRereadMs
    private var now = 1_800_000_000_000L

    private fun song(s: Slow, n: Int) = s.catalogue[n - 1]
    private fun songs(s: Slow) = s.lists.getValue("mix").map { it.title.removePrefix("Song number ").toInt() }.sorted()
    private fun out(s: Slow, n: Int) { s.lists.getValue("mix").removeAll { it.id == song(s, n).id } }
    private fun down() = Nway.members(env, env.store.data.groups.single()).single { it.playlist.provider == copy.id }.down
    private fun sync(minutes: Int = 60): List<SyncReport> {
        now += minutes * 60_000L
        return runBlocking { Nway.run(env, engine, env.store.data.groups.single()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
    }

    @Before fun setUp() {
        Features.build = true; shrinkRereadMs = 0; SigCache.clear()
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        Providers.testDoubles = listOf(main, copy)
        for (s in listOf(main, copy)) s.catalogue += (1..40).map { Track("${s.id}-$it", "Song number $it", listOf("Band"), "Album", 200_000) }
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false; shrinkRereadMs = reread }

    /** 23 songs in the main playlist, [own] more on the copy; [asked]: the person said yes to losing those. */
    private fun group(asked: Boolean = true, vararg own: Int) {
        main.lists["mix"] = main.catalogue.take(23).toMutableList()
        copy.lists["mix"] = (copy.catalogue.take(23) + own.map { song(copy, it) }).toMutableList()
        fun item(s: Slow, mode: NwayEdit.Mode) = NwayEdit.Item(s.id, "mix", "mix", mode = mode, asked = asked)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(main, NwayEdit.Mode.TWO_WAY), listOf(item(copy, NwayEdit.Mode.EXACT))))
    }

    @Test fun whatItDoesNotListIsNotAddedTwice() {
        group()
        sync(); sync(24 * 60)
        copy.late += (5..9).map { song(copy, it).id }
        repeat(4) {
            val r = sync(24 * 60)
            assertEquals(0, r.sumOf { it.added + it.removed }); assertEquals(5, r.sumOf { it.addsWaiting })
        }
        copy.late.clear()
        sync()
        assertEquals((1..23).toList(), songs(copy))
    }

    /** Taken out of the copy by hand: back at the next run, as ever. */
    @Test fun aSongTakenOutOfTheCopyIsBackAtOnce() {
        group()
        sync(); sync(24 * 60)
        out(copy, 7)
        sync()
        assertEquals((1..23).toList(), songs(copy))
    }

    /** Taken out of the main playlist while the copy lists short: it leaves the copy, and the others wait there. */
    @Test fun removalsGoOnWhileOthersWait() {
        group()
        sync(); sync(24 * 60)
        copy.late += (5..9).map { song(copy, it).id }
        out(main, 3)
        repeat(2) { sync() }
        assertEquals((1..23).toList() - 3, songs(copy))
        copy.late.clear()
        repeat(2) { sync() }
        assertEquals((1..23).toList() - 3, songs(copy))
    }

    /** Nobody has said yes to losing the copy's own songs: with a short listing it is not taken for confirmed, and nothing of it goes. */
    @Test fun aCopyNotConfirmedYet() {
        group(asked = false, 30)
        env.store.changeJob(down().id) { it.copy(unconfirmedExact = true) }
        copy.late += song(copy, 30).id
        sync(); sync(24 * 60)
        assertTrue("one song counted and not listed may be its own", down().unconfirmedExact)
        copy.late.clear()
        sync(24 * 60)
        assertEquals("its own song waits for a yes", (1..23).toList() + 30, songs(copy))
        assertTrue(down().unconfirmedExact)
        out(copy, 30)
        sync(24 * 60)
        assertFalse(down().unconfirmedExact)
        assertEquals((1..23).toList(), songs(copy))
    }
}
