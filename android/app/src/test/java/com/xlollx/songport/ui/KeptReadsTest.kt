package com.xlollx.songport.ui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The songs read for a Hopback: kept a quarter of an hour, never another account's, never for good. */
class KeptReadsTest {
    private var clock = 1_000_000L
    private val reads = KeptReads<List<String>>(keepMs = 1_000) { clock }
    private var asked = 0
    private fun read(account: String?, list: String = "l1", connector: String = "spotify", songs: String = "of $account") =
        runBlocking { reads.get(connector, account, list) { asked++; listOf(songs) } }

    @Test fun aSecondLookDoesNotReadAgain() {
        read("ann"); read("ann")
        assertEquals(1, asked)
    }

    @Test fun anotherAccountNeverGetsTheFirstOnesSongs() {
        read("ann")
        // Signed in as somebody else on the same connector, with or without a sign-out in between.
        assertEquals(listOf("of bob"), read("bob"))
        reads.forget("spotify")
        read(null, songs = "the old account's"); reads.forget("spotify")
        assertEquals(listOf("the new account's"), read(null, songs = "the new account's"))
    }

    @Test fun whatIsOldLeavesTheMemoryWithoutBeingAskedFor() {
        repeat(100) { read("ann", "list $it") }
        assertEquals(100, reads.size)
        clock += 2_000
        read("ann", "one more")
        assertEquals(1, reads.size)
        clock += 2_000
        reads.dropOld()
        assertEquals(0, reads.size)
    }

    @Test fun aReadingUnderWayAtTheSignOutIsNotKept() {
        runBlocking { reads.get("spotify", null, "l1") { reads.forget("spotify"); listOf("the old account's") } }
        assertEquals(listOf("new"), read(null, songs = "new"))
    }
}
