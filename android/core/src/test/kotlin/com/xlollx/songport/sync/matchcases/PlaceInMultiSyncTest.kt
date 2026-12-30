package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * The place on the album and the album's artist in a multi sync, whose saved list has neither: they are told for the run
 * ([SharedGroups.tellPlaces]), and a multi sync knows the songs a sync from one playlist to another knows.
 * Two services in memory, invented songs. Each service has a song only as it writes it.
 */
class PlaceInMultiSyncTest {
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
        env = ContractEnv(); SharedGroups.forgetPlaces()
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
    private val long = song("Never Gonna Mock With Me Again Tonight", "Lumenfall", "Glass Orchard", "4:02", "s").at(4)
    private val longThere = song("Never Gonna Mess With Me Again Tonight", "Lumenfall", "Glass Orchard", "4:02", "d").at(4)

    /** The one-way exact copy knows the compilation's file for the song: it stays. */
    @Test fun aMirrorKeepsTheCompilationsFile() {
        fill(mine, file); mirror()
        assertEquals(listOf("d"), b.lists["p"]!!.map { it.id })
    }

    /** The same two playlists as a multi sync with an exact copy. */
    @Test fun aMultiSyncWithAnExactCopyKeepsTheCompilationsFile() {
        fill(mine, file); multiWithExactCopy()
        assertEquals("the exact copy still holds the file", listOf("d"), b.lists["p"]!!.map { it.id })
    }

    /** Kept equal: the song is one song on both sides, not one "not found" on each. */
    @Test fun playlistsKeptEqualKnowTheCompilationsFile() {
        fill(mine, file); val r = keptEqual()
        assertEquals("nothing is 'not found'", 0, r.sumOf { it.unmatchedTracks.size })
    }

    /** One way, a word of a long title and the same place: sure, no question. */
    @Test fun oneWayTheSamePlaceForgivesTheWord() {
        fill(long, longThere); val r = mirror()
        assertEquals(listOf("d"), b.lists["p"]!!.map { it.id }); assertEquals(0, r.reviewTracks.size)
    }

    /** The same pair in a multi sync. */
    @Test fun inAMultiSyncTheSamePlaceForgivesTheWord() {
        fill(long, longThere); val r = keptEqual()
        assertEquals("no question", 0, r.sumOf { it.reviewTracks.size })
    }

    /** What the list is told is in memory only: its saved file has none of it, and the app started anew is told again by the next run. */
    @Test fun theListIsToldAgainAfterARestartAndSavesNothing() {
        fill(mine, file); keptEqual()
        val group = env.store.data.groups.single()
        fun hub() = SharedGroups.listing(env, group).single()
        assertEquals(5 to "Forbice Crew", hub().trackNo to hub().albumArtist)
        val saved = java.io.File(java.io.File(env.dataDir, "shared"), "${group.id}.json").readText()
        for (word in listOf("trackNo", "discNo", "albumArtist")) assertFalse(word, word in saved)
        SharedGroups.forgetPlaces()
        assertEquals(0 to "", hub().trackNo to hub().albumArtist)
        val r = runBlocking { Nway.run(env, SyncEngine(env), group) }
        assertEquals(0, r.sumOf { it.added + it.removed + it.unmatchedTracks.size + it.reviewTracks.size })
        assertEquals(5 to "Forbice Crew", hub().trackNo to hub().albumArtist)
    }

    /** A place is told only by a song that is the entry by title and album: a match under another name numbers another track, or another album. */
    @Test fun aPlaceIsToldOnlyForTheEntrysOwnTitleAndAlbum() {
        val group = runBlocking { Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true)) }
        SharedGroups.add(env, group, listOf(long.at(0, 0)))
        fun hub() = SharedGroups.listing(env, group).single()
        SharedGroups.tellPlaces(env, group.id, listOf(longThere to hub(), long.copy(album = "Glass Orchard (Deluxe Edition)").at(9) to hub()))
        assertEquals(0, hub().trackNo)
        SharedGroups.tellPlaces(env, group.id, listOf(long to hub(), long.at(12) to hub()))
        assertEquals("the first to tell it is kept", 4, hub().trackNo)
    }

    /**
     * A list 2.5.0 left with the song twice, as each service writes it (it did not know them for one song): once they are known
     * nothing moves, and the song taken off one playlist does not come back there. The other keeps its own, as with 2.5.0: the list has it twice.
     */
    @Test fun aListThatHeldTheSongTwiceStaysQuiet() {
        val other = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20").at(1)
        for (from in listOf("a", "b")) {
            tearDown(); setUp()
            fun bare(t: Track) = t.copy(trackNo = 0, discNo = 0, albumArtist = "")
            for ((s, t) in listOf(a to mine, b to file)) { s.lists["p"] = mutableListOf(bare(t), other.copy(id = "o" + s.serviceId)); s.catalogue += s.lists["p"]!! }
            keptEqual()
            val group = env.store.data.groups.single()
            assertEquals(3, SharedGroups.listing(env, group).size)
            env.store.update { d -> d.copy(autoMatches = d.autoMatches.mapValues { (_, v) -> "4|" + v.substringAfter('|') }, missRevision = 4) }
            SharedGroups.forgetPlaces()
            for ((s, t) in listOf(a to mine, b to file)) { s.lists["p"]!![0] = t; s.catalogue[0] = t }
            fun run() = runBlocking { Nway.run(env, SyncEngine(env), group) }
            fun ids() = a.lists["p"]!!.map { it.id } to b.lists["p"]!!.map { it.id }
            repeat(2) { run(); assertEquals(listOf("s", "oova") to listOf("d", "oovb"), ids()) }
            (if (from == "a") a else b).lists["p"]!!.removeAt(0)
            run(); val once = ids()
            repeat(2) { run(); assertEquals("taken off $from, it does not go back and forth", once, ids()) }
            assertEquals("taken off $from", if (from == "a") listOf("oova") to listOf("d", "oovb") else listOf("s", "oova") to listOf("oovb"), once)
        }
    }

    /** Known for one song from the first run, it is one entry of the list: taken off one playlist, it leaves the other. */
    @Test fun aSongKnownForOneLeavesBothPlaylists() {
        fill(mine, file); val o = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20").at(1)
        for (s in listOf(a, b)) { s.lists["p"]!! += o.copy(id = "o" + s.serviceId); s.catalogue += s.lists["p"]!!.last() }
        keptEqual()
        val group = env.store.data.groups.single()
        assertEquals(2, SharedGroups.listing(env, group).size)
        b.lists["p"]!!.removeAt(0)
        repeat(2) { runBlocking { Nway.run(env, SyncEngine(env), group) } }
        assertEquals(listOf("oova") to listOf("oovb"), a.lists["p"]!!.map { it.id } to b.lists["p"]!!.map { it.id })
    }
}
