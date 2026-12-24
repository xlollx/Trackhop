package com.xlollx.songport

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The saved state is read, and every sync's work set again, off the main thread when the process starts. */
class AppStartTest {
    @Test fun theCallerNeverWaitsAndTheStepsKeepTheirOrder() = runBlocking {
        val gate = CountDownLatch(1)
        val ran = Collections.synchronizedList(ArrayList<String>())
        val threads = Collections.synchronizedSet(HashSet<Thread>())
        fun step(name: String) = name to { threads += Thread.currentThread(); ran += name; Unit }
        val start = AppStart()
        start.begin(listOf("read" to { gate.await(10, TimeUnit.SECONDS); ran += "read"; Unit }, step("recover"), step("schedule")))
        // Still reading: the caller is already here, and a worker waits.
        assertEquals(emptyList<String>(), ran.toList())
        val worker = async { start.await(); ran.toList() }
        gate.countDown()
        assertEquals(listOf("read", "recover", "schedule"), worker.await())
        assertFalse(Thread.currentThread() in threads)
    }

    @Test fun aStepThatFailsStopsNeitherTheOthersNorTheWorkers() = runBlocking {
        val failed = Collections.synchronizedList(ArrayList<String>())
        var scheduled = false
        val start = AppStart()
        start.begin(listOf("recover" to { throw IllegalStateException("unreadable") }, "schedule" to { scheduled = true })) { name, _ -> failed += name }
        start.await()
        assertTrue(scheduled)
        assertEquals(listOf("recover"), failed.toList())
    }

    @Test fun aWorkerDoesNotWaitForever() = runBlocking { AppStart().await(atMostMs = 50) }

    /** The application's onCreate runs on the main thread: nothing in it may read the store or go through the syncs outside [AppStart.begin]. */
    @Test fun theApplicationReadsNothingOnTheMainThread() {
        val source = File("src/main/java/com/xlollx/songport/SongportApp.kt").readText()
        val main = source.substringAfter("super.onCreate()").substringBefore("AppStart.current.begin")
        val direct = main.lines().filter { ("Store.get" in it || "applyAll" in it || "CollectionUi.recover" in it) && "preview = {" !in it }
        assertEquals(emptyList<String>(), direct)
    }

    /** The tap on the icon: the first frame is drawn before the saved state is read, seconds when it is large. */
    @Test fun theFirstScreenWaitsForNoState() {
        val source = File("src/main/java/com/xlollx/songport/MainActivity.kt").readText()
        fun body(of: String) = source.substringAfter(of).substringBefore("\n    }\n").lines()
        assertEquals("onCreate", emptyList<String>(), body("override fun onCreate(").filter { "Store.get" in it || "handleIntent" in it })
        listOf("override fun onStop()", "override fun onResume()", "override fun onNewIntent(").forEach { name ->
            val lines = body(name)
            val reads = lines.indexOfFirst { "RadioPlan" in it || "listenToRadios" in it || "handleIntent" in it || "Widgets.refresh" in it }
            assertTrue("$name looks whether the state is read first", reads >= 0 && lines.take(reads + 1).any { "begun.value" in it })
        }
    }
}
