package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A playlist filled by a tool, on a service that takes a block in several requests (YouTube a song at a
 * time, TIDAL twenty): one that fails has the songs before the failure in already. Read before anything is
 * added again, each song goes in once, and the one refused is named.
 */
class AddAfterFailureTest {
    private inner class Shop : MemoryService("mem") {
        var step = 1
        /** The songs it no longer has: 404. */
        var deleted = emptySet<String>()
        /** The request (from 1) that is carried out and whose answer is lost. */
        var lostAnswer = 0
        var requests = 0
        var counts = true
        /** How many of its next listings are the one before the last write. */
        var late = 0
        var unreadable = false
        /** Songs it counts and never lists. */
        var hidden = emptySet<String>()
        /** How many of its last songs neither its count nor its listing has yet. */
        var behind = 0
        /** What it puts before a song's id when it lists it. */
        var listsAs = ""
        /** It keeps one copy of a song, and says nothing of the second. */
        var oneCopy = false
        private var old = emptyList<Track>()
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = if (counts) (it.trackCount - behind).coerceAtLeast(0) else -1) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            old = lists.getValue(playlistId).toList()
            for (part in tracks.chunked(step)) {
                requests++
                if (part.any { it.id in deleted }) throw ProviderException("mem: HTTP 404", code = 404)
                lists.getValue(playlistId).let { all -> all += if (oneCopy) part.filter { p -> all.none { it.id == p.id } } else part }
                if (requests == lostAnswer) throw java.net.SocketTimeoutException("timeout")
            }
        }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            if (unreadable) throw ProviderException("mem: HTTP 404", code = 404)
            return (if (late > 0) { late--; old } else super.tracks(ctx, playlistId)).filter { it.id !in hidden }.dropLast(behind).map { it.copy(id = listsAs + it.id) }
        }
    }

    private val env = ContractEnv()
    private val shop = Shop()
    private val reread = shrinkRereadMs
    private fun songs(n: IntRange) = n.map { Track("s$it", "Song number $it", listOf("Band")) }
    private fun make(n: Int) = runBlocking { LibraryTools.createWith(env, shop, "New", "", songs(1..n)) }
    private fun ids() = shop.lists.getValue("New").map { it.id }
    private fun but(n: Int, vararg out: Int) = ((1..n) - out.toSet()).map { "s$it" }

    @Before fun setUp() { shrinkRereadMs = 0; Providers.testDoubles = listOf(shop) }
    @After fun tearDown() { shrinkRereadMs = reread; Providers.testDoubles = emptyList() }

    @Test fun aDeletedSongDoublesNoneOfThoseBeforeIt() {
        for (step in listOf(1, 20)) {
            shop.step = step; shop.deleted = setOf("s35"); shop.lists.clear()
            val made = make(120)
            assertEquals("in requests of $step", but(120, 35), ids())
            assertEquals(119, made.added)
            assertEquals(1, made.failed.size)
            assertTrue(made.failed.single(), "Song number 35 (mem: HTTP 404)" in made.failed.single())
            assertTrue("whole but for a song refused: nothing to continue", LibraryTools.halfMade(env).isEmpty())
        }
    }

    @Test fun norAnAnswerThatWasLost() {
        shop.step = 20; shop.lostAnswer = 2
        val made = make(70)
        assertEquals(but(70), ids())
        assertEquals(70, made.added)
        assertEquals(emptyList<String>(), made.failed)
    }

    /** The songs just added are listed a moment later: with a count, and without one. */
    @Test fun aListingThatComesLateIsWaitedFor() {
        for (counts in listOf(true, false)) for (block in listOf(35, 85)) {
            shop.counts = counts; shop.deleted = setOf("s$block"); shop.lists.clear(); shop.late = 1
            make(120)
            assertEquals("$counts $block", but(120, block), ids())
        }
    }

    @Test fun aSongMeantTwiceIsThereTwice() {
        shop.deleted = setOf("s9")
        val meant = songs(1..5) + songs(1..5) + songs(9..12)
        val made = runBlocking { LibraryTools.createWith(env, shop, "New", "", meant) }
        assertEquals((songs(1..5) + songs(1..5) + songs(10..12)).map { it.id }, ids())
        assertEquals(13, made.added)
    }

    /** The service lists some songs under another id than the one they were added by. */
    @Test fun aSongListedUnderAnotherIdIsNotAddedAgain() {
        val again = object : MemoryService("other") {
            override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
                for (t in tracks) if (t.id == "s4") throw ProviderException("gone", code = 404) else lists.getValue(playlistId) += t.copy(id = "x" + t.id)
            }
        }
        runBlocking { LibraryTools.createWith(env, again, "New", "", songs(1..8)) }
        assertEquals(but(8, 4).map { "x$it" }, again.lists.getValue("New").map { it.id })
    }

    /** A video no longer public is counted and never listed: the playlist is filled to its end all the same, and "Continue" is never stuck. */
    @Test fun aSongCountedAndNeverListedStopsNothing() {
        for (counts in listOf(true, false)) {
            shop.counts = counts; shop.lists.clear()
            shop.hidden = setOf("s3"); shop.deleted = setOf("s85")
            make(120)
            assertEquals("$counts", but(120, 85), ids().distinct())
            assertTrue(LibraryTools.halfMade(env).isEmpty())
            shop.lists["Q"] = songs(1..60).toMutableList()
            runBlocking { LibraryTools.continueHalfMade(env, Unfinished.HalfMade("mem", "Q", "Q", songs(1..80), 1)) }
            assertEquals("$counts", but(80), shop.lists.getValue("Q").map { it.id }.distinct())
        }
    }

    /** On a long playlist a whole block is within two in a hundred: the count says that its songs are in, and no reading shows them. */
    @Test fun aBlockTheListingNeverShowsIsNotAddedAgain() {
        for (n in listOf(2500, 5000)) for (step in listOf(1, 20)) {
            shop.step = step; shop.lists.clear(); shop.deleted = setOf("s${n - 2}"); shop.late = 3
            val made = make(n)
            assertEquals("$n in requests of $step", ids().distinct().size, ids().size)
            assertTrue("what is left is named", made.failed.isNotEmpty())
            // Listed again, "Continue" adds what is missing.
            runBlocking { LibraryTools.continueHalfMade(env, LibraryTools.halfMade(env).single()) }
            assertEquals("$n in requests of $step", but(n, n - 2), ids())
            assertTrue(LibraryTools.halfMade(env).isEmpty())
        }
    }

    /** The same page left out of every reading: nothing says which songs are on it, and "Continue" waits. */
    @Test fun continueAddsNoPageAgain() {
        for (n in listOf(2500, 5000)) {
            shop.lists.clear(); shop.lists["Q"] = songs(1..n - 100).toMutableList()
            shop.hidden = (1001..1020).map { "s$it" }.toSet()
            val entry = Unfinished.HalfMade("mem", "Q", "Q", songs(1..n), 1)
            val e = runCatching { runBlocking { LibraryTools.continueHalfMade(env, entry) } }.exceptionOrNull()
            assertEquals("$n", "error_list_not_whole(mem)", e?.message)
            assertEquals("$n", n - 100, shop.lists.getValue("Q").size)
            shop.hidden = emptySet()
            runBlocking { LibraryTools.continueHalfMade(env, entry) }
            assertEquals("$n", but(n), shop.lists.getValue("Q").map { it.id })
        }
    }

    /** The count is as late as the listing: they agree, and songs known to be in are in neither. */
    @Test fun aCountAsLateAsTheListingIsNoProof() {
        shop.deleted = setOf("s85"); shop.behind = 60
        make(120)
        assertEquals(ids().distinct(), ids())
        assertEquals(1, LibraryTools.halfMade(env).size)
        shop.behind = 0
        runBlocking { LibraryTools.continueHalfMade(env, LibraryTools.halfMade(env).single()) }
        assertEquals(but(120, 85), ids())
    }

    /** A second copy that the service did not keep is no song missing from its listing. */
    @Test fun aSecondCopyNotKeptStopsNothing() {
        for (counts in listOf(true, false)) {
            shop.counts = counts; shop.lists.clear(); shop.oneCopy = true; shop.deleted = setOf("s95")
            runBlocking { LibraryTools.createWith(env, shop, "New", "", songs(1..20) + songs(1..100)) }
            assertEquals("$counts", but(100, 95), ids())
            assertTrue("$counts", LibraryTools.halfMade(env).isEmpty())
        }
    }

    /** A service that lists the songs under other ids than the ones they were added by. */
    @Test fun continueKnowsASongUnderAnotherId() {
        for (counts in listOf(true, false)) {
            shop.counts = counts; shop.listsAs = "x"
            shop.lists["Q"] = songs(1..70).toMutableList()
            val done = runBlocking { LibraryTools.continueHalfMade(env, Unfinished.HalfMade("mem", "Q", "Q", songs(1..200), 1)) }
            assertEquals("$counts", but(200), shop.lists.getValue("Q").map { it.id })
            assertEquals("$counts", 130, done.added)
        }
    }

    /** Nobody knows what went in: nothing more is added, every song left is named, and "Continue" stays. */
    @Test fun aPlaylistThatCannotBeReadIsLeftForContinue() {
        shop.step = 20; shop.lostAnswer = 2; shop.unreadable = true
        val made = make(120)
        assertEquals("no song tried again", but(40), ids())
        assertEquals("the block and those after it", 120, made.failed.size)
        val entry = LibraryTools.halfMade(env).single()
        // Still not readable: still there to continue.
        assertTrue(runCatching { runBlocking { LibraryTools.continueHalfMade(env, entry) } }.isFailure)
        assertEquals(1, LibraryTools.halfMade(env).size)
        shop.unreadable = false
        assertEquals(80, runBlocking { LibraryTools.continueHalfMade(env, entry) }.added)
        assertEquals(but(120), ids())
        assertTrue(LibraryTools.halfMade(env).isEmpty())
    }

    /** "Continue" adds what the listing lacks: from half a listing, half the playlist went in again. */
    @Test fun continueTrustsNoShortListing() {
        for (counts in listOf(true, false)) {
            shop.counts = counts; shop.lists.clear(); shop.lists["Q"] = songs(1..60).toMutableList()
            val entry = Unfinished.HalfMade("mem", "Q", "Q", songs(1..80), 1)
            shop.shortReads += 30
            runBlocking { LibraryTools.continueHalfMade(env, entry) }
            assertEquals("$counts", but(80), shop.lists.getValue("Q").map { it.id })
        }
    }
}
