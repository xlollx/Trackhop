package com.xlollx.songport.shared

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractTest
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Likes
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The likes of several services in one multi sync reach each of them woven by the day they were liked. */
class NwayLikeOrderTest : ContractTest() {
    private val a = Likes("nda")
    private val b = Likes("ndb")
    private val c = Likes("ndc")
    private val liked = MusicProvider.LIKED_ID
    private fun day(n: Int) = java.time.Instant.parse("2026-01-01T12:00:00Z").toEpochMilli() + (n - 1) * 86_400_000L

    @Before fun setUp() {
        Features.build = true
        SigCache.clear()
        for ((s, p) in listOf(a to "a", b to "b", c to "c")) {
            s.catalogue += (1..60).map { Track("$p$it", "Song $it", listOf("Band"), "Album", 200_000) }
            s.lists[liked] = ArrayList()
        }
        Providers.testDoubles = listOf(a, b, c)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = false }

    /** Likes as a service lists them: the newest first. */
    private fun like(s: Likes, vararg songs: Int) { s.lists[liked] = songs.sortedDescending().map { n -> s.catalogue[n - 1].copy(addedAt = day(n)) }.toMutableList() }
    private fun numbers(s: Likes) = s.lists[liked]!!.map { it.title.removePrefix("Song ").toInt() }

    private fun group() {
        fun equal(s: Likes) = NwayEdit.Item(s.id, liked, "Liked", mode = NwayEdit.Mode.TWO_WAY)
        runBlocking { NwayEdit.create(env, NwayEdit.checked(env, NwayEdit.Draft("Likes", equal(a), listOf(equal(b), equal(c))))) }
    }
    private fun sync() = runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) }.forEach { assertTrue("${it.jobName}: ${it.error}", it.ok) }

    @Test fun anEmptyListGetsAllTheLikesFromTheOldest() {
        like(a, 1, 3, 5, 8); like(b, 2, 4, 6, 7)
        group()
        repeat(2) { sync() }
        assertEquals((1..8).toList(), numbers(c))
        // Their own stay as they were; what comes from the other is written from the oldest, and nothing is written twice.
        assertEquals(listOf(8, 5, 3, 1, 2, 4, 6, 7), numbers(a))
        assertEquals(listOf(7, 6, 4, 2, 1, 3, 5, 8), numbers(b))
    }

    /** The days are kept with the list on this device: the app started anew, a service that joins late still gets them. */
    @Test fun theDaysOutliveARestart() {
        c.step = 60_000
        like(a, 2, 9, 1); like(b, 4)
        group()
        sync()
        SharedGroups.forgetPlaces()
        assertEquals(mapOf(1 to day(1), 2 to day(2), 4 to day(4), 9 to day(9)),
            SharedGroups.localTracks(env, env.store.data.groups.single()).associate { it.title.removePrefix("Song ").toInt() to SharedGroups.likeDates(env, env.store.data.groups.single().id)[it.id] })
        sync()
        assertEquals(listOf(1, 2, 4, 9), numbers(c).sortedBy { n -> c.lists[liked]!!.first { it.title == "Song $n" }.addedAt })
        // An unlike takes the song off everywhere, its day too; liked again it has the new one.
        a.lists[liked]!!.removeAll { it.id == "a9" }
        repeat(2) { sync() }
        assertEquals(listOf(1, 2, 4), numbers(c).sorted())
        assertEquals(3, SharedGroups.likeDates(env, env.store.data.groups.single().id).size)
    }
}
