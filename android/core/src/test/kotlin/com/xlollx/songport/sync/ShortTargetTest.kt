package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A sync of one playlist into another whose target lists fewer songs than it holds, on a service that takes a
 * song twice: what was there before and is not listed now is not added a second time while its service
 * counts it ([TargetSongs]), and one that is really gone is back in the end.
 */
class ShortTargetTest {
    /** A target that holds more than it says. */
    private class Shelf : MemoryService("std") {
        /** Entries that it counts and does not list. */
        val hidden = HashSet<String>()
        /** It gives its playlists without a count. */
        var countless = false
        /** Listing and count as they were at that moment, for so many more listings. */
        private var old = emptyList<Track>()
        private var oldReads = 0
        /** It keeps one copy of a song. */
        var oneCopy = false
        /** The block that has this song is taken up to it, then fails. */
        var breaksAt: String? = null
        /** How many listings after such a failure still are the one of before it. */
        var lateAfterFailure = 0
        var reads = 0
        fun freeze(was: List<Track>, reads: Int = 1_000) { old = was; oldReads = reads }
        fun thaw() { oldReads = 0 }
        private fun now(id: String): List<Track> = if (oldReads > 0) old else lists.getValue(id)
        override val requiresAuth get() = true
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(trackCount = if (countless) -1 else now(it.id).size) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            reads++
            super.tracks(ctx, playlistId)
            return now(playlistId).filter { it.id !in hidden }.also { if (oldReads > 0) oldReads-- }
        }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            val at = tracks.indexOfFirst { it.id == breaksAt }
            if (at >= 0) {
                if (tracks.size > 1) { freeze(lists.getValue(playlistId).toList(), lateAfterFailure); lists.getValue(playlistId) += tracks.take(at) }
                throw ProviderException("no such song (HTTP 404)")
            }
            super.addTracks(ctx, playlistId, if (oneCopy) tracks.filter { t -> lists.getValue(playlistId).none { it.id == t.id } } else tracks)
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var engine: SyncEngine
    private lateinit var src: MemoryService
    private lateinit var dst: Shelf
    private val reread = shrinkRereadMs
    private var now = 1_800_000_000_000L

    @Before fun setUp() { shrinkRereadMs = 0; fresh(200) }
    @After fun tearDown() { Providers.testDoubles = emptyList(); shrinkRereadMs = reread }

    private fun song(p: String, n: Int) = Track("$p$n", "Song number $n", listOf("Band"), "Album", 200_000)

    /** The first [n] songs of the source, an empty target, a sync that has not run. */
    private fun fresh(n: Int, mirror: Boolean = false) {
        env = ContractEnv(); engine = SyncEngine(env, clock = { now })
        src = MemoryService("sts"); dst = Shelf()
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = (1..n).mapTo(ArrayList()) { song("s", it) }
        dst.catalogue += (1..400).map { song("d", it) }
        dst.lists["t"] = ArrayList()
        env.store.upsertJob(SyncJob("j", "copy", PlaylistRef("sts", "p", "p"), PlaylistRef("std", "t", "t"), mirrorRemovals = mirror))
    }

    private fun later(minutes: Int) { now += minutes * 60_000L }
    private fun run(unattended: Boolean = false): SyncReport = runBlocking { engine.run(env.store.job("j")!!, unattended) }.also { assertTrue(it.error, it.ok) }
    private fun there() = dst.lists.getValue("t").map { it.id }
    private fun doubles() = there().size - there().toSet().size
    private fun lacks() = src.lists.getValue("p").map { "d" + it.id.drop(1) } - there().toSet()
    private fun hide(n: Int, from: Int = 60) { dst.hidden += (from until from + n).map { "d$it" } }
    private fun gone(vararg n: Int) { dst.lists.getValue("t").removeAll { t -> n.any { "d$it" == t.id } } }
    private fun waits(r: SyncReport) = r.notes.filter { it.startsWith("note_adds_wait") }

    /** The first run, and one a day later that finds everything in place. */
    private fun settled(n: Int = 200, mirror: Boolean = false) {
        fresh(n, mirror)
        assertEquals(n, run().added)
        later(24 * 60)
        assertEquals(0, run().added)
        later(24 * 60)
    }

    // ------------------------------------------------------------ not listed, and there

    @Test fun aListingShorterThanItsCountAddsNothingTwice() {
        for (mirror in listOf(false, true)) for (n in listOf(5, 50, 90)) {
            settled(mirror = mirror)
            hide(n)
            for (run in 1..3) {
                val r = run()
                assertEquals("mirror $mirror, $n not listed, run $run", 0, doubles())
                assertEquals(listOf("note_adds_wait_listing($n,std,${200 - n},200)"), waits(r))
                later(60)
            }
            dst.hidden.clear()
            val r = run()
            assertEquals(0, r.added); assertEquals(emptyList<String>(), waits(r))
            assertEquals(200, there().size)
        }
    }

    /** The second reading of the same run has them. */
    @Test fun aPageMissingFromOneReadingIsNoMatter() {
        settled()
        dst.shortReads += 150
        val r = run()
        assertEquals(0, r.added); assertEquals(0, doubles()); assertEquals(emptyList<String>(), waits(r))
    }

    /** Songs new in the source go in while the others wait. */
    @Test fun whatIsNewGoesInAllTheSame() {
        settled()
        hide(5)
        src.lists.getValue("p") += (201..203).map { song("s", it) }
        assertEquals(3, run().added)
        assertEquals(0, doubles()); assertEquals(emptyList<String>(), lacks())
    }

    @Test fun aServiceThatGivesNoCount() {
        for (n in listOf(5, 50, 90)) {
            fresh(200)
            dst.countless = true
            run(); later(24 * 60); run(); later(24 * 60)
            hide(n)
            val r = run()
            assertEquals("$n not listed", 0, doubles())
            assertEquals(listOf("note_adds_wait_uncounted($n,std)"), waits(r))
            dst.hidden.clear()
            later(60)
            assertEquals(0, run().added)
            assertEquals(200, there().size)
        }
    }

    @Test fun listingAndCountBothOfBeforeTheLastRun() {
        // The run after, and one after a run that saw them all.
        for (seen in listOf(false, true)) {
            fresh(56)
            run()
            later(24 * 60)
            val before = dst.lists.getValue("t").toList()
            src.lists.getValue("p") += (57..80).map { song("s", it) }
            assertEquals(24, run().added)
            later(20)
            if (seen) { assertEquals(0, run().added); later(20) }
            dst.freeze(before)
            repeat(3) { run(); assertEquals("seen $seen", 0, doubles()); later(20) }
            dst.thaw()
            run()
            assertEquals(80, there().size); assertEquals(0, doubles())
        }
    }

    /** O4: the 75th of 80 is refused, and the listing read after the failure is the one of before it. */
    @Test fun aBlockThatFailsWhileTheListingIsBehind() {
        fresh(80)
        dst.breaksAt = "d75"; dst.lateAfterFailure = 1
        run()
        assertEquals(0, doubles())
        assertEquals(listOf("d75"), lacks())
    }

    /** A stated limit: listing and count both of before the block for two readings running. Nothing the service says tells them from a block that was refused whole. */
    @Test fun aBlockThatFailsWhileTheServiceIsBehindForLong() {
        fresh(80)
        dst.breaksAt = "d75"; dst.lateAfterFailure = 2
        run()
        assertEquals(24, doubles()); assertEquals(listOf("d75"), lacks())
        later(24 * 60); run()
        assertEquals("and no more", 24, doubles())
    }

    /** The same with a count that is right: the block waits for a listing that has it, and what did not go in is added then. */
    @Test fun aBlockThatFailsWhileOnlyTheListingIsBehind() {
        fresh(80)
        dst.breaksAt = "d75"
        // As if its last songs came to the listing hours later.
        hide(24, from = 51)
        run()
        assertEquals(74, there().size); assertEquals(0, doubles())
        later(60)
        run()
        assertEquals(0, doubles())
        dst.hidden.clear()
        later(60)
        run()
        assertEquals(listOf("d75"), lacks()); assertEquals(0, doubles())
    }

    @Test fun aServiceThatKeepsOneCopyStaysAsItWas() {
        settled()
        dst.oneCopy = true
        hide(50)
        repeat(4) { run(); assertEquals(200, there().size); later(4 * 60) }
        gone(3); dst.hidden.clear()
        repeat(3) { run(); later(7 * 60) }
        assertEquals(emptyList<String>(), lacks()); assertEquals(0, doubles())
    }

    // ------------------------------------------------------------ not listed, and gone

    @Test fun aSongTakenOutThatLeftTheCountIsBackAtOnce() {
        settled()
        gone(3, 70, 150)
        val r = run()
        assertEquals(3, r.added); assertEquals(emptyList<String>(), waits(r))
        assertEquals(emptyList<String>(), lacks()); assertEquals(0, doubles())
    }

    /** Some are gone and others not listed: which ones, nobody can tell. All of them wait, and none is lost. */
    @Test fun oneThatIsGoneAmongThoseThatAreNotListed() {
        settled()
        gone(3); hide(5)
        assertEquals(0, run().added)
        later(5 * 60)
        assertEquals(0, run().added)
        dst.hidden.clear()
        later(30)
        run(); later(6 * 60); run()
        assertEquals(emptyList<String>(), lacks()); assertEquals(0, doubles())
    }

    /** A page missing at one daily run after the other, and the service counts its songs all the while: they wait, and none goes in twice. */
    @Test fun aPageMissingForDaysThatIsStillCounted() {
        for (n in listOf(5, 50)) {
            settled()
            hide(n)
            repeat(5) {
                val r = run()
                assertEquals("$n not listed, day $it", 0, r.added); assertEquals(n, r.addsWaiting)
                assertEquals(listOf("note_adds_wait_listing($n,std,${200 - n},200)"), waits(r))
                later(24 * 60)
            }
            dst.hidden.clear()
            val r = run()
            assertEquals(0, r.added); assertEquals(0, r.addsWaiting); assertEquals(0, doubles())
            later(24 * 60)
            assertEquals(0, run().added)
        }
    }

    /** And once the service no longer counts them, they are gone: added again, however long the page was missing. */
    @Test fun aPageMissingForDaysThatLeavesTheCount() {
        for (days in listOf(0, 1, 5)) {
            settled()
            hide(5)
            repeat(days + 1) { assertEquals(0, run().added); later(24 * 60) }
            gone(60, 61, 62, 63, 64); dst.hidden.clear()
            repeat(3) { run(); later(7 * 60) }
            assertEquals("after $days days", emptyList<String>(), lacks()); assertEquals(0, doubles())
        }
    }

    /** Without a count only time can tell: six hours, once. */
    @Test fun withoutACountAGapThatLastsIsBelievedOnce() {
        settled()
        dst.countless = true
        hide(5)
        assertEquals(0, run().added)
        later(5 * 60 + 59)
        assertEquals(0, run().added)
        later(1)
        assertEquals(5, run().added)
        repeat(6) { later(7 * 60); assertEquals(0, run().added) }
    }

    /** The price: a song the person took out is not put back while others are hidden. It is when those are listed again. */
    @Test fun aSongTakenOutWhileOthersAreHiddenWaitsForThem() {
        settled()
        hide(50); run(); later(24 * 60)
        gone(3)
        repeat(3) { assertEquals(0, run().added); later(24 * 60) }
        dst.hidden.clear()
        repeat(2) { run(); later(7 * 60) }
        assertEquals(emptyList<String>(), lacks()); assertEquals(0, doubles())
    }

    // ------------------------------------------------------------ a sync of before 2.6.0

    /** Months of runs, and nothing remembered of the target. */
    private fun ofBefore() {
        settled()
        env.store.update { it.copy(targetSongs = emptyMap()) }
        PlaylistHistory.settle(); PlaylistHistory.delete(env, "std", "t")
    }

    /** Its first run here finds a short listing: its saved matches say what was there, and that gap is not taken for how the playlist is. */
    @Test fun theFirstRunAfterTheUpdate() {
        ofBefore()
        hide(5)
        assertEquals(0, run().added)
        dst.hidden.clear(); later(60)
        hide(5, from = 100)
        assertEquals("5 other songs at the next run", 0, run().added)
        dst.hidden.clear(); later(60)
        assertEquals(0, run().added); assertEquals(0, doubles())
    }

    /** A match may come from another sync: a song that was never there waits a few hours at most, also where the playlist always counts some more. */
    @Test fun aSavedMatchIsNoProofForLong() {
        ofBefore()
        dst.lists.getValue("t") += (301..302).map { song("d", it) }; hide(2, from = 301)
        gone(3)
        assertEquals(0, run().added)
        later(24 * 60)
        assertEquals(1, run().added)
        assertEquals(emptyList<String>(), lacks()); assertEquals(0, doubles())
    }

    private fun readings(): Int { val before = dst.reads; assertEquals(0, run().added); later(60); return dst.reads - before }
    private fun again() = env.logs.filter { "reading it again" in it }

    /** Songs of the source kept out by a choice still have their match: they are not missing from the target, and it is read once. */
    @Test fun aSongKeptOutIsNotLookedFor() {
        ofBefore()
        gone(3, 70)
        env.store.update { it.copy(ignoredTracks = setOf("s3", "s70").mapTo(HashSet()) { s -> com.xlollx.songport.data.FileStore.cacheKey("sts", s, "std") }) }
        repeat(4) { assertEquals("198 listed and 198 counted, run $it", 1, readings()) }
        assertEquals(emptyList<String>(), again())
    }

    /** Two that it counts and never lists, and everything the source has is there: a second reading could change nothing. */
    @Test fun aSmallGapThatLastsCostsNothing() {
        ofBefore()
        dst.lists.getValue("t") += (301..302).map { song("d", it) }; hide(2, from = 301)
        repeat(4) { assertEquals("200 listed and 202 counted, run $it", 1, readings()) }
        assertEquals(emptyList<String>(), again())
        // A song new in the source goes in, and does not make it look again for those two.
        src.lists.getValue("p") += song("s", 201)
        val before = dst.reads
        assertEquals(1, run().added); assertEquals(1, dst.reads - before)
    }

    /** Two songs of the source that the service took and never lists, known since then: the same. */
    @Test fun songsKnownToBeThereAndNeverListed() {
        ofBefore()
        hide(2, from = 100)
        env.store.putPresentUnlisted("std", "t", listOf("d100", "d101"))
        repeat(4) { assertEquals(1, readings()) }
        assertEquals(0, doubles())
    }

    /** The service gave some songs other ids: they are there, by their names. */
    @Test fun songsListedUnderOtherIds() {
        ofBefore()
        dst.lists["t"] = there().mapTo(ArrayList()) { id -> song("d", id.drop(1).toInt()).let { if (it.id in setOf("d5", "d6")) it.copy(id = "new-" + it.id) else it } }
        repeat(3) { assertEquals(1, readings()) }
        assertEquals(200, there().size)
    }

    /** Where it can change what is added it is read again, and the log says for how many songs. */
    @Test fun theLineSaysWhy() {
        settled()
        hide(5)
        assertEquals(2, readings())
        assertTrue("${again()}", again().single().endsWith("std lists 195 tracks and counts 200, without 5 tracks of the source that were there before: reading it again"))
        // Out of the count too: the numbers agree, and the songs are what it is about.
        settled()
        gone(3)
        run()
        assertTrue("${again()}", again().single().endsWith("std lists 199 tracks and counts 199, without 1 track of the source that was there before: reading it again"))
    }

    /** Whole listing, whole count: nothing waits. */
    @Test fun theFirstRunAfterTheUpdateOnAWholeListing() {
        ofBefore()
        gone(3, 70)
        assertEquals(2, run().added); assertEquals(0, doubles())
    }

    // ------------------------------------------------------------ the first runs

    @Test fun aFirstRunAddsWhatItAlwaysDid() {
        // A new playlist.
        fresh(200)
        env.store.upsertJob(env.store.job("j")!!.let { it.copy(target = it.target.copy(playlistId = null, playlistName = "new")) })
        assertEquals(200, run().added)
        // One with songs of its own, some of them counted and never listed.
        fresh(200)
        dst.lists["t"] = (1..50).mapTo(ArrayList()) { song("d", it) }
        dst.lists.getValue("t") += (301..303).map { song("d", it) }
        dst.hidden += listOf("d301", "d302", "d303")
        val r = run()
        assertEquals(150, r.added); assertEquals(emptyList<String>(), waits(r))
        later(24 * 60)
        assertEquals(0, run().added); assertEquals(emptyList<String>(), waits(run()))
    }

    @Test fun thePreviewSaysTheSameAndChangesNothing() = runBlocking<Unit> {
        settled()
        hide(50)
        val before = env.store.data
        val p = engine.plan(env.store.job("j")!!, createTarget = false, interactive = true)
        assertEquals(0, p.toAdd.size)
        assertTrue(p.notes.toString(), "note_adds_wait_listing(50,std,150,200)" in p.notes)
        assertEquals(before, env.store.data)
    }

    /** Under half of it: the run stops as it did, and the yes given in the preview adds them all. */
    @Test fun runAnywayAddsThemAll() = runBlocking<Unit> {
        settled()
        hide(120)
        assertFalse(engine.run(env.store.job("j")!!).ok)
        assertEquals(120, engine.plan(env.store.job("j")!!, createTarget = false, interactive = true).toAdd.size)
        env.store.confirmTargetShrink("j")
        assertEquals(120, run().added)
    }

    /** With a source that says it has not changed, a scheduled run would do nothing for a day. */
    @Test fun aScheduledRunComesBackToThoseThatWait() {
        settled()
        hide(5)
        src.versions["p"] = "v1"
        run(); later(1); run(unattended = true)
        gone(*(60..64).toList().toIntArray()); dst.hidden.clear()
        later(6 * 60)
        assertEquals(5, run(unattended = true).added)
    }

    // ------------------------------------------------------------ everything at once

    /**
     * Pages lost for hours or days, songs taken out by the user, songs new in the source, listings and counts of
     * before the last run, runs without a count, drawn by lot: no song twice, and in the end
     * none is missing. Only songs that a run has listed are taken out: one
     * never listed after it was added is left alone for a month, as before.
     */
    @Test fun thousandsOfRuns() {
        var runs = 0; val wrong = ArrayList<String>()
        for (seed in 1..150) {
            val lot = java.util.Random(seed.toLong())
            settled(40 + lot.nextInt(60), mirror = seed % 2 == 0)
            var next = src.lists.getValue("p").size + 1
            var pageUntil = 0L; var oldUntil = 0L
            /** What the last run listed; the playlist before the last run, when that added to it. */
            var seen = there(); var before: List<Track>? = null
            val done = ArrayList<String>()
            for (n in 1..24) {
                var calm = dst.hidden.isEmpty() && oldUntil == 0L
                if (now >= pageUntil) dst.hidden.clear()
                if (now >= oldUntil) { dst.thaw(); oldUntil = 0 }
                // Without a count only the hours can tell: never two such runs with a page missing.
                dst.countless = !dst.countless && lot.nextInt(6) == 0
                if (dst.countless) done += "$n:no count"
                when (lot.nextInt(6)) {
                    0 -> if (calm) { hide(1 + lot.nextInt(12), 1 + lot.nextInt(20)); pageUntil = now + (1 + lot.nextInt(60)) * 3_600_000L; done += "$n:hidden ${dst.hidden}" }
                    1 -> if (calm) seen[lot.nextInt(seen.size)].let { gone(it.drop(1).toInt()); done += "$n:out $it" }
                    2 -> repeat(1 + lot.nextInt(5)) { src.lists.getValue("p") += song("s", next++); done += "$n:new ${next - 1}" }
                    3 -> before?.takeIf { calm }?.let { dst.freeze(it); oldUntil = now + 2 * 3_600_000L; done += "$n:of before" }
                }
                val was = dst.lists.getValue("t").toList()
                run(); runs++
                calm = dst.hidden.isEmpty() && oldUntil == 0L
                if (calm) seen = was.map { it.id }
                before = if (there().size > was.size) was else null
                later(20 + lot.nextInt(if (oldUntil == 0L && !dst.countless) 600 else 100))
                if (doubles() > 0) { wrong += "lot $seed, twice ${doubles()}: $done"; break }
            }
            dst.hidden.clear(); dst.thaw(); dst.countless = false
            repeat(3) { run(); later(7 * 60) }
            if (lacks().isNotEmpty()) wrong += "lot $seed, lost ${lacks()}: $done"
        }
        assertTrue("$runs", runs > 3_000 || wrong.isNotEmpty())
        assertEquals("of $runs runs", "", wrong.joinToString("\n"))
    }
}
