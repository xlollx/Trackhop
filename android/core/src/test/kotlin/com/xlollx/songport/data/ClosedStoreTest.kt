package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A store that stops while the process goes on, and another opened on the same folder (a server for
 * several people restarting one person's Trackhop): the first leaves its last state and then never
 * writes the file again, whatever still changes it or asks it to save, and keeps no thread.
 */
class ClosedStoreTest {
    private fun dir() = Files.createTempDirectory("closed").toFile()
    private fun sync(id: String) = SyncJob(id = id, name = id, source = PlaylistRef("a", id), target = PlaylistRef("b"))
    private fun saved(d: File) = FileStore(d).data.jobs.map { it.id }

    @Test fun closingSavesTheLastStateAtOnce() {
        val d = dir()
        val store = FileStore(d)
        // Still waiting for its half second when the store closes.
        store.upsertJob(sync("a"))
        store.close()
        assertEquals(listOf("a"), saved(d))
        assertNull(store.writeError)
    }

    @Test fun aClosedStoreNeverWritesOverTheOneThatCameAfter() {
        val d = dir()
        val old = FileStore(d)
        old.upsertJob(sync("then"))
        old.close()
        val new = FileStore(d)
        new.upsertJob(sync("since"))
        new.flush()
        val file = File(d, "store.json")
        val now = file.readText()
        val copy = File(d, FileStore.GOOD_COPY).takeIf { it.exists() }?.readText()

        // What the old one does afterwards: a sync winding down, the save at the end of the process, weeks later.
        old.upsertJob(sync("late"))
        old.deleteJob("then")
        old.flush()
        Thread.sleep(800) // longer than a change waits to be written
        old.flush()
        assertEquals(now, file.readText())
        assertEquals(copy, File(d, FileStore.GOOD_COPY).takeIf { it.exists() }?.readText())
        assertEquals(listOf("then", "since"), saved(d))
        // A change that must be on disk before it answers says it is not, and is not kept in memory either.
        assertFalse(old.commit { it.copy(jobs = emptyList()) })
        assertEquals(listOf("late"), old.data.jobs.map { it.id })
        assertEquals(now, file.readText())
        // Closing twice changes nothing.
        old.close()
        assertEquals(now, file.readText())
    }

    @Test fun aClosedStoreKeepsNoThread() {
        val before = Thread.getAllStackTraces().keys
        val store = FileStore(dir())
        store.upsertJob(sync("a"))
        fun own() = Thread.getAllStackTraces().keys.filter { it !in before && it.isAlive && it.name.startsWith("pool-") }
        assertEquals("the thread that writes", 1, own().size)
        store.close()
        val until = System.currentTimeMillis() + 5_000
        while (own().isNotEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue("still there: ${own().map { it.name }}", own().isEmpty())
    }

    @Test fun anEngineThatWasStoppedWritesNoFileAndMakesNoFolder() {
        val d = dir()
        val f = File(File(d, "users/anna"), "notifications.json")
        val from = File(d, "from.txt").apply { writeText("x") }
        val env = ContractEnv()
        val list = runBlocking { LocalFilesProvider.createPlaylist(env, "Heard", "") }
        val csv = File(LocalFilesProvider.dir(env), "${list.id}.csv")
        val held = csv.readText()
        try {
            AtomicFiles.stopped = true
            assertTrue(runCatching { AtomicFiles.write(f, "late") }.isFailure)
            assertTrue(runCatching { AtomicFiles.copy(from, f) }.isFailure)
            // The folder moved away when its person was removed does not come back.
            assertFalse(File(d, "users").exists())
            // Nor does a File playlist change, or its folder come back.
            assertTrue(runCatching { runBlocking { LocalFilesProvider.createPlaylist(env, "Late", "") } }.isFailure)
            assertEquals(held, csv.readText())
            assertEquals(listOf(csv.name), csv.parentFile.list()!!.toList())
            csv.parentFile.deleteRecursively()
            LocalFilesProvider.dir(env)
            assertFalse(csv.parentFile.exists())
        } finally {
            AtomicFiles.stopped = false
        }
        AtomicFiles.write(f, "in time")
        assertEquals("in time", f.readText())
    }
}
