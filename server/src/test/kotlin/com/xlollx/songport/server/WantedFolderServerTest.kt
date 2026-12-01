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
        assertTrue(WantedFolderServer.problem(e).orEmpty().contains("not a folder"))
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
