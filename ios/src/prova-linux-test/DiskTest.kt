@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios.prova

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.ios.FileValues
import com.xlollx.songport.ios.Secrets
import com.xlollx.songport.ios.Vault
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix._exit
import platform.posix.execv
import platform.posix.fork
import platform.posix.getenv
import platform.posix.kill
import platform.posix.setenv
import platform.posix.unsetenv
import platform.posix.waitpid

/**
 * The app killed while it writes, for real: another process (this same program, running only [child]) saves without a
 * pause and is killed (SIGKILL) at a random moment, again and again.
 */
class DiskTest {
    private fun job(n: Int) = SyncJob(id = "j$n", name = "sync $n ".repeat(400), source = PlaylistRef("a", "$n"), target = PlaylistRef("b"))

    /** Not a test by itself: what the other process does. */
    @Test fun child() {
        val how = getenv(HOW)?.toKString() ?: return
        val dir = File(getenv(WHERE)!!.toKString())
        if (how == "store") {
            val store = FileStore(dir)
            var n = store.data.jobs.size
            while (true) { store.upsertJob(job(n++ % 60)); store.flush() }
        }
        var n = 0
        val texts = List(10) { i -> ByteArray(3_000_000) { ('0' + i).code.toByte() } } // Ready: nearly all its time goes in writing.
        while (true) {
            val text = texts[n++ % texts.size]
            if (how == "whole") AtomicFiles.write(File(dir, "f"), text) else java.io.FileOutputStream(File(dir, "f")).use { it.write(text) }
        }
    }

    private fun killed(how: String, dir: File, afterMs: Long) = memScoped {
        setenv(HOW, how, 1); setenv(WHERE, dir.path, 1)
        val args = allocArrayOf("prova".cstr.ptr, "--ktest_filter=com.xlollx.songport.ios.prova.DiskTest.child".cstr.ptr, null)
        val pid = fork()
        if (pid == 0) { execv("/proc/self/exe", args); _exit(1) }
        unsetenv(HOW); unsetenv(WHERE)
        // From when it has written once: before, there is nothing to spoil.
        val first = File(dir, if (how == "store") "store.json" else "f")
        val end = java.lang.System.nanoTime() + 10_000_000_000
        while (!first.exists() && java.lang.System.nanoTime() < end) java.lang.Thread.sleep(2)
        java.lang.Thread.sleep(afterMs)
        val status = alloc<IntVar>()
        assertEquals(0, waitpid(pid, status.ptr, platform.posix.WNOHANG), "the other process ended by itself")
        kill(pid, platform.posix.SIGKILL)
        waitpid(pid, status.ptr, 0)
    }
    private fun dir() = Files.createTempDirectory("killed").toFile()
    private fun File.whole(): Boolean = readText().let { t -> t.length == 3_000_000 && t.all { it == t[0] } }

    @Test fun aFileWrittenWholeIsNeverCutShort() {
        val d = dir(); val when_ = kotlin.random.Random(7)
        repeat(40) { killed("whole", d, when_.nextLong(0, 40)); assertTrue(File(d, "f").whole(), "round $it") }
    }

    /** The same killing with a plain write does spoil the file: the test above can fail. */
    @Test fun aPlainWriteIsCutShort() {
        val d = dir(); val when_ = kotlin.random.Random(7)
        assertTrue((1..400).any { killed("plain", d, when_.nextLong(0, 40)); !File(d, "f").whole() })
    }

    @Test fun theStoreOfAKilledAppOpensAgainWithWhatItHeld() {
        val d = dir(); val when_ = kotlin.random.Random(11)
        var before = 0
        repeat(25) {
            killed("store", d, when_.nextLong(0, 60))
            val s = FileStore(d)
            assertTrue(s.data.jobs.size >= before, "round $it: ${s.data.jobs.size} syncs, there were $before")
            before = s.data.jobs.size
            s.data.jobs.forEach { j -> assertEquals(job(j.id.drop(1).toInt()).name, j.name) }
        }
        assertTrue(before > 0)
        // A state that could not be read would have been put aside under another name.
        println("DiskTest: $before syncs, files ${d.list()!!.sorted()}")
    }

    @Test fun signInsAndSettingsAreThereAfterOpeningAgain() {
        val kept = HashMap<String, String>()
        val secrets = object : Secrets {
            override fun read(name: String) = kept[name]
            override fun write(name: String, text: String) { kept[name] = text }
            override fun delete(name: String) { kept.remove(name) }
            override fun names() = kept.keys.toSet()
        }
        val t = Tokens(accessToken = "x", userName = "me", extra = mapOf("url" to "http://nas.local:4533"))
        Vault(secrets).set("subsonic", t)
        assertEquals(t, Vault(secrets).get("subsonic"))
        assertEquals(setOf("subsonic"), Vault(secrets).ids())
        kept["subsonic"] = "{not json"
        assertNull(Vault(secrets).get("subsonic"))
        Vault(secrets).clear("subsonic")
        assertEquals(emptySet(), Vault(secrets).ids())

        val f = File(dir(), "settings/a.json")
        FileValues(f)["k"] = "è"
        assertEquals("è", FileValues(f)["k"])
        FileValues(f).clear()
        assertEquals(0, FileValues(f).size)
    }

    private companion object { const val HOW = "PROVA_HOW"; const val WHERE = "PROVA_WHERE" }
}
