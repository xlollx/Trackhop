package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Whole runs with the place on the album and the album's artist, two services in memory. Invented songs. */
class PlaceRunsTest {
    private class Shop(id: String) : MemoryService(id) {
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').any { w -> w in words } }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop
    private var was = false

    private val rap = "Il sarto che cuciva la nebbia"
    private fun rap(id: String, title: String, length: String, no: Int) = song(title, "Capoverso", rap, length, id).copy(trackNo = no, discNo = 1)

    @Before fun setUp() {
        was = Features.build; Features.build = true
        env = ContractEnv()
        a = Shop("ova"); b = Shop("ovb")
        a.lists["p"] = ArrayList(); b.lists["p"] = ArrayList()
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun job(mirror: Boolean = true) = SyncJob("j", "Place", PlaylistRef("ova", "p", "p"), PlaylistRef("ovb", "p", "p"), mirrorRemovals = mirror).also { env.store.upsertJob(it) }
    private fun run(): SyncReport = runBlocking { SyncEngine(env).run(env.store.job("j")!!) }
    private fun there() = b.lists["p"]!!.map { it.id }

    /** The album renamed a song by a word: its own place tells it from the sibling whose title is closer. */
    @Test fun aRenamedSongIsTakenByItsPlaceAndItsSiblingIsNot() {
        a.lists["p"] = mutableListOf(rap("s1", "L'ancora inabissata di Re Tolomeo", "3:13", 7), rap("s2", "Prima Lettera Dal Fronte", "3:13", 2))
        b.catalogue += listOf(rap("renamed", "L'ancora perduta di Re Tolomeo", "3:13", 7), rap("other", "L'ancora inabissato di Re Alberico", "3:13", 9), rap("sibling", "Ultima Lettera Dal Fronte", "3:14", 11))
        job()
        val r = run()
        assertEquals("the renamed one is taken without a word", emptyList<String>(), r.reviewTracks.map { it.source.id } - "s2")
        assertEquals(setOf("renamed", "sibling"), there().toSet())
        assertEquals("the sibling is asked about", listOf("sibling"), r.reviewTracks.map { it.chosen.id })
        assertTrue(env.logs.toString(), env.logs.any { "matching changed" in it && "before taken as sure, now taken and asked about (one word of the title differs: prima / ultima)" in it })
        // Nothing more on the runs after.
        assertEquals(0, run().let { it.added + it.removed })
        // Told apart, the exact copy lets the sibling go and does not bring it back.
        val asked = r.reviewTracks.single()
        assertTrue(MatchExplain.maybeTwo(MatchExplain.ofReview(env.store.data, env.store.job("j")!!, asked, SyncEngine(env).matchPolicy(env.store.job("j")!!))))
        SyncEngine(env).twoSongs(env.store.job("j")!!, listOf(asked))
        run(); val last = run()
        assertEquals(listOf("renamed"), there()); assertEquals(listOf("s2"), last.unmatchedTracks.map { it.id })
    }

    /** With the right song there too, the sibling is not even looked at. */
    @Test fun theRightSongComesBeforeItsSibling() {
        a.lists["p"] = mutableListOf(rap("s2", "Prima Lettera Dal Fronte", "3:13", 2))
        b.catalogue += listOf(rap("sibling", "Ultima Lettera Dal Fronte", "3:13", 2), rap("right", "Prima lettera dal fronte", "3:13", 5))
        job()
        assertEquals(0, run().reviewTracks.size)
        assertEquals(listOf("right"), there())
    }

    @Test fun aCompilationsFileUnderTheAlbumsArtistIsTheSong() {
        val tape = "Forbice Mixtape, Vol. 3"
        a.lists["p"] = mutableListOf(song("Bugie & Cortesia", "Veltro", tape, "3:44", "s").copy(albumArtist = "Forbice Crew"), song("Stella Di Latta", "Coro Delle Grondaie", "Natale In Cortile", "2:51", "s2").copy(albumArtist = "Coro Delle Grondaie"))
        b.catalogue += listOf(song("Bugie & Cortesia", "Forbice Crew", tape, "3:44", "d"), song("Stella Di Latta", "Banda Sottoscala", "Natale In Cortile", "2:52", "cover").copy(albumArtist = "Banda Sottoscala"))
        job()
        val r = run()
        assertEquals(listOf("d"), there()); assertEquals(0, r.reviewTracks.size); assertEquals(listOf("s2"), r.unmatchedTracks.map { it.id })
    }

    /**
     * Matches 2.5.0 saved for a library of 300 songs that each side numbers its own way, half of them without a
     * number on one side: none is asked about, but the three siblings that were taken for one another.
     */
    @Test fun savedMatchesAreNotAskedAboutForTheirNumbers() {
        val w = listOf("Lantern", "Harbour", "Kestrel", "Orchard", "Gravel", "Meridian", "Velvet", "Thunder", "Copper", "Willow")
        val songs = (0 until 300).map { i -> song("${w[i % 10]} ${w[i / 10 % 10]} on the ${w[(i / 100 * 3 + i) % 10]} ${'A' + i / 100}lley", "Band ${i % 7}", "Album ${i / 12}", "3:${10 + i % 50}", "s$i").copy(trackNo = i % 12 + 1, discNo = 1) }
        a.lists["p"] = (songs + (0 until 3).map { rap("x$it", "Prima Lettera Dal Fronte Numero ${'A' + it}", "3:13", 2 + it) }).toMutableList()
        val held = songs.mapIndexed { i, t -> t.copy(id = "d$i", title = if (i % 5 == 0) t.title.lowercase() else t.title, trackNo = if (i % 2 == 0) 0 else t.trackNo + i % 4, discNo = i % 3) } +
            (0 until 3).map { rap("y$it", "Ultima Lettera Dal Fronte Numero ${'A' + it}", "3:14", 9 + it) }
        b.lists["p"] = held.toMutableList(); b.catalogue += held
        val keys = a.lists["p"]!!.zip(held).associate { (s, d) -> FileStore.cacheKey("ova", s.id, "ovb") to d.id }
        env.store.putMatches(keys, auto = true)
        env.store.update { d -> d.copy(autoMatches = keys.mapValues { (_, id) -> "4|$id" }) }
        job()
        val r = run()
        println("PLACE|saved matches: ${keys.size}, asked ${r.reviewTracks.size}: ${r.reviewTracks.map { it.source.title }}")
        assertEquals("sure when they were made", emptySet<String>(), r.reviewTracks.map { it.source.id }.toSet())
        assertEquals(0, r.added + r.removed); assertEquals(held.map { it.id }, there())
    }
}
