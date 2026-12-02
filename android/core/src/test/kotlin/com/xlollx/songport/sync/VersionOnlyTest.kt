package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * "Only clean" / "Only explicit" (MatchPolicy.explicitOnly), on top of the old "Prefer clean /
 * explicit": the wanted version where the destination has both, the other version never, a song
 * the destination has only in the other version skipped and listed (not "not found"), and searched
 * again next time. Off, the preference stays a preference, as before.
 */
class VersionOnlyTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private val searched = ArrayList<String>()

    @Before fun setUp() {
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = object : MemoryService("mdst") {
            override suspend fun search(ctx: Env, track: Track): List<Track> = super.search(ctx, track).also { searched += track.title }
        }
        Providers.testDoubles = listOf(src, dst)
        dst.lists["t"] = mutableListOf()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private val clean = MatchPolicy(explicit = -1, explicitOnly = true)
    private val explicitOnly = MatchPolicy(explicit = 1, explicitOnly = true)

    private fun job(policy: MatchPolicy, mirror: Boolean = false) =
        SyncJob(id = "j", name = "J", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"), policy = policy, mirrorRemovals = mirror)
            .also { env.store.upsertJob(it) }

    private val song = Track("s", "Money Trees", listOf("Kendrick Lamar"), durationMs = 386_000, explicit = true)
    private val dirty = Track("xe", "Money Trees", listOf("Kendrick Lamar"), durationMs = 386_000, explicit = true)
    private val radio = Track("xc", "Money Trees", listOf("Kendrick Lamar"), durationMs = 385_000, explicit = false)

    // ------------------------------------------------------------------ the matching

    @Test fun theVersionIsTheServicesMarkElseWhatTheTitleSays() {
        assertEquals(true, Matcher.explicitOf(dirty))
        assertEquals(false, Matcher.explicitOf(radio))
        assertEquals(false, Matcher.explicitOf(Track("1", "Song (Clean)", listOf("A"))))
        assertEquals(false, Matcher.explicitOf(Track("1", "Song [Edited]", listOf("A"))))
        assertEquals(true, Matcher.explicitOf(Track("1", "Song (Explicit Version)", listOf("A"))))
        assertEquals(true, Matcher.explicitOf(Track("1", "Song (Uncensored)", listOf("A"))))
        assertNull(Matcher.explicitOf(Track("1", "Clean Bandit", listOf("A"))))
        // The service's own mark comes first.
        assertEquals(true, Matcher.explicitOf(Track("1", "Song (Clean)", listOf("A"), explicit = true)))
    }

    @Test fun onlyTheOtherVersionScoresNothingAPreferenceOnlyLess() {
        assertEquals(0.0, Matcher.score(song, dirty, clean), 0.0)
        assertTrue(Matcher.score(song, radio, clean) > 0.9)
        // An unmarked song is taken: nothing says it is the other version.
        assertTrue(Matcher.score(song, dirty.copy(explicit = null), clean) > 0.9)
        // The old preference: a little less, never nothing.
        assertTrue(Matcher.score(song, dirty, MatchPolicy(explicit = -1)) > 0.8)
        // Only, but with neither version wanted: nothing changes.
        assertEquals(Matcher.score(song, dirty), Matcher.score(song, dirty, MatchPolicy(explicitOnly = true)), 0.0)
        assertFalse(MatchPolicy(explicitOnly = true).versionOnly)
    }

    @Test fun theRunKeyOfEverySyncStaysWhatItWas() {
        // MatchPolicy as it was before explicitOnly: its hash is the part of the run key it gave.
        data class OldPolicy(val strictness: Int, val explicit: Int, val sameAlbum: Boolean, val studioOnly: Boolean, val artistsMayDiffer: Boolean, val fileNames: Boolean)
        val engine = SyncEngine(env)
        listOf(MatchPolicy(), MatchPolicy(strictness = 1, explicit = -1, sameAlbum = true), MatchPolicy(studioOnly = true, artistsMayDiffer = true, fileNames = true)).forEach { p ->
            assertEquals(OldPolicy(p.strictness, p.explicit, p.sameAlbum, p.studioOnly, p.artistsMayDiffer, p.fileNames).hashCode(), engine.policyKey(p))
        }
        assertTrue(engine.runKey(job(MatchPolicy(explicit = -1))) != engine.runKey(job(clean)))
    }

    // ------------------------------------------------------------------ the engine

    @Test fun theCleanVersionIsTakenWhereTheDestinationHasBoth() = runBlocking {
        dst.catalogue += listOf(dirty, radio)
        src.lists["p"] = mutableListOf(song)
        val r = SyncEngine(env).run(job(clean))
        assertEquals(listOf("xc"), dst.lists["t"]!!.map { it.id })
        assertEquals(1, r.added)
        assertTrue(r.noVersion.isEmpty())
    }

    @Test fun aSongWithOnlyTheOtherVersionIsSkippedListedAndLookedForAgain() = runBlocking {
        dst.catalogue += dirty
        src.lists["p"] = mutableListOf(song, Track("o", "Other", listOf("Band"), explicit = false))
        dst.catalogue += Track("xo", "Other", listOf("Band"), explicit = false)
        val engine = SyncEngine(env)
        val r = engine.run(job(clean))
        assertEquals(listOf("xo"), dst.lists["t"]!!.map { it.id })
        assertEquals(listOf("s"), r.noVersion.map { it.id })
        assertTrue(r.unmatchedTracks.isEmpty())
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("note_no_clean_version(1,mdst,") })
        // Not a miss: another sync to the same service, without the option, still finds it.
        assertFalse(env.store.cachedMiss("msrc", "s", "mdst"))
        // The service gets a clean version: the next run adds it.
        dst.catalogue += radio
        searched.clear()
        val again = engine.run(job(clean))
        assertEquals(listOf("Money Trees"), searched)
        assertEquals(listOf("xo", "xc"), dst.lists["t"]!!.map { it.id })
        assertTrue(again.noVersion.isEmpty())
    }

    @Test fun onlyExplicitReadsTheTitleWhereTheServiceGivesNoMark() = runBlocking {
        val plain = Track("p1", "Song", listOf("Band"))
        dst.catalogue += listOf(Track("y1", "Song (Clean)", listOf("Band")), Track("y2", "Song (Explicit)", listOf("Band")))
        src.lists["p"] = mutableListOf(plain)
        SyncEngine(env).run(job(explicitOnly))
        assertEquals(listOf("y2"), dst.lists["t"]!!.map { it.id })
    }

    @Test fun aServiceThatMarksNothingAddsAsItIsAndSaysSo() = runBlocking {
        dst.catalogue += dirty.copy(explicit = null)
        src.lists["p"] = mutableListOf(song)
        val r = SyncEngine(env).run(job(clean))
        assertEquals(listOf("xe"), dst.lists["t"]!!.map { it.id })
        assertTrue(r.notes.contains("note_version_unmarked(mdst)"))
    }

    @Test fun aMatchOfBeforeIsCheckedAgainButTheUsersChoiceStays() = runBlocking {
        dst.catalogue += listOf(dirty, radio)
        src.lists["p"] = mutableListOf(song)
        // Remembered from a sync without the option: the explicit one.
        env.store.putMatches(mapOf(FileStore.cacheKey("msrc", "s", "mdst") to "xe"), auto = true)
        SyncEngine(env).run(job(clean))
        assertEquals(listOf("xc"), dst.lists["t"]!!.map { it.id })
        assertEquals("xc", env.store.cachedMatch("msrc", "s", "mdst"))

        // Chosen by the user: kept, whatever its version.
        dst.lists["t"] = mutableListOf()
        val key = FileStore.cacheKey("msrc", "s", "mdst")
        env.store.putMatches(mapOf(key to "xe"))
        env.store.update { d -> d.copy(reviewDecisions = d.reviewDecisions + (key to ReviewDecision(DecisionKind.MATCH, "xe", 1L))) }
        SyncEngine(env).run(job(clean))
        assertEquals(listOf("xe"), dst.lists["t"]!!.map { it.id })
    }

    @Test fun theOtherVersionAlreadyThereStaysAndCountsAsThere() = runBlocking {
        dst.catalogue += listOf(dirty, radio)
        src.lists["p"] = mutableListOf(song)
        dst.lists["t"] = mutableListOf(dirty)
        val r = SyncEngine(env).run(job(clean, mirror = true))
        assertEquals(listOf("xe"), dst.lists["t"]!!.map { it.id })
        assertEquals(0, r.added)
        assertEquals(0, r.removed)
    }

    @Test fun offThePreferenceStaysAPreference() = runBlocking {
        dst.catalogue += dirty
        src.lists["p"] = mutableListOf(song)
        val r = SyncEngine(env).run(job(MatchPolicy(explicit = -1)))
        assertEquals(listOf("xe"), dst.lists["t"]!!.map { it.id })
        assertTrue(r.noVersion.isEmpty())
        assertTrue(r.notes.none { it.startsWith("note_no_clean_version") || it.startsWith("note_version_unmarked") })
    }

    @Test fun onTheSameAccountTheSongsOwnMarkDecides() = runBlocking {
        // Two playlists of one account: each song is its own match, nothing searched.
        src.lists["p"] = mutableListOf(song, Track("k", "Kids Song", listOf("Band"), explicit = false))
        src.lists["t"] = mutableListOf()
        val j = SyncJob(id = "same", name = "Same", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("msrc", "t", "t"), policy = clean).also { env.store.upsertJob(it) }
        val r = SyncEngine(env).run(j)
        assertEquals(listOf("k"), src.lists["t"]!!.map { it.id })
        assertEquals(listOf("s"), r.noVersion.map { it.id })
    }
}
