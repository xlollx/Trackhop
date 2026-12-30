package com.xlollx.songport.sync.reviewprobes

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Review of step 2: what each test asks for is what the release notes say; a test that fails shows a fault.
 * Two services in memory, invented songs. Each service has a song only as it writes it.
 */
class Step2FindingsTest {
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
    private val tape = "Forbice Mixtape, Vol. 3"
    private fun Track.at(no: Int, disc: Int = 1) = copy(trackNo = no, discNo = disc)

    @Before fun setUp() {
        was = Features.build; Features.build = true
        SigCache.clear()
        env = ContractEnv()
        a = Shop("ova"); b = Shop("ovb")
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun fill(here: Track, there: Track) {
        a.lists["p"] = mutableListOf(here); b.lists["p"] = mutableListOf(there)
        a.catalogue += here; b.catalogue += there
    }
    private fun ref(s: MemoryService) = PlaylistRef(s.serviceId, "p", "p")
    private fun mirror(): SyncReport = runBlocking {
        env.store.upsertJob(SyncJob("j", "One", ref(a), ref(b), mirrorRemovals = true)); SyncEngine(env).run(env.store.job("j")!!)
    }
    private fun multiWithExactCopy(): List<SyncReport> = runBlocking {
        fun item(s: MemoryService, m: NwayEdit.Mode) = NwayEdit.Item(s.serviceId, "p", "p", mode = m, asked = true)
        NwayEdit.create(env, NwayEdit.Draft("Copy", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
        Nway.run(env, SyncEngine(env), env.store.data.groups.single())
    }
    private fun keptEqual(): List<SyncReport> = runBlocking {
        Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true)); Nway.run(env, SyncEngine(env), env.store.data.groups.single())
    }

    private val mine = song("Bugie & Cortesia", "Veltro", tape, "3:44", "s").at(5).copy(albumArtist = "Forbice Crew")
    private val file = song("Bugie & Cortesia", "Forbice Crew", tape, "3:44", "d").at(5).copy(albumArtist = "Forbice Crew")
    private val long = song("The Long Road Back To Mountain Home", "Lumenfall", "Glass Orchard", "4:02", "s").at(4)
    private val longThere = song("The Long Road Back To Mtn Home", "Lumenfall", "Glass Orchard", "4:02", "d").at(4)

    /** The one-way exact copy knows the compilation's file for the song: it stays. This passes. */
    @Test fun aMirrorKeepsTheCompilationsFile() {
        fill(mine, file); mirror()
        assertEquals(listOf("d"), b.lists["p"]!!.map { it.id })
    }

    /** The same two playlists as a multi sync with an exact copy: the shared list keeps no album's artist, and the file is taken off. */
    @Test fun aMultiSyncWithAnExactCopyKeepsTheCompilationsFile() {
        fill(mine, file); multiWithExactCopy()
        assertEquals("the exact copy still holds the file", listOf("d"), b.lists["p"]!!.map { it.id })
    }

    /** Kept equal: the song is one song on both sides, not one "not found" on each. */
    @Test fun playlistsKeptEqualKnowTheCompilationsFile() {
        fill(mine, file); val r = keptEqual()
        println("REVIEW-PROBE2|kept equal, album artist|a ${a.lists["p"]!!.map { it.id }} b ${b.lists["p"]!!.map { it.id }} not found ${r.map { it.unmatchedTracks.map { t -> t.title } }}")
        assertEquals("nothing is 'not found'", 0, r.sumOf { it.unmatchedTracks.size })
    }

    /** One way, a word of a long title and the same place: sure, no question. This passes. */
    @Test fun oneWayTheSamePlaceForgivesTheWord() {
        fill(long, longThere); val r = mirror()
        assertEquals(listOf("d"), b.lists["p"]!!.map { it.id }); assertEquals(0, r.reviewTracks.size)
    }

    /** The same pair in a multi sync: the shared list keeps no track number, so the pair 2.5.0 took as sure is asked about. */
    @Test fun inAMultiSyncTheSamePlaceForgivesTheWord() {
        fill(long, longThere); val r = keptEqual()
        println("REVIEW-PROBE2|kept equal, word and place|asked ${r.map { it.reviewTracks.map { t -> t.source.title + " > " + t.chosen.title } }}")
        assertEquals("no question", 0, r.sumOf { it.reviewTracks.size })
    }

    private fun band(x: Double, p: MatchPolicy = MatchPolicy()) = if (x >= p.reviewThreshold) "SURE" else if (x >= p.acceptThreshold) "ASK" else "NO"

    /** "Thin Weather 2" is another album than "Thin Weather": its third track under a title one word away is not sure (2.5.0: asked). */
    @Test fun aSequelAlbumsSamePlaceDoesNotForgiveAWord() {
        val s = song("Love Me Tender", "Marrowbrook", "Thin Weather", "3:20").at(3); val c = song("Love Me Sweet", "Marrowbrook", "Thin Weather 2", "3:20").at(3)
        assertEquals("ASK", band(Matcher.before(s, c, MatchPolicy())))
        assertEquals("ASK", band(Matcher.verdict(s, c, MatchPolicy()).score))
    }

    /** A file with no disc tag may be of any disc: track 3 of an unknown disc against disc 1, track 3 is not the same place. */
    @Test fun aDiscNotSaidIsNotProofOfTheFirst() {
        val s = song("Love Me Tender", "Marrowbrook", "Thin Weather", "3:20").at(3, 1); val c = song("Love Me Sweet", "Marrowbrook", "Thin Weather", "3:20").at(3, 0)
        assertEquals("ASK", band(Matcher.verdict(s, c, Matcher.SERVER_POLICY).score, Matcher.SERVER_POLICY))
    }
}
