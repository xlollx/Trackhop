package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.Named
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The review's choices and a configuration file (or an encrypted backup, which is the same file):
 * the file carries them, and bringing one in never puts back the match a choice made here replaced.
 */
class ConfigChoicesTest {
    private val k = FileStore.cacheKey("msrc", "s", "mdst")

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun file(match: String?, choice: ReviewDecision? = null, ignored: Boolean = false) = ConfigBackup.Snapshot(
        matchCache = listOfNotNull(match?.let { k to it }).toMap(), ignoredTracks = if (ignored) setOf(k) else emptySet(),
        reviewDecisions = listOfNotNull(choice?.let { k to it }).toMap(), serverKeys = com.xlollx.songport.sync.ServerKeys.REVISION,
    )

    /** Exported, then the wrong match "d" corrected by hand to "c", then the older file brought back in. */
    @Test fun anOlderFileDoesNotPutBackTheMatchCorrectedByHand() {
        val env = ContractEnv()
        env.store.putMatches(mapOf(k to "c"))
        env.store.recordDecisions(mapOf(k to ReviewDecision(DecisionKind.MATCH, "c", 100L)))
        // A file of 2.4.5 and older carries no choices; one that ignored the track neither.
        ConfigBackup.import(env, file("d"))
        assertEquals("c", env.store.cachedMatch("msrc", "s", "mdst"))
        ConfigBackup.import(env, file(null, ignored = true))
        assertFalse(env.store.isIgnored("msrc", "s", "mdst"))
        // Another track of the file, with no choice here, comes in as before.
        ConfigBackup.import(env, file("d").let { it.copy(matchCache = it.matchCache + (FileStore.cacheKey("msrc", "other", "mdst") to "x")) })
        assertEquals("x", env.store.cachedMatch("msrc", "other", "mdst"))
    }

    @Test fun ofTwoChoicesTheNewestWins() {
        val older = ContractEnv()
        older.store.putMatches(mapOf(k to "c"))
        older.store.recordDecisions(mapOf(k to ReviewDecision(DecisionKind.MATCH, "c", 100L)))
        ConfigBackup.import(older, file("d", ReviewDecision(DecisionKind.MATCH, "d", 200L)))
        assertEquals("d", older.store.cachedMatch("msrc", "s", "mdst"))
        assertEquals(200L, older.store.data.reviewDecisions.getValue(k).at)

        val newer = ContractEnv()
        newer.store.putMatches(mapOf(k to "c"))
        newer.store.recordDecisions(mapOf(k to ReviewDecision(DecisionKind.MATCH, "c", 300L)))
        ConfigBackup.import(newer, file("d", ReviewDecision(DecisionKind.MATCH, "d", 200L)))
        assertEquals("c", newer.store.cachedMatch("msrc", "s", "mdst"))
        assertEquals(300L, newer.store.data.reviewDecisions.getValue(k).at)

        // Ignored here, a song chosen for it later on the device that wrote the file: no longer ignored.
        val ignoring = ContractEnv()
        ignoring.store.putIgnored("msrc", "s", "mdst")
        ignoring.store.recordDecisions(mapOf(k to ReviewDecision(DecisionKind.IGNORE, null, 100L)))
        ConfigBackup.import(ignoring, file("d", ReviewDecision(DecisionKind.MATCH, "d", 200L)))
        assertFalse(ignoring.store.isIgnored("msrc", "s", "mdst"))
        assertEquals("d", ignoring.store.cachedMatch("msrc", "s", "mdst"))
    }

    /** "OK, it is right" on a live take in place of the studio one, then a new phone restored from the file. */
    @Test fun aMatchKeptInTheReviewIsNotAskedAgainAfterARestore() = runBlocking {
        val studio = Track("s", "Hello", listOf("Adele"), durationMs = 295_000)
        val live = Track("v", "Hello (Live)", listOf("Adele"), durationMs = 300_000)
        val src = MemoryService("msrc"); val dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        src.lists["p"] = mutableListOf(studio)
        dst.lists["t"] = mutableListOf(live)
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t"))
        val phone = ContractEnv()
        phone.store.upsertJob(job)
        phone.store.putMatches(mapOf(k to "v"), auto = true)
        assertEquals("asked while nothing was said", listOf("s"), SyncEngine(phone).run(job).reviewTracks.map { it.source.id })
        phone.store.recordDecisions(mapOf(k to ReviewDecision(DecisionKind.KEEP, "v", 100L, Named.of(studio), Named.of(live))))
        assertTrue(SyncEngine(phone).run(job).reviewTracks.isEmpty())

        val restored = ContractEnv()
        ConfigBackup.import(restored, ConfigBackup.read(ConfigBackup.export(phone, "test")), replacesOther = true)
        assertEquals(DecisionKind.KEEP, restored.store.data.reviewDecisions.getValue(k).kind)
        assertTrue(SyncEngine(restored).run(restored.store.job("j")!!).reviewTracks.isEmpty())
    }
}
