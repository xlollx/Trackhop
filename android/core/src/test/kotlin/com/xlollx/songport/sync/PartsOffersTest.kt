package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** One song that is several tracks on the other service, recognised by the search and offered in the review ([PartsOffers]): nothing by itself, one tap adds them, "Not this" is for good. */
class PartsOffersTest {
    /** Finds what has a word of the title asked for, as a service does. */
    private class Shop(id: String) : MemoryService(id) {
        val asked = ArrayList<String>()
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            asked += track.title
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').containsAll(words) }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop
    private lateinit var engine: SyncEngine

    private fun t(id: String, title: String, seconds: Int, no: Int = 0, album: String = "Thin Weather") = Track(id = id, title = title, artists = listOf("Marrowbrook"), album = album, durationMs = seconds * 1000L, trackNo = no)
    private val whole = t("a-w", "Lantern Street / Copper Rain", 401)
    private val parts = listOf(t("b-1", "Lantern Street", 190, 4), t("b-2", "Copper Rain", 210, 5))
    private fun other(side: String, n: Int) = t("$side-o$n", listOf("Harbour Glass", "Velvet Compass", "Orchard Signal", "Winter Almanac")[n], 200 + n)
    private val listA get() = a.lists["p"]!!
    private val listB get() = b.lists["p"]!!
    private fun ids(l: List<Track>) = l.map { it.id }

    @Before fun setUp() {
        com.xlollx.songport.Features.build = true
        com.xlollx.songport.shared.SigCache.clear()
        env = ContractEnv()
        a = Shop("spa"); b = Shop("spb")
        Providers.testDoubles = listOf(a, b)
        engine = SyncEngine(env)
        a.lists["p"] = (0..3).map { other("a", it) }.toMutableList()
        b.lists["p"] = (0..3).map { other("b", it) }.toMutableList()
        a.catalogue += listA; b.catalogue += listB
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); com.xlollx.songport.Features.build = false }

    private fun one(from: Shop = a, to: Shop = b) = SyncJob("j", "One", PlaylistRef(from.serviceId, "p", "p"), PlaylistRef(to.serviceId, "p", "p")).also { env.store.upsertJob(it) }
    private fun run(id: String = "j"): SyncReport = runBlocking { SyncEngine(env).run(env.store.job(id)!!) }.also { assertTrue("${it.error}", it.ok) }
    private fun offers(r: SyncReport) = PartsOffers.of(env.store.data, env.store.job(r.jobId), env.store.report(r.id) ?: r)
    /** The song on the source, its two tracks in the target's catalogue. */
    private fun split() { a.catalogue += whole; listA.add(2, whole); b.catalogue += parts }

    @Test fun aSplitIsOfferedAndAddedWithOneTap() {
        split(); one()
        val r = run()
        assertEquals("nothing by itself", 0, r.added); assertEquals(listOf("a-w"), ids(r.unmatchedTracks))
        val o = offers(r).single()
        assertEquals(listOf("b-1", "b-2"), ids(o.parts)); assertEquals(listOf(4, 5), o.numbers); assertEquals("Thin Weather", o.album); assertEquals(400_000L, o.together); assertFalse(o.merge)
        assertTrue(env.logs.any { "offered in the review" in it })
        // A run that does not search the song again still has the offer.
        val again = run()
        assertEquals(1, offers(again).size)
        assertTrue(runBlocking { engine.takeOffer(o.key, again.id) })
        assertEquals(listOf("b-1", "b-2"), ids(listB).takeLast(2))
        assertTrue(offers(again).isEmpty()); assertTrue(env.store.report(again.id)!!.unmatchedTracks.isEmpty()); assertTrue(env.store.data.partsOffers.isEmpty())
        val last = run()
        assertEquals(0, last.added + last.removed + last.unmatchedTracks.size); assertEquals(6, listB.size)
        assertFalse("taken once", runBlocking { engine.takeOffer(o.key, again.id) })
    }

    @Test fun notThisIsForGood() {
        split(); val job = one()
        val o = offers(run()).single()
        engine.refuseOffer(o.key)
        val r = run(); assertTrue(offers(r).isEmpty()); assertEquals(listOf("a-w"), ids(r.unmatchedTracks))
        env.store.forgetMisses(job, listOf("a-w"))
        assertTrue(offers(run()).isEmpty())
        assertEquals(4, listB.size)
    }

    @Test fun aMergeIsOfferedAndAddedOnce() {
        // The other way round: two songs here, one track there.
        b.catalogue += parts; listB.addAll(1, parts); a.catalogue += whole
        one(b, a)
        val r = run()
        assertEquals(0, r.added); assertEquals(listOf("b-1", "b-2"), ids(r.unmatchedTracks))
        val o = offers(r).single()
        assertTrue(o.merge); assertEquals("a-w", o.one.id); assertEquals(listOf("b-1", "b-2"), ids(o.sources))
        assertTrue(runBlocking { engine.takeOffer(o.key, r.id) })
        assertEquals(1, listA.count { it.id == "a-w" }); assertEquals(5, listA.size)
        assertTrue(env.store.report(r.id)!!.unmatchedTracks.isEmpty())
        repeat(2) { run().let { l -> assertEquals(0, l.added + l.removed + l.unmatchedTracks.size) } }
        assertEquals(5, listA.size)
    }

    @Test fun aSongFixedMeanwhileTakesTheOfferAway() {
        split(); val job = one()
        val r = run()
        engine.ignore(job, r.id, whole)
        assertTrue(offers(r).isEmpty())
        assertFalse(runBlocking { engine.takeOffer(env.store.data.partsOffers.keys.single(), r.id) })
        assertEquals(4, listB.size)
    }

    @Test fun aTrackThatAnotherSongIsAlreadyIsNotOffered() {
        // "Lantern Street" is in the source on its own too: the person ticks them, if so.
        split(); val alone = t("a-l", "Lantern Street", 190); a.catalogue += alone; listA += alone
        one()
        val r = run()
        assertEquals(listOf("b-1"), ids(r.addedTracks)); assertTrue(offers(r).isEmpty())
    }

    @Test fun whatLooksLikeItAndIsNotIsNotOffered() {
        split(); b.catalogue.removeAll { it.id == "b-2" }; b.catalogue += t("b-2", "Copper Rain", 290, 5)
        one()
        assertTrue("lengths", offers(run()).isEmpty())
        // A track there no more: the offer of before goes.
        b.catalogue.removeAll { it.id == "b-2" }; b.catalogue += parts[1]
        env.store.forgetMisses(env.store.job("j")!!, listOf("a-w")); assertEquals(1, offers(run()).size)
        b.catalogue.removeAll { it.id == "b-2" }
        env.store.forgetMisses(env.store.job("j")!!, listOf("a-w")); assertTrue(offers(run()).isEmpty())
    }

    @Test fun eachPartIsSearchedOnceAndOnlyForSuchATitle() {
        split(); one(); run()
        assertEquals(1, b.asked.count { it == "Lantern Street" }); assertEquals(1, b.asked.count { it == "Copper Rain" })
        b.asked.clear(); run(); assertTrue(b.asked.isEmpty())
    }

    @Test fun twoSyncsThatWaitForItAreSettledTogether() {
        split(); one()
        b.lists["q"] = mutableListOf(other("b", 0))
        env.store.upsertJob(SyncJob("k", "Two", PlaylistRef("spa", "p", "p"), PlaylistRef("spb", "q", "q")))
        run(); run("k")
        val (_, o) = PartsOffers.all(env.store.data).single()
        assertTrue(runBlocking { engine.takeOffer(o.key) })
        assertEquals(listOf("b-1", "b-2"), ids(listB).takeLast(2)); assertEquals(listOf("b-1", "b-2"), ids(b.lists["q"]!!).takeLast(2))
        assertTrue(PartsOffers.all(env.store.data).isEmpty() && ToFix.items(env.store.data).isEmpty())
    }

    @Test fun aMultiSyncKeepsOneEntry() {
        split()
        Nway.create(env, "Equal", listOf(PlaylistRef("spa", "p", "p") to true, PlaylistRef("spb", "p", "p") to true))
        fun all() = runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) }.onEach { assertTrue("${it.error}", it.ok) }
        val r = all().first { offers(it).isNotEmpty() }
        val o = offers(r).single()
        assertTrue(runBlocking { engine.takeOffer(o.key, r.id) })
        assertEquals(listOf("b-1", "b-2"), ids(listB).takeLast(2))
        repeat(3) { all().forEach { assertEquals("${it.jobName}: ${it.addedTracks} ${it.removedTracks}", 0, it.added + it.removed) } }
        assertEquals(5, listA.size); assertEquals(6, listB.size)
    }
}
