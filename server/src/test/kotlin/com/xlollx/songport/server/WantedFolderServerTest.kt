package com.xlollx.songport.server

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** "Also save to a folder": whole files, none of someone else's overwritten, who may set it, and rewriting only on change. */
class WantedFolderServerTest {
    @get:Rule val tmp = TemporaryFolder()

    @org.junit.Before fun notDocker() { WantedFolderServer.dockerCheck = { false }; WantedFolderServer.lookupEnabled = false }
    @org.junit.After fun resetDocker() { WantedFolderServer.dockerCheck = WantedFolderServer::isDocker; WantedFolderServer.lookupEnabled = true }

    @Test fun lidarrPassAsksTheLookupWithTheListAndLogsOnce() {
        val e = env(); fill(e, tmp.newFolder("l"))
        var asked: List<com.xlollx.songport.sync.Wanted.Want>? = null
        WantedFolderServer.lidarrPass(e) { _, w -> asked = w; com.xlollx.songport.sync.Wanted.LidarrList(kotlinx.serialization.json.JsonArray(emptyList()), 1) }
        assertEquals(listOf("Hey Jude"), asked!!.map { it.title })
        assertTrue(WantedFolderServer.lidarrIncomplete(e))
        WantedFolderServer.run(e); assertNull(WantedFolderServer.problem(e))
    }

    /** Settings, "Exact recording via Deezer" off: the list is served with what is known, and no pass to MusicBrainz starts. */
    @Test fun withTheLookupsOffNoPassStarts() {
        val e = env(); fill(e, tmp.newFolder("off"))
        e.store.updateSettings { it.copy(isrcLookup = false) }
        WantedFolderServer.lookupEnabled = true
        assertTrue(WantedFolderServer.lidarrIncomplete(e))
        WantedFolderServer.startLidarrLookup(e)
        assertFalse(WantedFolderServer.lookingUp(e))
        assertTrue(WantedFolderServer.lidarrNow(e, com.xlollx.songport.sync.Wanted.list(e)).leftOut > 0)
        assertFalse(WantedFolderServer.lookingUp(e))
    }

    @Test fun dockerFolderOutsideTheDataFolderMustBeMounted() {
        val data = tmp.newFolder("data"); val ext = tmp.newFolder("ext")
        val missing = File(tmp.root, "nope").path
        val notMounted = WantedFolderServer.wantedProblem(missing, data, docker = true, mounted = { true })
        assertTrue(notMounted.orEmpty().contains(":$missing") && notMounted.orEmpty().contains("docker compose up -d"))
        assertTrue(WantedFolderServer.wantedProblem(ext.path, data, docker = true, mounted = { false }).orEmpty().contains("docker compose up -d"))
        assertNull(WantedFolderServer.wantedProblem(ext.path, data, docker = true, mounted = { true }))
        assertNull("inside the data folder needs no mount", WantedFolderServer.wantedProblem(File(data, "lists").also { it.mkdirs() }.path, data, docker = true, mounted = { false }))
    }

    @Test fun desktopFolderExistsOrCanBeMadeAndIsWritable() {
        val data = tmp.newFolder("d2")
        assertNull(WantedFolderServer.wantedProblem(File(tmp.root, "new/sub").path, data, docker = false))
        val made = File(tmp.root, "made/sub")
        assertNull(WantedFolderServer.wantedProblem(made.path, data, create = true, docker = false)); assertTrue(made.isDirectory)
        assertTrue(WantedFolderServer.wantedProblem(tmp.newFile("afile").path, data, docker = false).orEmpty().contains("not a folder"))
        assertTrue(WantedFolderServer.wantedProblem(File(tmp.newFile("blocker"), "x").path, data, docker = false).orEmpty().contains("cannot be created"))
    }

    @Test fun runInTheDataFolderWritesAndListsFiles() {
        val e = env(); val dir = WantedFolderServer.dataFolder(e.dataDir); fill(e, dir)
        WantedFolderServer.run(e)
        assertNull(WantedFolderServer.problem(e))
        assertEquals(listOf("trackhop-missing-lidarr.json", "trackhop-missing.csv"), WantedFolderServer.filesIn(dir.path))
    }

    private fun env(permissions: Set<String>? = null) = ServerEnv(tmp.newFolder(), Strings(emptyMap()), "http://localhost:8080", permissions)

    private fun fill(e: ServerEnv, folder: File, formats: String = "csv,lidarr", extra: List<Track> = emptyList()) {
        e.store.update { d ->
            d.copy(
                jobs = listOf(SyncJob("a", "Jelly", PlaylistRef("spotify", "p", "P"), PlaylistRef("jellyfin", "t", "T"))),
                reports = listOf(SyncReport("r", "a", "Jelly", 1_780_000_000_000L, 1000, sourceCount = 3, unmatched = listOf("x"),
                    unmatchedTracks = listOf(Track("sp1", "Hey Jude", listOf("The Beatles"))) + extra)),
                settings = d.settings.copy(wantedFolder = folder.path, wantedFolderFormats = formats),
            )
        }
    }

    @Test fun writesTheFilesWholeUnderFixedNamesWithNoPieceLeft() {
        val e = env(); val dir = tmp.newFolder("lists"); fill(e, dir)
        WantedFolderServer.run(e)
        assertEquals(setOf("trackhop-missing.csv", "trackhop-missing-lidarr.json"), dir.list()!!.toSet())
        assertTrue(File(dir, "trackhop-missing.csv").readText().contains("Hey Jude"))
        assertNull(WantedFolderServer.problem(e))
    }

    @Test fun aFileTrackhopDidNotMakeIsNeverOverwrittenAndTheTroubleIsSaid() {
        val e = env(); val dir = tmp.newFolder("lists"); File(dir, "trackhop-missing.csv").writeText("mine")
        fill(e, dir)
        WantedFolderServer.run(e)
        assertEquals("mine", File(dir, "trackhop-missing.csv").readText())
        assertTrue(File(dir, "trackhop-missing-lidarr.json").exists())
        assertTrue(WantedFolderServer.problem(e).orEmpty().contains("trackhop-missing.csv"))
    }

    @Test fun aFailedWriteNeverThrowsAndLeavesNoPiece() {
        val e = env(); val dir = tmp.newFolder("lists"); fill(e, dir, formats = "csv")
        // The disk refuses the file written beside it (its name is taken by a folder).
        File(dir, ".trackhop-missing.csv.tmp").mkdirs().also { File(dir, ".trackhop-missing.csv.tmp/x").writeText("x") }
        WantedFolderServer.run(e)
        assertFalse(File(dir, "trackhop-missing.csv").exists())
        assertNotNull(WantedFolderServer.problem(e))
    }

    @Test fun aMissingFolderIsSaidClearly() {
        val e = env(); fill(e, File(tmp.root, "nope"))
        WantedFolderServer.run(e)
        assertNull("off Docker a missing folder is made", WantedFolderServer.problem(e)); assertTrue(File(tmp.root, "nope").isDirectory)
        assertEquals("a file is no folder", null, WantedFolderServer.folderProblem(tmp.newFolder("ok").path))
        assertNotNull(WantedFolderServer.folderProblem(tmp.newFile("f").path))
    }

    @Test fun whoMayNotUseFoldersGetsNothingWritten() {
        val e = env(setOf(Permissions.API)); val dir = tmp.newFolder("lists"); fill(e, dir)
        WantedFolderServer.run(e)
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun rewrittenOnlyWhenTheListChanged() {
        val e = env(); val dir = tmp.newFolder("lists"); fill(e, dir, formats = "csv")
        WantedFolderServer.run(e)
        val f = File(dir, "trackhop-missing.csv")
        f.setLastModified(1_000_000L)
        WantedFolderServer.run(e)
        assertEquals("unchanged list: file untouched", 1_000_000L, f.lastModified())
        fill(e, dir, formats = "csv", extra = listOf(Track("sp2", "Paranoid", listOf("Black Sabbath"))))
        WantedFolderServer.run(e)
        assertTrue(f.readText().contains("Paranoid")); assertTrue(f.lastModified() > 1_000_000L)
    }
}
