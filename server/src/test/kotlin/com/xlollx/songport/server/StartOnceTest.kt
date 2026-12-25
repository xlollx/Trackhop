package com.xlollx.songport.server

import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A double click on Continue or on "Add the ticked playlists" starts one run, not two. */
class StartOnceTest {
    @Test fun twoClicksAtOnceStartOneTask() {
        val gate = CompletableDeferred<Unit>()
        val title = "Continue “Road trip ${System.nanoTime()}”"
        val pool = Executors.newFixedThreadPool(8)
        val go = CountDownLatch(1)
        val started = (1..8).map { pool.submit<Tasks.Task?> { go.await(); Tasks.startOnce(title, "/tools", {}, "ann") { gate.await(); "done" } } }
        go.countDown()
        val tasks = started.mapNotNull { it.get(10, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(1, tasks.size)
        // Someone else's of the same name is theirs.
        assertNotNull(Tasks.startOnce(title, "/tools", {}, "bob") { "done" })
        gate.complete(Unit)
        val until = System.currentTimeMillis() + 10_000
        while (!tasks[0].done && System.currentTimeMillis() < until) Thread.sleep(10)
        // Done: it can be started again.
        assertNotNull(Tasks.startOnce(title, "/tools", {}, "ann") { "done" })
    }

    /** A person's Trackhop stops on a shared server: their tools under way are cancelled, the others' go on. */
    @Test fun stoppingOnePersonsToolsLeavesTheOthersRunning() {
        val gate = CompletableDeferred<Unit>()
        val title = "Scan ${System.nanoTime()}"
        val anns = Tasks.start(title, "/tools", {}, "ann-${System.nanoTime()}") { gate.await(); "done" }
        val bobs = Tasks.start(title, "/tools", {}, "bob-${System.nanoTime()}") { gate.await(); "done" }
        val stopped = Tasks.stop(anns.owner)
        assertEquals(1, stopped.size)
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(10_000) { stopped.forEach { it.join() } } }
        assertTrue(anns.done)
        assertNotNull(anns.error)
        assertFalse(bobs.done)
        gate.complete(Unit)
        val until = System.currentTimeMillis() + 10_000
        while (!bobs.done && System.currentTimeMillis() < until) Thread.sleep(10)
        assertEquals("done", bobs.resultHtml)
    }

    /** Stopped in the same instant it was started, before a thread took it: it ends all the same, never "running" for ever. */
    @Test fun aToolStoppedBeforeItBeganEndsToo() {
        val owner = "ann-${System.nanoTime()}"
        val tasks = List(300) { i -> Tasks.start("Scan $i", "/tools", {}, owner) { CompletableDeferred<Unit>().await(); "done" }.also { Tasks.stop(owner) } }
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(10_000) { tasks.forEach { it.job!!.join() } } }
        assertEquals(0, tasks.count { !it.done || it.error == null })
    }

    @Test fun aLibraryIsAddedFromByOneRequestAtATime() {
        assertTrue(LibraryUploads.claim("t1"))
        assertFalse(LibraryUploads.claim("t1"))
        assertTrue(LibraryUploads.claim("t2"))
        LibraryUploads.release("t1")
        assertTrue(LibraryUploads.claim("t1"))
        LibraryUploads.release("t1"); LibraryUploads.release("t2")
    }
}
