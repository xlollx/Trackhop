package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.IsrcOracle
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.SyncStoppedException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import kotlin.random.Random

/** What a run found is on the disk as it finds it (SearchTrail): a process ended half way does not search it again. */
class SearchTrailTest {
    @get:Rule val tmp = TemporaryFolder()

    /** The engine on [folder], as a process that starts now finds it. */
    private class Started(override val dataDir: File, rest: ContractEnv = ContractEnv()) : Env by rest {
        override val store = FileStore(dataDir)
    }

    /** The target: every seventh song is not there. [at] is told of each search, before it is answered. */
    private inner class Shop(override val searchParallelism: Int) : MemoryService("shop") {
        val asked: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
        var at: (Int) -> Unit = {}
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            // The engine asks for a song in more than one way when it does not find it.
            asked += track.title.filter { it.isDigit() }
            at(asked.size)
            return super.search(ctx, track)
        }
    }

    private val source = MemoryService("source")
    private fun songs(n: Int) = (1..n).map { Track("s$it", "Song number $it", listOf("Band $it")) }
    private val job = SyncJob(id = "j", name = "J", source = PlaylistRef("source", "P", "P"), target = PlaylistRef("shop", "T", "T"))
    private fun shop(n: Int, parallel: Int = 1) = Shop(parallel).also { s ->
        source.lists["P"] = songs(n).toMutableList()
        s.catalogue += songs(n).filter { it.id.drop(1).toInt() % 7 != 0 }.map { it.copy(id = "t" + it.id) }
        s.lists["T"] = ArrayList()
        Providers.testDoubles = listOf(source, s)
    }
    private fun trails(dir: File) = dir.listFiles().orEmpty().filter { it.name.startsWith("searched-") }
    private fun copy(from: File): File = tmp.newFolder().also { to -> from.listFiles().orEmpty().filter { it.isFile }.forEach { it.copyTo(File(to, it.name)) } }

    private val lookups = IsrcOracle.enabled
    @Before fun setUp() { IsrcOracle.enabled = false }
    @After fun tearDown() { IsrcOracle.enabled = lookups; Providers.testDoubles = emptyList() }

    @Test fun aProcessEndedAtAnyMomentSearchesNearlyNothingAgain() {
        val shop = shop(400, parallel = 4)
        val random = Random(2512)
        var folder = tmp.newFolder()
        val before = HashSet<String>()
        repeat(40) { time ->
            shop.asked.clear()
            val stopAt = random.nextInt(1, 40)
            var left: File? = null
            // The folder as it is at that moment is what the ended process leaves behind.
            shop.at = { n -> if (n >= stopAt) synchronized(this) { if (left == null) left = copy(folder) }; if (left != null) throw IllegalStateException("ended") }
            runBlocking { runCatching { SyncEngine(Started(folder)).plan(job, interactive = true) } }
            val again = shop.asked.filter { it in before }
            assertTrue("time $time, ended at search $stopAt: ${again.size} searched again: $again", again.size <= 10)
            before += shop.asked
            folder = left ?: folder
        }
        // The last one goes on to the end, and everything is there.
        shop.at = {}; shop.asked.clear()
        val env = Started(folder)
        val report = runBlocking { SyncEngine(env).run(job) {} }
        assertNull(report.error)
        assertEquals(400 - 57, report.added)
        assertEquals(57, report.unmatched.size)
        assertEquals(400, (before + shop.asked).size)
        assertTrue(trails(folder).isEmpty())
    }

    /** Stopped by the person: what was found meanwhile is kept, not only the last round hundred. */
    @Test fun aRunThatIsStoppedKeepsWhatItFound() {
        val shop = shop(60)
        val env = Started(tmp.newFolder())
        val report = runBlocking { SyncEngine(env).run(job) { p -> if (p.done == 45) throw SyncStoppedException("stopped") } }
        assertEquals("stopped", report.error)
        assertTrue("${env.store.data.matchCache.size}", env.store.data.matchCache.size >= 38)
        assertTrue(trails(env.dataDir).isEmpty())
        val first = shop.asked.toSet(); shop.asked.clear()
        assertNull(runBlocking { SyncEngine(env).run(job) {} }.error)
        // But for the one it was stopped at.
        assertTrue("${shop.asked}", shop.asked.count { it in first } <= 1)
    }

    @Test fun aRunThatEndsWellLeavesNoTrail() {
        shop(30)
        val env = Started(tmp.newFolder())
        assertEquals(26, runBlocking { SyncEngine(env).run(job) {} }.added)
        assertTrue(trails(env.dataDir).isEmpty())
        assertEquals(0, FileStore(env.dataDir).searchesFound)
    }

    @Test fun onlyWhatTheStoreDoesNotKnowIsTaken() {
        val folder = tmp.newFolder()
        val store = FileStore(folder)
        val trail = SearchTrail(store)
        trail.found("a:1>b", "found"); trail.missed("a:2>b"); trail.found("a:3>b", "taken back"); trail.dropped("a:3>b"); trail.found("a:4>b", "engine's")
        // Chosen by the person while the run went on.
        store.putMatches(mapOf("a:4>b" to "mine")); store.flush()
        // The last line was being written.
        trails(folder).single().appendText("[\"a:5>b\",\"cut")
        val next = FileStore(folder)
        assertEquals(mapOf("a:1>b" to "found", "a:4>b" to "mine"), next.data.matchCache)
        assertEquals(setOf("a:2>b"), next.data.missCache.keys)
        assertEquals(Matcher.REVISION, next.autoRevision("a:1>b"))
        assertNull(next.autoRevision("a:4>b"))
        assertTrue(trails(folder).isEmpty())
        // On the disk: the start after that has it too.
        assertEquals("found", FileStore(folder).data.matchCache["a:1>b"])
    }

    /** Another version judges in another way: it searches again. */
    @Test fun aTrailOfAnotherVersionIsNotRead() {
        val folder = tmp.newFolder()
        File(folder, "searched-x.txt").writeText("1 ${Matcher.REVISION + 1} ${Matcher.SERVER_REVISION}\n[\"a:1>b\",\"x\"]\n")
        assertTrue(FileStore(folder).data.matchCache.isEmpty())
        assertFalse(File(folder, "searched-x.txt").exists())
    }

    /** Stopped after the searching and before the plan is whole (here while a second song is looked for again): nothing is lost, no file stays. */
    @Test fun aRunCutShortAfterItsSearchesKeepsThemToo() {
        val hello = Track("s1", "Hello", listOf("Adele"), durationMs = 295_000); val live = Track("s2", "Hello (Live)", listOf("Adele"), durationMs = 300_000)
        var last = false
        // Every song it has for "Hello": both songs take the one there is, and the second is then searched again for the next best.
        val shop = object : MemoryService("shop") {
            override suspend fun search(ctx: Env, track: Track): List<Track> {
                if (last && track.id != "s3") throw kotlinx.coroutines.CancellationException("left")
                if (track.id == "s3") last = true
                return catalogue.filter { it.title.first() == track.title.first() }
            }
        }
        source.lists["P"] = mutableListOf(hello, live, Track("s3", "Another", listOf("Band")))
        shop.catalogue += listOf(hello.copy(id = "t1"), Track("t3", "Another", listOf("Band")))
        shop.lists["T"] = ArrayList()
        Providers.testDoubles = listOf(source, shop)
        val env = Started(tmp.newFolder())
        val left = runBlocking { runCatching { SyncEngine(env).plan(job, interactive = true) }.exceptionOrNull() }
        assertTrue("$left", left is kotlinx.coroutines.CancellationException)
        assertEquals("t3", env.store.data.matchCache["source:s3>shop"])
        assertTrue(trails(env.dataDir).isEmpty())
    }

    /** What is unsure is asked, not remembered: also when the program ends before the question is seen. */
    @Test fun anUnsureMatchIsNotKeptAsASureOne() {
        for (interactive in listOf(true, false)) {
            val shop = shop(0)
            fun song(n: Int, id: String, ms: Long) = Track("$id$n", "Song number $n", listOf("Band $n"), album = "Album", durationMs = ms)
            source.lists["P"] = (1..6).map { song(it, "s", 200_000) }.toMutableList()
            // The second is 20 seconds longer: taken, and asked about.
            shop.catalogue += (1..6).map { song(it, "t", if (it == 2) 220_000 else 200_000) }
            val folder = tmp.newFolder()
            var left: File? = null
            shop.at = { n -> if (n == 6 && left == null) left = copy(folder) }
            val plan = runBlocking { SyncEngine(Started(folder)).plan(job, interactive = interactive) }
            assertEquals(listOf("s2"), plan.uncertain.map { it.source.id })
            val next = FileStore(left!!)
            assertEquals("t1", next.data.matchCache["source:s1>shop"])
            assertNull("interactive $interactive", next.data.matchCache["source:s2>shop"])
        }
    }

    /** A store that is closed (one person's Trackhop started again on a shared server) writes nothing: the trail stays for the one that has the folder now. */
    @Test fun aRunThatEndsAfterItsStoreWasClosedLosesNothing() {
        val folder = tmp.newFolder()
        val old = FileStore(folder)
        val cut = SearchTrail(old); val whole = SearchTrail(old)
        cut.found("a:1>b", "one"); whole.found("a:2>b", "two")
        old.close()
        cut.settle()
        old.putMatches(mapOf("a:2>b" to "two"), auto = true); whole.done()
        assertEquals(mapOf("a:1>b" to "one", "a:2>b" to "two"), FileStore(folder).data.matchCache)
        // Its file taken by that start while it still went on: what it finds from there on can be read too.
        val late = FileStore(folder)
        val slow = SearchTrail(late); slow.found("a:3>b", "three")
        FileStore(folder); assertTrue(trails(folder).isEmpty())
        slow.found("a:4>b", "four")
        assertEquals("four", FileStore(folder).data.matchCache["a:4>b"])
    }

    /** A server that looked at its library after the song was missed may have it now: the miss is as old as its run, not as the start that reads it. */
    @Test fun aMissKeepsItsTime() {
        val folder = tmp.newFolder()
        SearchTrail(FileStore(folder)).missed("a:1>b")
        Thread.sleep(20)
        val scannedAt = System.currentTimeMillis()
        Thread.sleep(20)
        val next = FileStore(folder)
        assertTrue(next.cachedMiss("a", "1", "b"))
        assertFalse(next.cachedMiss("a", "1", "b", scannedAt))
    }

    /** Written and read back: 5,000 songs are no work beside their searches. */
    @Test fun fiveThousandSongsAreQuick() {
        val folder = tmp.newFolder()
        val store = FileStore(folder)
        val trail = SearchTrail(store)
        val began = System.nanoTime()
        repeat(5000) { if (it % 7 == 0) trail.missed("spotify:$it>tidal") else trail.found("spotify:$it>tidal", "t$it") }
        val wrote = (System.nanoTime() - began) / 1_000_000
        val read = System.nanoTime()
        val next = FileStore(folder)
        println("5000 songs: written in $wrote ms, read back in ${(System.nanoTime() - read) / 1_000_000} ms")
        assertEquals(5000, next.searchesFound)
        assertEquals(5000, next.data.matchCache.size + next.data.missCache.size)
        assertTrue("$wrote ms", wrote < 20_000)
    }
}
