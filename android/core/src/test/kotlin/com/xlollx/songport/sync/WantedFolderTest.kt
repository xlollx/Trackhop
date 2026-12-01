package com.xlollx.songport.sync

import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Missing on my server" kept in a folder: the names, the registry of what Trackhop wrote, rewriting only on change. */
class WantedFolderTest {
    private val env = TestEnv()

    /** A folder in memory: what the phone's picker and the server's disk both look like to [WantedFolder]. */
    private class Mem(val files: MutableMap<String, String> = HashMap(), var failOn: String? = null) : WantedFolder.Sink {
        var writes = 0
        override fun names() = files.keys.toSet()
        override fun write(name: String, mime: String, bytes: ByteArray) {
            if (name == failOn) throw java.io.IOException("disk full")
            files[name] = bytes.toString(Charsets.UTF_8); writes++
        }
        override fun delete(name: String) { files.remove(name) }
    }

    private fun setUp(formats: String = "csv,m3u,txt,json,lidarr", perSync: Boolean = false, folder: String = "/f") {
        env.store.update { d ->
            d.copy(
                jobs = listOf(SyncJob("a", "My Jelly", PlaylistRef("spotify", "p", "P"), PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(SyncReport("r", "a", "My Jelly", 1_780_000_000_000L, 1000, sourceCount = 3, unmatched = listOf("x"), unmatchedTracks = listOf(Track("sp1", "Hey Jude", listOf("The Beatles")))), ),
                settings = d.settings.copy(wantedFolder = folder, wantedFolderFormats = formats, wantedFolderPerSync = perSync),
            )
        }
    }

    @Test fun fixedNamesForEveryFormatAndOneFilePerSync() {
        setUp(perSync = true); val m = Mem()
        val r = WantedFolder.sync(env.store.data, env, m)!!
        assertTrue(r.ok)
        assertEquals(
            setOf("trackhop-missing.csv", "trackhop-missing.m3u", "trackhop-missing.txt", "trackhop-missing.json", "trackhop-missing-lidarr.json",
                "trackhop-missing-sync-my-jelly.csv", "trackhop-missing-sync-my-jelly.m3u", "trackhop-missing-sync-my-jelly.txt", "trackhop-missing-sync-my-jelly.json", "trackhop-missing-sync-my-jelly.lidarr.json"),
            m.files.keys,
        )
        assertTrue(m.files.getValue("trackhop-missing.csv").contains("Hey Jude"))
        // The text is the download's own.
        assertEquals(Wanted.Format.CSV.encode(Wanted.list(env.store.data)), m.files["trackhop-missing.csv"])
    }

    @Test fun simpleCsvHasItsOwnNames() {
        setUp(formats = "csv,simple_csv", perSync = true); val m = Mem()
        assertTrue(WantedFolder.sync(env.store.data, env, m)!!.ok)
        assertEquals(setOf("trackhop-missing.csv", "trackhop-missing-simple.csv", "trackhop-missing-sync-my-jelly.csv", "trackhop-missing-sync-my-jelly.simple.csv"), m.files.keys)
        assertTrue(m.files.getValue("trackhop-missing-simple.csv").startsWith("artist,title,album,length\r\n"))
        assertEquals(setOf(Wanted.Format.SIMPLE_CSV), WantedFolder.parseFormats("simple_csv"))
        assertEquals("csv,simple_csv", WantedFolder.formatsString(WantedFolder.parseFormats("simple,csv")))
    }

    @Test fun noFolderOrNoFormatDoesNothing() {
        setUp(folder = ""); assertNull(WantedFolder.sync(env.store.data, env, Mem()))
        setUp(formats = ""); assertNull(WantedFolder.sync(env.store.data, env, Mem()))
    }

    @Test fun rewrittenOnlyWhenTheListChanged() {
        setUp(formats = "csv"); val m = Mem()
        assertEquals(listOf("trackhop-missing.csv"), WantedFolder.sync(env.store.data, env, m)!!.written)
        val again = WantedFolder.sync(env.store.data, env, m)!!
        assertEquals(emptyList<String>(), again.written); assertEquals(1, again.unchanged); assertEquals(1, m.writes)
        env.store.update { d -> d.copy(reports = emptyList()) }
        assertEquals(1, WantedFolder.sync(env.store.data, env, m)!!.written.size); assertEquals(2, m.writes)
        // Deleted by hand: made again.
        m.files.clear()
        assertEquals(1, WantedFolder.sync(env.store.data, env, m)!!.written.size)
    }

    @Test fun neverOverwritesAFileTrackhopDidNotMake() {
        setUp(formats = "csv,txt"); val m = Mem(mutableMapOf("trackhop-missing.csv" to "mine, precious"))
        val r = WantedFolder.sync(env.store.data, env, m)!!
        assertEquals("mine, precious", m.files["trackhop-missing.csv"])
        assertEquals(listOf("trackhop-missing.csv"), r.foreign)
        assertFalse(r.ok)
        // The others are written all the same.
        assertTrue("trackhop-missing.txt" in m.files)
        // And it stays so on the next run.
        WantedFolder.sync(env.store.data, env, m)
        assertEquals("mine, precious", m.files["trackhop-missing.csv"])
    }

    @Test fun aFileItMadeForAFormatNoLongerAskedForGoesAwayButOthersStay() {
        setUp(formats = "csv,txt"); val m = Mem()
        WantedFolder.sync(env.store.data, env, m)
        m.files["notes.txt"] = "x"
        setUp(formats = "csv")
        val r = WantedFolder.sync(env.store.data, env, m)!!
        assertEquals(listOf("trackhop-missing.txt"), r.removed)
        assertEquals(setOf("trackhop-missing.csv", "notes.txt"), m.files.keys)
    }

    @Test fun aFailedWriteIsReportedAndTheRestGoesOn() {
        setUp(formats = "csv,txt"); val m = Mem(failOn = "trackhop-missing.csv")
        val r = WantedFolder.sync(env.store.data, env, m)!!
        assertEquals("disk full", r.error); assertEquals(listOf("trackhop-missing.txt"), r.written)
        // Fixed: the next run writes the one that failed.
        m.failOn = null
        assertEquals(listOf("trackhop-missing.csv"), WantedFolder.sync(env.store.data, env, m)!!.written)
    }

    @Test fun anotherFolderStartsWithAnEmptyMemory() {
        setUp(formats = "csv"); val m = Mem()
        WantedFolder.sync(env.store.data, env, m, where = "/one")
        val other = Mem(mutableMapOf("trackhop-missing.csv" to "theirs"))
        assertEquals(listOf("trackhop-missing.csv"), WantedFolder.sync(env.store.data, env, other, where = "/two")!!.foreign)
    }

    @Test fun twoSyncsWithTheSameNameGetDifferentFiles() {
        setUp(formats = "csv", perSync = true)
        env.store.update { d -> d.copy(jobs = d.jobs + SyncJob("b", "my jelly!", PlaylistRef("ytm", "p", "P"), PlaylistRef("plex", "t", "T"))) }
        val names = WantedFolder.plan(env.store.data, { null }, setOf(Wanted.Format.CSV), true).keys
        assertEquals(setOf("trackhop-missing.csv", "trackhop-missing-sync-my-jelly.csv", "trackhop-missing-sync-my-jelly-2.csv"), names)
    }
}
