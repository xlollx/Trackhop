package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/** The first bytes of a picked file, read without what only Android 13 has: an iTunes library is recognized on older phones too. */
class LibraryHeadTest {
    /** A file that arrives a few bytes at a time, as from a cloud folder. */
    private class Slow(private val from: InputStream) : InputStream() {
        override fun read(): Int = from.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, minOf(len, 7))
    }

    @Test fun theFirstBytesAreReadWholeHoweverTheyArrive() {
        val file = ByteArray(5000) { (it % 251).toByte() }
        assertEquals(file.take(4096), LibraryImport.head(Slow(ByteArrayInputStream(file)), 4096).toList())
        assertEquals(file.take(100), LibraryImport.head(Slow(ByteArrayInputStream(file, 0, 100)), 4096).toList())
        assertEquals(0, LibraryImport.head(ByteArrayInputStream(ByteArray(0)), 4096).size)
    }
}
