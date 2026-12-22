package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.ReviewDecisions
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Past [FileStore.MAX_MATCHES] the saved matches no run uses any more go, not the oldest saved: the
 * matches a sync uses on every run stayed in the cache only until 20,000 newer ones came after them,
 * then were searched (and asked about) again. Each match carries the day a plan last used it.
 */
class MatchEvictionTest {
    private val day = 24L * 3_600_000
    private val t0 = 1_765_000_000_000L
    private fun dir(): File = Files.createTempDirectory("matches").toFile()
    private fun key(id: String) = FileStore.cacheKey("spotify", id, "tidal")

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    @Test fun aMatchUsedOnEveryRunOutlivesTheOnesNoRunUses() {
        val store = FileStore(dir())
        // Day 0: the bound filled, "used" saved first, so the oldest saved.
        val first = (0 until FileStore.MAX_MATCHES).associate { key("t$it") to "d$it" }
        store.putMatches(first, auto = true, now = t0)
        assertEquals(FileStore.MAX_MATCHES, store.data.matchCache.size)
        // Day 1: a run uses "t0" again (its plan puts again what it used).
        store.putMatches(mapOf(key("t0") to "d0"), auto = true, now = t0 + day)
        // Day 2: ten new matches. The ten least recently used go: not "t0", but the next oldest saved.
        store.putMatches((0 until 10).associate { key("new$it") to "n$it" }, auto = true, now = t0 + 2 * day)
        val cache = store.data.matchCache
        assertEquals(FileStore.MAX_MATCHES, cache.size)
        assertEquals("used every run, kept", "d0", cache[key("t0")])
        for (i in 1..10) assertNull("t$i is no run's, gone", cache[key("t$i")])
        assertEquals("d11", cache[key("t11")])
        assertTrue((0 until 10).all { key("new$it") in cache })
        // What the engine noted about the ones that went, and their marks, go with them.
        assertFalse(key("t1") in store.data.autoMatches)
        assertFalse(key("t1") in store.data.matchUsed)
        assertEquals(FileStore.MAX_MATCHES, store.data.matchUsed.size)
        assertEquals(FileStore.day(t0 + day), store.data.matchUsed[key("t0")])
        // The order stays the one they were saved in (the saved matches list the newest first).
        assertEquals(key("t0"), cache.keys.first())
        assertEquals(key("new9"), cache.keys.last())
    }

    @Test fun pastTheBoundTheLeastRecentlyUsedGoFirstAndTheOldestSavedAmongThoseOfADay() {
        val cache = linkedMapOf("a" to "1", "b" to "2", "c" to "3", "d" to "4", "e" to "5")
        // "a" and "d" used on day 3, "c" on day 5, "b" and "e" never marked (saved before the marks).
        val used = mapOf("a" to 3, "c" to 5, "d" to 3, "gone" to 4)
        val (kept, marks) = FileStore.leastUsedOut(cache, used, max = 2)
        assertEquals("unmarked first, then the oldest saved of day 3", listOf("c", "d"), kept.keys.toList())
        assertEquals(mapOf("c" to 5, "d" to 3), marks)
        val (three, _) = FileStore.leastUsedOut(cache, used, max = 3)
        assertEquals(listOf("a", "c", "d"), three.keys.toList())
        // Within the bound nothing goes: the very same maps.
        val (all, allMarks) = FileStore.leastUsedOut(cache, used, max = 5)
        assertSame(cache, all)
        assertSame(used, allMarks)
        // The marks never outnumber the matches: past that, those of matches no longer saved go.
        assertEquals(mapOf("a" to 3), FileStore.leastUsedOut(linkedMapOf("a" to "1"), used, max = 5).second)
    }

    @Test fun putAgainTheSameDayTheMatchesChangeNothingAndNothingIsWritten() {
        val d = dir()
        val store = FileStore(d)
        val now = System.currentTimeMillis()
        store.putMatches(mapOf(key("a") to "A", key("b") to "B"), auto = true, now = now)
        store.flush()
        val file = File(d, "store.json")
        assertTrue(file.delete())
        val before = store.data
        // The same day's next run uses them again: the state is the one it was.
        store.putMatches(mapOf(key("a") to "A", key("b") to "B"), auto = true, now = now)
        assertSame(before, store.data)
        Thread.sleep(800)
        assertFalse("no write for nothing", file.exists())
        // A day later the marks move: written again.
        store.putMatches(mapOf(key("a") to "A"), auto = true, now = now + day)
        assertEquals(FileStore.day(now + day), store.data.matchUsed[key("a")])
        assertEquals(FileStore.day(now), store.data.matchUsed[key("b")])
        Thread.sleep(800)
        assertTrue(file.exists())
    }

    @Test fun theMarksSurviveARestart() {
        val d = dir()
        FileStore(d).apply {
            putMatches(mapOf(key("a") to "A"), auto = true, now = t0)
            putMatches(mapOf(key("b") to "B"), auto = true, now = t0 + 3 * day)
            flush()
        }
        val again = FileStore(d)
        assertEquals(mapOf(key("a") to FileStore.day(t0), key("b") to FileStore.day(t0 + 3 * day)), again.data.matchUsed)
        assertEquals(listOf(key("a"), key("b")), again.data.matchCache.keys.toList())
        // And they still decide what goes: "a", used longest ago, before "b".
        val (kept, _) = FileStore.leastUsedOut(again.data.matchCache, again.data.matchUsed, max = 1)
        assertEquals(setOf(key("b")), kept.keys)
    }

    @Test fun aStoreWrittenBeforeTheMarksLoadsAndItsMatchesGoTheOldestSavedFirst() {
        val d = dir()
        // An older version's state: matches with the engine's notes, no marks.
        File(d, "store.json").writeText(
            """{"jobs":[],"matchCache":{"${key("old1")}":"O1","${key("old2")}":"O2","${key("old3")}":"O3"},""" +
                """"autoMatches":{"${key("old1")}":"7|O1"},"missCache":{},"settings":{}}""",
        )
        val store = FileStore(d)
        assertEquals(null, store.damagedCopy)
        assertEquals(null, store.readLenientlyCopy)
        assertEquals(listOf("O1", "O2", "O3"), store.data.matchCache.values.toList())
        assertTrue(store.data.matchUsed.isEmpty())
        // A run uses "old3": marked, so the unmarked go before it, the oldest saved first.
        store.putMatches(mapOf(key("old3") to "O3"), auto = true, now = t0)
        val (kept, marks) = FileStore.leastUsedOut(store.data.matchCache, store.data.matchUsed, max = 2)
        assertEquals(listOf(key("old2"), key("old3")), kept.keys.toList())
        assertEquals(mapOf(key("old3") to FileStore.day(t0)), marks)
    }

    /** What an older version reads from the new file: the same json, and a state without the marks. */
    @Serializable
    private data class OlderState(val matchCache: Map<String, String> = emptyMap(), val autoMatches: Map<String, String> = emptyMap())

    @Test fun anOlderVersionReadsTheNewFileAndIgnoresTheMarks() {
        val d = dir()
        FileStore(d).apply { putMatches(mapOf(key("a") to "A"), auto = true, now = t0); flush() }
        val text = File(d, "store.json").readText()
        assertTrue("\"matchUsed\"" in text)
        val older = json.decodeFromString(OlderState.serializer(), text)
        assertEquals(mapOf(key("a") to "A"), older.matchCache)
    }

    @Test fun aMatchChosenByHandOrTakenFromTheServerIsMarkedSoItIsNotTheFirstToGo() {
        val store = FileStore(dir())
        store.upsertJob(SyncJob(id = "j", name = "Mix", source = PlaylistRef("spotify", "p", "p"), target = PlaylistRef("tidal", "t", "t")))
        val now = System.currentTimeMillis()
        assertEquals(1, ReviewDecisions.apply(store, "j", mapOf("s1" to ReviewDecision(DecisionKind.MATCH, "T1", now)), now = now))
        assertEquals("T1", store.data.matchCache[key("s1")])
        assertEquals(FileStore.day(now), store.data.matchUsed[key("s1")])
        // Forgotten in the saved matches: the mark goes with it.
        val entry = SavedMatches.entries(store.data).first { it.sourceId == "s1" }
        SavedMatches.forget(store, entry)
        assertFalse(key("s1") in store.data.matchCache)
        assertFalse(key("s1") in store.data.matchUsed)
        SavedMatches.choose(store, entry, "T2", now = now + day)
        assertEquals("T2", store.data.matchCache[key("s1")])
        assertEquals(FileStore.day(now + day), store.data.matchUsed[key("s1")])
    }

    @Test fun aPlanMarksTheMatchesItUses() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc")
        val dst = MemoryService("mdst")
        Providers.testDoubles = listOf(src, dst)
        val song = Track("s1", "Song", listOf("Band"), "Album", 180_000)
        val there = Track("d1", "Song", listOf("Band"), "Album", 180_000)
        src.lists["p"] = mutableListOf(song)
        dst.catalogue += there
        dst.lists["t"] = mutableListOf(there)
        val k = FileStore.cacheKey("msrc", "s1", "mdst")
        // Saved long ago, before the marks: no mark.
        env.store.update { it.copy(matchCache = mapOf(k to "d1")) }
        env.store.upsertJob(SyncJob(id = "j", name = "Mix", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("mdst", "t", "t")))
        SyncEngine(env).run(env.store.job("j")!!)
        assertEquals("d1", env.store.data.matchCache[k])
        assertEquals(FileStore.day(System.currentTimeMillis()), env.store.data.matchUsed[k])
    }
}
