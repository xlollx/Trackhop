package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A source track that comes back under another id (a re-release, an id the service or a multi sync's
 * list changed) while the target still holds the song its old id matched (the owner's log, 12/12):
 * the song is not asked about again, the user's choice follows it, and Mirror never takes it off
 * because the new id was not found or is unsure. Two services in memory; notes read by name.
 */
class ChangedSourceIdTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private lateinit var engine: SyncEngine

    /** The song as the target holds it. */
    private val there = Track("d1", "i rest my case", listOf("Kuma the Third"), "Album", 180_000)
    /** The source's track under its old id: the target's song exactly. */
    private val old = Track("s-old", "i rest my case", listOf("Kuma the Third"), "Album", 180_000)
    /** The same song re-released: another album, 12 s longer. Under the 0.82 of "already there", over the 0.70 of a search. */
    private fun reissued(id: String = "s-new") = Track(id, "i rest my case", listOf("Kuma the Third"), "Other Album", 192_000)

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        engine = SyncEngine(env)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun job(mirror: Boolean = false) = SyncJob(
        id = "j", name = "Dark Trap", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"), mirrorRemovals = mirror,
    ).also { env.store.upsertJob(it) }

    private suspend fun run(): SyncReport = engine.run(env.store.job("j")!!)
    private fun key(id: String) = FileStore.cacheKey("msrc", id, "mdst")
    private fun target() = dst.lists.getValue("t").map { it.id }

    /** The first run matched [old] to [there] as found, sure. */
    private suspend fun matchedOnce(mirror: Boolean = false) {
        src.lists["p"] = mutableListOf(old)
        dst.catalogue += there
        dst.lists["t"] = mutableListOf(there)
        job(mirror)
        val first = run()
        assertTrue(first.reviewTracks.isEmpty())
        assertEquals("d1", env.store.cachedMatch("msrc", "s-old", "mdst"))
    }

    /** (a) "Matching of 2: 2 by title and duration … to review 2": the song the target holds is not asked about again. */
    @Test fun aSongBackUnderANewIdIsNotAskedAboutAgain() = runBlocking {
        matchedOnce()
        src.lists["p"] = mutableListOf(reissued())
        val r = run()
        assertTrue(r.reviewTracks.toString(), r.reviewTracks.isEmpty())
        assertTrue(r.unmatchedTracks.isEmpty())
        assertEquals(0, r.added)
        assertEquals(listOf("d1"), target())
        assertEquals("the new id is remembered", "d1", env.store.cachedMatch("msrc", "s-new", "mdst"))
        assertTrue(env.logs.toString(), env.logs.any { "under another id" in it && "i rest my case" in it })
        // And the run after asks nothing either.
        assertTrue(run().reviewTracks.isEmpty())
    }

    /** The user's own choice on the old id (OK in the review) follows the song to its new id. */
    @Test fun theUsersChoiceFollowsTheSongToItsNewId() = runBlocking {
        // Unsure from the start: the target's song is the other edition, so the first run asks.
        src.lists["p"] = mutableListOf(old)
        val edition = reissued("d1")
        dst.catalogue += edition
        dst.lists["t"] = mutableListOf()
        job()
        val first = run()
        assertEquals(listOf("s-old"), first.reviewTracks.map { it.source.id })
        engine.confirmMatches(first.id, first.reviewTracks)
        assertTrue(env.store.hasDecision("msrc", "s-old", "mdst"))
        assertTrue(run().reviewTracks.isEmpty())
        // The source track comes back under a new id, with the same names.
        src.lists["p"] = mutableListOf(old.copy(id = "s-new"))
        val r = run()
        assertTrue(r.reviewTracks.toString(), r.reviewTracks.isEmpty())
        assertEquals(0, r.added)
        assertEquals(listOf("d1"), target())
        assertTrue("the choice is the new id's too", env.store.hasDecision("msrc", "s-new", "mdst"))
        val carried = env.store.data.reviewDecisions.getValue(key("s-new"))
        assertEquals(DecisionKind.KEEP, carried.kind)
        assertEquals("d1", carried.track)
        assertEquals("i rest my case", carried.source?.title)
    }

    /**
     * The saved match made room for newer ones (the store keeps the newest 20,000, the user's choices
     * apart): the user's choice for the track still says which song it is, and nothing is asked again.
     */
    @Test fun theUsersChoiceOutlivesItsSavedMatch() = runBlocking {
        src.lists["p"] = mutableListOf(old)
        dst.catalogue += reissued("d1")
        dst.lists["t"] = mutableListOf()
        job(mirror = true)
        val first = run()
        engine.confirmMatches(first.id, first.reviewTracks)
        env.store.update { it.copy(matchCache = it.matchCache - key("s-old")) }
        // And the search no longer offers the song.
        dst.catalogue.clear()
        val r = run()
        assertTrue(r.reviewTracks.toString(), r.reviewTracks.isEmpty())
        assertTrue(r.unmatchedTracks.isEmpty())
        assertEquals(0, r.removed)
        assertEquals(listOf("d1"), target())
        assertEquals("written again", "d1", env.store.cachedMatch("msrc", "s-old", "mdst"))
    }

    /** (b) Mirror on, the new id not found this time: the song the old id matched stays. */
    @Test fun mirrorKeepsTheSongWhenItsNewIdIsNotFound() = runBlocking {
        matchedOnce(mirror = true)
        // The service no longer offers the song in its searches (pulled, another edition only…).
        dst.catalogue.clear()
        src.lists["p"] = mutableListOf(reissued())
        val r = run()
        assertEquals(r.notes.toString(), 0, r.removed)
        assertEquals(listOf("d1"), target())
        assertTrue("found on the target, not missing", r.unmatchedTracks.isEmpty())
        assertTrue(r.reviewTracks.isEmpty())
        assertEquals("d1", env.store.cachedMatch("msrc", "s-new", "mdst"))
    }

    /**
     * (b) Nothing remembered about the target's entry (added there by hand), and too far from the new
     * id to be taken for it: it is not removed, it is asked about, as an unsure match of the song not found.
     */
    @Test fun mirrorAsksInsteadOfRemovingALookalikeOfASongNotFound() = runBlocking {
        // The same title and artist, 30 s longer, on another album: about 0.5, under any match.
        val lookalike = Track("d9", "I Rest My Case", listOf("Kuma The Third"), "Other Album", 210_000)
        src.lists["p"] = mutableListOf(old)
        dst.lists["t"] = mutableListOf(lookalike)
        job(mirror = true)
        val r = run()
        assertEquals(0, r.removed)
        assertEquals(listOf("d9"), target())
        assertTrue(r.unmatchedTracks.isEmpty())
        val review = r.reviewTracks.single()
        assertEquals("s-old", review.source.id)
        assertEquals("d9", review.chosen.id)
        assertTrue(review.score < env.store.job("j")!!.policy.reviewThreshold)
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_removals_kept_lookalike(1,") })
        assertTrue(env.logs.toString(), env.logs.any { "not removed" in it && "I Rest My Case" in it })
        // An unsure match like any other: OK in the review keeps it, and nothing is asked again.
        engine.confirmMatches(r.id, r.reviewTracks)
        val again = run()
        assertTrue(again.reviewTracks.isEmpty())
        assertEquals(0, again.removed)
        assertEquals(listOf("d9"), target())
    }

    /** A song not found says nothing about another one: Mirror removes what matches nothing, as ever. */
    @Test fun anUnrelatedTrackIsStillRemoved() = runBlocking {
        src.lists["p"] = mutableListOf(Track("a", "Amber Lantern", listOf("Cobalt Raven"), "Glass", 200_000))
        dst.lists["t"] = mutableListOf(Track("x", "Ultra Violet", listOf("Kite Engine"), "Glass", 200_000))
        job(mirror = true)
        val r = run()
        assertEquals(1, r.removed)
        assertEquals(listOf("a"), r.unmatchedTracks.map { it.id })
        assertTrue(r.reviewTracks.isEmpty())
        assertTrue(target().isEmpty())
        // The log names what was not found.
        assertTrue(env.logs.toString(), env.logs.any { "plan ready" in it && "not found 1 (Cobalt Raven – Amber Lantern)" in it })
    }

    /** Another song of the same artist, not found, is not the target's song either. */
    @Test fun anotherSongOfTheSameArtistIsNotALookalike() = runBlocking {
        src.lists["p"] = mutableListOf(Track("a", "Lose Yourself", listOf("Eminem"), "8 Mile", 326_000))
        dst.lists["t"] = mutableListOf(Track("x", "Without Me", listOf("Eminem"), "The Eminem Show", 326_000))
        job(mirror = true)
        val r = run()
        assertEquals(1, r.removed)
        assertTrue(r.reviewTracks.isEmpty())
    }

    /** The user swapped the song for its remix, which the target has: the original goes, as before. */
    @Test fun aSongSwappedForItsRemixIsStillReplaced() = runBlocking {
        matchedOnce(mirror = true)
        val remix = Track("d2", "i rest my case (Night Remix)", listOf("Kuma the Third"), "Remixes", 200_000)
        dst.catalogue += remix
        src.lists["p"] = mutableListOf(Track("s-remix", "i rest my case (Night Remix)", listOf("Kuma the Third"), "Remixes", 200_000))
        val r = run()
        assertEquals(1, r.added)
        assertEquals(1, r.removed)
        assertEquals(listOf("d2"), target())
        assertTrue(r.reviewTracks.isEmpty())
        assertNull(env.store.data.reviewDecisions[key("s-remix")])
    }

    /** The log names the songs to review, with what each was matched to. */
    @Test fun theLogNamesTheSongsToReview() = runBlocking {
        src.lists["p"] = mutableListOf(old)
        dst.catalogue += reissued("d1")
        dst.lists["t"] = mutableListOf()
        job()
        val r = run()
        assertEquals(1, r.reviewTracks.size)
        assertTrue(env.logs.toString(), env.logs.any { "plan ready" in it && "to review 1 (Kuma the Third – i rest my case → Kuma the Third – i rest my case" in it })
    }

    /**
     * The same swap, and the target has no remix: the original stays, but it is not the version the
     * user asked for. Asked about, once, not taken as a sure match without a word.
     */
    @Test fun aSongSwappedForARemixTheTargetLacksIsAskedAbout() = runBlocking {
        matchedOnce(mirror = true)
        src.lists["p"] = mutableListOf(Track("s-remix", "i rest my case (Night Remix)", listOf("Kuma the Third"), "Remixes", 180_000))
        val r = run()
        assertEquals(listOf("d1"), target())
        assertEquals(0, r.added + r.removed)
        assertEquals(listOf("s-remix" to "d1"), r.reviewTracks.map { it.source.id to it.chosen.id })
        assertTrue(r.unmatchedTracks.isEmpty())
        // Mirror keeps the song while the question is open, and the next run does not ask again.
        val next = run()
        assertEquals(0, next.removed)
        assertEquals(listOf("d1"), target())
        assertTrue(next.reviewTracks.isEmpty())
    }
}
