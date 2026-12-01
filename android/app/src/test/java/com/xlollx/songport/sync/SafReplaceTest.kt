package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replacing a file in a folder of the system's picker: whole or not at all, the old one kept until the new one is there. */
class SafReplaceTest {
    private class Folder(val canRename: Boolean = true, var failWriteOf: String? = null, var failDelete: Boolean = false) : SafReplace.Ops<String> {
        val files = linkedMapOf<String, String>()
        override fun create(name: String): String { files[name] = ""; return name }
        override fun write(doc: String, bytes: ByteArray) {
            if (doc == failWriteOf) { files[doc] = "cut sh"; throw java.io.IOException("full") }
            files[doc] = bytes.toString(Charsets.UTF_8)
        }
        override fun delete(doc: String) { if (failDelete && !doc.startsWith(".")) throw java.io.IOException("denied"); files.remove(doc) }
        override fun rename(doc: String, name: String): String? {
            if (!canRename) return null
            files[name] = files.remove(doc)!!; return name
        }
    }

    @Test fun aNewFileIsWrittenWhole() {
        val f = Folder(); SafReplace.put(f, "a.csv", null, "x".toByteArray())
        assertEquals(mapOf("a.csv" to "x"), f.files)
    }

    @Test fun anExistingFileIsReplacedAndNoPieceStaysBeside() {
        val f = Folder(); f.files["a.csv"] = "old"
        SafReplace.put(f, "a.csv", "a.csv", "new".toByteArray())
        assertEquals(mapOf("a.csv" to "new"), f.files)
    }

    @Test fun aWriteThatFailsKeepsTheOldFileAndRemovesThePiece() {
        val f = Folder(failWriteOf = ".a.csv.tmp"); f.files["a.csv"] = "old"
        assertTrue(runCatching { SafReplace.put(f, "a.csv", "a.csv", "new".toByteArray()) }.isFailure)
        assertEquals(mapOf("a.csv" to "old"), f.files)
    }

    @Test fun aFailedWriteOfANewFileLeavesNothing() {
        val f = Folder(failWriteOf = "a.csv")
        assertTrue(runCatching { SafReplace.put(f, "a.csv", null, "new".toByteArray()) }.isFailure)
        assertEquals(emptyMap<String, String>(), f.files)
    }

    @Test fun anOldFileThatCannotBeRemovedStaysAndThePieceGoes() {
        val f = Folder(failDelete = true); f.files["a.csv"] = "old"
        assertTrue(runCatching { SafReplace.put(f, "a.csv", "a.csv", "new".toByteArray()) }.isFailure)
        assertEquals(mapOf("a.csv" to "old"), f.files)
    }

    @Test fun aProviderThatCannotRenameGetsTheTextUnderTheName() {
        val f = Folder(canRename = false); f.files["a.csv"] = "old"
        SafReplace.put(f, "a.csv", "a.csv", "new".toByteArray())
        assertEquals(mapOf("a.csv" to "new"), f.files)
    }
}
