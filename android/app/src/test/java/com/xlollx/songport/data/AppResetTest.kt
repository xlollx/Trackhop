package com.xlollx.songport.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AppResetTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun app(): File = File(tmp.root, "data/app").also { it.mkdirs() }

    @Test fun onlyTheConfirmationWordConfirms() {
        assertTrue(AppReset.confirms("RESET"))
        assertTrue(AppReset.confirms("  RESET "))
        assertFalse(AppReset.confirms("reset"))
        assertFalse(AppReset.confirms(""))
        assertFalse(AppReset.confirms("RESET now"))
    }

    @Test fun emptiesAFolderOfTheAppAndKeepsTheFolder() {
        val base = app()
        val files = File(base, "files").also { it.mkdirs() }
        File(files, "store.json").writeText("{}")
        File(files, "csv/sub").mkdirs()
        File(files, "csv/sub/a.csv").writeText("x")
        assertEquals(4, AppReset.empty(files, base))
        assertTrue(files.isDirectory)
        assertEquals(0, files.list()!!.size)
    }

    @Test fun aFolderThatIsNotThereIsNothingToDo() {
        assertEquals(0, AppReset.empty(File(app(), "databases"), app()))
    }

    @Test fun refusesTheAppFolderItselfAndAnythingOutsideIt() {
        val base = app()
        val outside = File(tmp.root, "Music").also { it.mkdirs() }
        File(outside, "song.mp3").writeText("x")
        assertNotNull(AppReset.refusal(base, base))
        assertNotNull(AppReset.refusal(outside, base))
        assertNotNull(AppReset.refusal(File(base, "../../Music"), base))
        assertNull(AppReset.refusal(File(base, "files"), base))
        try { AppReset.empty(outside, base); fail("must refuse") } catch (_: IllegalStateException) {}
        assertTrue(File(outside, "song.mp3").exists())
    }

    @Test fun aLinkToAFolderOutsideIsRemovedAsALinkNeverFollowed() {
        val base = app()
        val files = File(base, "files").also { it.mkdirs() }
        val picked = File(tmp.root, "Picked").also { it.mkdirs() }
        File(picked, "keep.mp3").writeText("x")
        Files.createSymbolicLink(File(files, "link").toPath(), picked.toPath())
        assertEquals(1, AppReset.empty(files, base))
        assertTrue(File(picked, "keep.mp3").exists())
        assertFalse(Files.exists(File(files, "link").toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
    }

    @Test fun aFolderThatIsItselfALinkOutsideIsRefused() {
        val base = app()
        val picked = File(tmp.root, "Picked").also { it.mkdirs() }
        File(picked, "keep.mp3").writeText("x")
        Files.createSymbolicLink(File(base, "files").toPath(), picked.toPath())
        try { AppReset.empty(File(base, "files"), base); fail("must refuse") } catch (_: IllegalStateException) {}
        assertTrue(File(picked, "keep.mp3").exists())
    }
}
