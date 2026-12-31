package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A multi sync, every playlist two-way. The user takes a song out of one, it leaves them all, and then they put it
 * back in the same playlist, which counts it before it lists it: once listed it is on all of them again, and the
 * earlier removal does not take it off a second time.
 */
class AddedAgainTest {
    /** [late]: songs that it counts and does not list yet, however it is asked. [keepsListings]: only until it is asked anew. */
    private class Slow(id: String) : MemoryService(id) {
        val late = HashSet<String>()
        var reads = 0
        override val requiresAuth get() = true
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; return super.tracks(ctx, playlistId).filter { it.id !in late } }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var all: List<Slow>
    private val b get() = all[1]
    private val reread = shrinkRereadMs
    private var now = 1_800_000_000_000L

    private fun song(s: Slow, n: Int) = s.catalogue.first { it.title == "Song number $n" }
    private fun songs(s: Slow) = s.lists.getValue("mix").map { it.title.removePrefix("Song number ").toInt() }.sorted()
    private fun hub() = SharedGroups.listing(env, env.store.data.groups.single()).map { it.title.removePrefix("Song number ").toInt() }.sorted()
    private fun run(minutes: Int = 1): List<SyncReport> {
        now += minutes * 60_000L
        return runBlocking { Nway.run(env, engine, env.store.data.groups.single()) }.onEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }
    }

    @Before fun setUp() { Features.build = true; shrinkRereadMs = 0 }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false; shrinkRereadMs = reread }

    /** Seven playlists of 23 songs kept equal; number 7 taken out of the second and gone everywhere. */
    private fun removed() {
        SigCache.clear()
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        all = (1..7).map { Slow("ad$it") }
        Providers.testDoubles = all
        for (s in all) {
            s.catalogue += (1..40).map { Track("${s.id}-$it", "Song number $it", listOf("Band"), "Album", 200_000) }
            s.lists["mix"] = s.catalogue.take(23).toMutableList()
        }
        fun item(s: Slow) = NwayEdit.Item(s.id, "mix", "mix", mode = NwayEdit.Mode.TWO_WAY, asked = true)
        NwayEdit.create(env, NwayEdit.Draft("Mix", item(all[0]), all.drop(1).map(::item)))
        run(); run(24 * 60)
        b.lists.getValue("mix").removeAll { it.id == song(b, 7).id }
        run(); run()
        for (s in all) assertEquals(s.id, (1..23).toList() - 7, songs(s))
        assertEquals((1..23).toList() - 7, hub())
    }

    private fun everywhere() {
        for (minutes in listOf(1, 1, 60, 7 * 60, 24 * 60, 24 * 60)) {
            run(minutes)
            for (s in all) assertEquals(s.id, (1..23).toList(), songs(s))
            assertEquals((1..23).toList(), hub())
        }
    }

    /** The service itself lists it late: for three runs in a row, or for days. */
    @Test fun aSongPutBackAndListedLate() {
        for (minutes in listOf(1, 7 * 60)) {
            removed()
            b.lists.getValue("mix") += song(b, 7)
            b.late += song(b, 7).id
            repeat(3) {
                val r = run(minutes)
                assertEquals(0, r.sumOf { it.added + it.removed + it.heldBack })
                // Nothing of it is a removal, waiting or not.
                assertEquals(emptyList<String>(), r.flatMap { it.notes }.filter { "remov" in it || "hidden" in it || "uncounted" in it })
                assertTrue(7 in songs(b))
            }
            b.late.clear()
            run()
            everywhere()
        }
    }

    /** Only the connector's kept listing lacks it: the count disagrees, and one more reading in the same run has it. */
    @Test fun aSongPutBackThatOnlyTheKeptListingLacks() {
        removed()
        b.keepsListings = true
        run()
        b.lists.getValue("mix") += song(b, 7)
        run()
        assertEquals("in that very run", (1..23).toList(), hub())
        everywhere()
    }

    /** And one taken out that the kept listing still shows, whose count has gone down. */
    @Test fun aSongTakenOutThatTheKeptListingStillShows() {
        removed()
        b.keepsListings = true
        run()
        b.lists.getValue("mix").removeAll { it.id == song(b, 9).id }
        run()
        assertEquals((1..23).toList() - 7 - 9, hub())
        run()
        for (s in all) assertEquals(s.id, (1..23).toList() - 7 - 9, songs(s))
    }

    /** Each side at most once more, and not at all where count and listing agree, or the connector says what it left out. */
    @Test fun readOnceMoreAndNoMore() {
        removed()
        run()
        fun reads(): Int { val before = b.reads; run(); return b.reads - before }
        val whole = reads()
        b.lists.getValue("mix") += song(b, 7)
        b.late += song(b, 7).id
        assertEquals("once, for its two syncs", whole + 1, reads())
        // Off by as many at the second reading too: that is how the playlist is, and it costs nothing more.
        repeat(5) { assertEquals(whole, reads()) }
        // By another number, something has changed.
        b.lists.getValue("mix") += song(b, 30)
        b.late += song(b, 30).id
        assertEquals(whole + 1, reads()); assertEquals(whole, reads())
        // Whole again, and then short again: not known any more.
        b.late.clear()
        repeat(2) { assertEquals(whole, reads()) }
        assertEquals((1..23).toList() + 30, hub())
        b.late += song(b, 7).id
        assertEquals(whole + 1, reads())
    }
}
