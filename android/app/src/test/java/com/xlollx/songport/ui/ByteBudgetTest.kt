package com.xlollx.songport.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The covers kept in memory: by their size, not by how many they are. */
class ByteBudgetTest {
    private val mb = 1024L * 1024

    @Test fun sixtyLargeCoversDoNotTakeTheWholePhone() {
        // 1000 x 1000 pixels each, as Deezer gives them for a card: about 4 MB, 240 MB for the sixty kept before.
        val covers = ByteBudget<String, ByteArray>(Cards.COVERS_BYTES) { it.size.toLong() * 1024 }
        repeat(60) { covers["cover $it"] = ByteArray(4 * 1024) }
        assertTrue("${covers.used / mb} MB", covers.used <= 32 * mb)
        assertEquals(8, covers.size)
    }

    @Test fun theLeastRecentlyUsedGoesFirstAndTheNewestStays() {
        val b = ByteBudget<String, Long>(10) { it }
        b["a"] = 4; b["b"] = 4
        b["a"]
        b["c"] = 4
        assertNull(b["b"])
        assertEquals(4L, b["a"])
        b["huge"] = 50
        assertEquals(50L, b["huge"])
        assertEquals(1, b.size)
        b["huge"] = 2
        assertEquals(2L, b.used)
        b.clear()
        assertEquals(0L, b.used)
    }
}
