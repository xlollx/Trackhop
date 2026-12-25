package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A playlist made by a tool on a service that takes only part of a block: every song goes in once, and is counted once. */
class AddInOrderTest {
    private val inside = ArrayList<String>()
    private val asked = ArrayList<Int>()
    /** What the service does with the songs of one request; it puts in [inside] what it takes. */
    private var take: (List<Track>) -> Unit = { l -> inside += l.map { it.id } }

    private val service = object : MemoryService("mem") {
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = Playlist("p", name, 0)
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { asked += tracks.size; take(tracks) }
        /** Read after a block that failed: what went in is not sent again. */
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = inside.map { id -> Track(id, "Song ${id.drop(1)}", listOf("Band")) }
    }

    @Before fun noPause() { shrinkRereadMs = 0 }
    @After fun pause() { shrinkRereadMs = 3_000; com.xlollx.songport.providers.Providers.testDoubles = emptyList() }

    private fun songs(n: IntRange) = n.map { Track("s$it", "Song $it", listOf("Band")) }
    private fun make(n: Int) = runBlocking { LibraryTools.createWith(ContractEnv(), service, "New", "", songs(1..n)) }

    /** A service that says yes and leaves a song out: read back, it is named and the playlist can be continued; one that lists late is waited for. */
    @Test fun aSongTakenAndNotListedIsNamed() {
        take = { l -> inside += l.map { it.id }.filter { it != "s4" } }
        val env = ContractEnv()
        com.xlollx.songport.providers.Providers.testDoubles = listOf(service)
        val made = runBlocking { LibraryTools.createWith(env, service, "New", "", songs(1..5)) }
        assertEquals(4, made.added)
        assertEquals(1, made.failed.size)
        assertTrue(made.failed.single(), "Song 4" in made.failed.single() && "tools_make_not_listed(mem)" in made.failed.single())
        take = { l -> inside += l.map { it.id } }
        val again = runBlocking { LibraryTools.continueHalfMade(env, LibraryTools.halfMade(env).single()) }
        assertEquals(1, again.added)
        assertEquals(listOf("s1", "s2", "s3", "s5", "s4"), inside)
        assertTrue(LibraryTools.halfMade(env).isEmpty())
    }

    @Test fun twoSongsRefusedAndTheOthersGoInOnce() {
        val no = mapOf("s7" to "not in your country", "s9" to "gone")
        take = { l -> inside += l.map { it.id }.filter { it !in no }; l.filter { it.id in no }.let { r -> if (r.isNotEmpty()) throw TracksRefused(r.associate { it.id to no.getValue(it.id) }) } }
        val made = make(60)
        assertEquals(songs(1..60).map { it.id }.filter { it !in no }, inside)
        assertEquals(58, made.added)
        assertEquals(listOf("Band - Song 7 (not in your country)", "Band - Song 9 (gone)"), made.failed.map { it.replace(" — ", " - ").replace(" – ", " - ") })
        assertEquals("two requests, none song by song", listOf(50, 10), asked)
    }

    @Test fun aLimitInTheMiddleStopsAndNamesTheRest() {
        take = { l ->
            val fits = l.takeWhile { it.id.drop(1).toInt() <= 70 }
            inside += fits.map { it.id }
            if (fits.size < l.size) throw AddsLimited(l.drop(fits.size).mapTo(HashSet()) { it.id }, "too many requests")
        }
        val made = make(130)
        assertEquals(songs(1..70).map { it.id }, inside)
        assertEquals(70, made.added)
        assertEquals("the third block is not asked", listOf(50, 50), asked)
        assertEquals(60, made.failed.size)
        assertTrue(made.failed.first(), made.failed.first().contains("Song 71") && made.failed.first().contains("too many requests"))
        assertTrue(made.failed.last(), made.failed.last().contains("Song 130"))
    }

    @Test fun songsAlreadyThereAreNotCountedAsAdded() {
        take = { throw TracksRefused(mapOf("s3" to "gone"), present = setOf("s1", "s2")) }
        val made = make(5)
        assertEquals(2, made.added)
        assertEquals(1, made.failed.size)
        inside.clear()
        take = { throw AddsLimited(setOf("s4", "s5"), "slow down", present = setOf("s1")) }
        val limited = make(5)
        assertEquals(2, limited.added)
        assertEquals(2, limited.failed.size)
    }

    /** The answer lost and the playlist not to be read: nothing more is added, and what is missing stays on offer. */
    @Test fun whatNobodyKnowsIsLeftForContinue() = runBlocking {
        val env = ContractEnv()
        var down = true
        val lossy = object : MemoryService("lossy") {
            override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { if (down) throw java.io.IOException("timeout"); super.addTracks(ctx, playlistId, tracks) }
            override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = if (down) throw java.io.IOException("timeout") else super.tracks(ctx, playlistId)
        }
        com.xlollx.songport.providers.Providers.testDoubles = listOf(lossy)
        try {
            val made = LibraryTools.createWith(env, lossy, "New", "", songs(1..120))
            assertEquals(0 to 120, made.added to made.failed.size)
            val entry = LibraryTools.halfMade(env).single()
            assertTrue("still down: it stays on offer", runCatching { LibraryTools.continueHalfMade(env, entry) }.isFailure)
            assertEquals(1, LibraryTools.halfMade(env).size)
            down = false
            assertEquals(120, LibraryTools.continueHalfMade(env, LibraryTools.halfMade(env).single()).added)
            assertEquals(songs(1..120).map { it.id }, lossy.lists["New"]!!.map { it.id })
            assertTrue(LibraryTools.halfMade(env).isEmpty())
        } finally { com.xlollx.songport.providers.Providers.testDoubles = emptyList() }
    }

    @Test fun aBlockRefusedWholeIsStillTriedSongBySongAndALimitStopsThatToo() {
        take = { l ->
            if (l.size > 1) throw IllegalStateException("one id is not valid")
            val n = l.single().id.drop(1).toInt()
            when { n == 2 -> throw IllegalStateException("not valid"); n >= 5 -> throw AddsLimited(setOf(l.single().id), "slow down"); else -> inside += l.single().id }
        }
        val made = make(8)
        assertEquals(listOf("s1", "s3", "s4"), inside)
        assertEquals(3, made.added)
        assertEquals("the block, then five songs", 6, asked.size)
        assertEquals(listOf(2, 5, 6, 7, 8), made.failed.map { Regex("Song (\\d+)").find(it)!!.groupValues[1].toInt() })
    }
}
