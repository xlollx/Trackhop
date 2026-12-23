package com.xlollx.songport.ui

import com.xlollx.songport.model.RemovalsLimited
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Songs taken out of a list from "Your playlists": only what went is said to have gone. */
class RemovalStepsTest {
    private val songs = (1..25).map { Track("s$it", "Song $it", listOf("Band")) }
    private val asked = ArrayList<Int>()
    private val steps = ArrayList<Removals.Run>()
    private fun run(remove: (List<Track>) -> Set<String>) = runBlocking {
        Removals.steps(songs, 10, { "error" }, { "still there" }, { steps += it }) { asked += it.size; remove(it) }
    }

    @Test fun tenAtATimeWithHowFarItGot() {
        val end = run { emptySet() }
        assertEquals(listOf(10, 10, 5), asked)
        assertEquals(listOf(10, 20, 25), steps.map { it.done })
        assertEquals(25, end.done); assertEquals(0, end.failed); assertNull(end.error)
        assertEquals(songs.map { it.id }.toSet(), end.gone)
    }

    @Test fun whatTheServiceStillListsIsNotSaidRemoved() {
        val end = run { chunk -> chunk.map { it.id }.filterTo(HashSet()) { it == "s3" } }
        assertEquals(24, end.done); assertEquals(1, end.failed); assertEquals("still there", end.error)
        assertTrue("s3" !in end.gone)
    }

    @Test fun aLimitStopsTheRest() {
        val end = run { chunk -> if (asked.size == 2) throw RemovalsLimited(chunk.drop(4).map { it.id }.toSet(), "slow down") else emptySet() }
        assertEquals("the third ten are not asked", 2, asked.size)
        assertEquals(14, end.done); assertEquals(11, end.failed); assertEquals("slow down", end.error)
        assertEquals(songs.take(14).map { it.id }.toSet(), end.gone)
    }

    @Test fun anErrorCountsItsTenAndGoesOn() {
        val end = run { if (asked.size == 1) error("no") else emptySet() }
        assertEquals(3, asked.size); assertEquals(15, end.done); assertEquals(10, end.failed)
    }
}
