package com.xlollx.songport.sync

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Pacer
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections

/**
 * Settings, "Exact recording via Deezer" off: a sync, and the lists it fills, ask nothing of
 * MusicBrainz (nor of Deezer's catalogue). What was learned before the setting went off is still
 * used. The world below stands in for both hosts and writes down every question; each test that
 * expects silence also shows that the same work asks when the setting is on.
 */
class LookupsOffTest {
    private val rec = "5fb524f1-8cc8-4c04-a921-e34c0a911ea7"
    private val work = "b3edbc7d-4147-33b4-97d9-afca723b955e"
    private val artist = "aaaaaaaa-0000-0000-0000-000000000001"
    private val hits: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val world = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val p = ex.requestURI.path
            hits += p
            val body = when {
                p.endsWith("/isrc/FRZ118100004") -> """{"recordings":[{"id":"$rec","artist-credit":[{"artist":{"id":"$artist"}}]}]}"""
                p.endsWith("/recording/$rec") -> """{"id":"$rec","relations":[{"target-type":"work","work":{"id":"$work"}}]}"""
                p.endsWith("/work/$work") -> """{"id":"$work","title":"Les Chants magnétiques, Part 4","aliases":[{"name":"Magnetic Fields, Part 4"}]}"""
                p.trimEnd('/').endsWith("/artist") -> """{"artists":[{"id":"$artist","name":"周杰倫","sort-name":"Chou, Jay","score":100,"aliases":[{"name":"Jay Chou"}]}]}"""
                else -> null
            }
            val bytes = (body ?: """{"error":"x"}""").toByteArray()
            ex.sendResponseHeaders(if (body != null) 200 else 404, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val env = ContractEnv()
    private var clock = 1_700_000_000_000L
    private val v2 = Features.build

    @Before fun setUp() {
        val base = "http://127.0.0.1:${world.address.port}"
        MusicBrainz.base = "$base/ws/2"; MusicBrainz.now = { clock }; MusicBrainz.pace = Pacer(0)
        IsrcOracle.base = "$base/deezer"; IsrcOracle.pace = Pacer(0); IsrcOracle.enabled = true
        Features.build = true
        forget()
    }

    @After fun tearDown() {
        world.stop(0)
        MusicBrainz.base = "https://musicbrainz.org/ws/2"; MusicBrainz.now = { System.currentTimeMillis() }; MusicBrainz.pace = Pacer(1100)
        IsrcOracle.base = "https://api.deezer.com"; IsrcOracle.pace = Pacer(120); IsrcOracle.enabled = false
        Features.build = v2
        Providers.testDoubles = emptyList()
        forget()
    }

    /** A new process: what was in memory is gone, what was saved is not. */
    private fun forget() { MusicBrainz.reset(); IsrcOracle.reset(); ArtistAliases.reset() }

    private fun lookups(on: Boolean) = env.store.updateSettings { it.copy(isrcLookup = on) }

    /** A personal server in memory: the file tagged with the recording, else by title. */
    private class Library(id: String = "subsonic") : MemoryService(id) {
        override val matchesByMbid = true
        override suspend fun search(ctx: Env, track: Track): List<Track> =
            catalogue.filter { c -> c.mbids.any { it in track.mbids } }.ifEmpty { super.search(ctx, track) }
    }

    private val byTitle = Track("s1", "Battery", listOf("Metallica"), "Master of Puppets", 312_000, isrc = "USEE10001001")
    private val otherName = Track("s2", "Chants Magnetiques, Pt. 4", listOf("Jean-Michel Jarre"), "Les concerts en Chine", 380_000, isrc = "FRZ118100004")
    private val otherScript = Track("s3", "晴天", listOf("周杰倫"), "葉惠美", 269_000)
    private val nowhere = Track("s4", "Nobody Has This", listOf("Solar Fields"), "", 200_000)

    private fun source() = MemoryService("msrc").apply { lists["p"] = mutableListOf(byTitle, otherName, otherScript, nowhere) }
    private fun library(id: String = "subsonic") = Library(id).apply {
        catalogue += Track("d1", "Battery", listOf("Metallica"), "Master of Puppets", 312_000)
        catalogue += Track("d2", "Magnetic Fields, Part 4", listOf("Jean-Michel Jarre"), "The Concerts in China", 381_000)
    }

    private fun sync(from: MemoryService, p: String, to: MemoryService, t: String, id: String = "j"): SyncReport = runBlocking {
        Providers.testDoubles = listOf(from, to)
        to.lists.getOrPut(t) { ArrayList() }
        val job = SyncJob(id = id, name = id, source = PlaylistRef(from.id, p, p), target = PlaylistRef(to.id, t, t)).also { env.store.upsertJob(it) }
        SyncEngine(env).run(job)
    }

    @Test fun aSyncToAPersonalServerAsksNothing() {
        lookups(false)
        val lib = library()
        val r = sync(source(), "p", lib, "t")
        assertEquals("asked: $hits", emptyList<String>(), hits)
        // What the title finds is found as ever; the piece under another name needs MusicBrainz.
        assertEquals(listOf("d1"), lib.lists["t"]!!.map { it.id })
        assertEquals(3, r.unmatchedTracks.size)

        // On again, in the same process: a run asks, by the ISRC, the work's names and the artist's. The songs
        // not found meanwhile are remembered as such for a month, so they wait for "Search again".
        lookups(true)
        assertEquals(3, env.store.forgetLastMisses(env.store.data.jobs.single()))
        sync(source(), "p", lib, "t")
        for (path in listOf("/ws/2/isrc/FRZ118100004", "/ws/2/work/$work")) assertTrue("$path not in $hits", path in hits)
        assertTrue("no artist in $hits", hits.any { it.trimEnd('/').endsWith("/artist") })
        assertEquals(setOf("d1", "d2"), lib.lists["t"]!!.map { it.id }.toSet())
    }

    @Test fun neitherDoTheTwoWaysBetweenTwoServers() {
        lookups(false)
        val one = library("subsonic"); val two = library("jellyfin")
        one.lists["p"] = mutableListOf(byTitle, otherName); two.lists["t"] = mutableListOf(otherScript)
        sync(one, "p", two, "t", "there")
        sync(two, "t", one, "p", "back")
        assertEquals("asked: $hits", emptyList<String>(), hits)
        lookups(true)
        sync(one, "p", two, "t", "there")
        assertTrue(hits.isNotEmpty())
    }

    @Test fun theMissingListAndLidarrsListAskNothing() = runBlocking {
        lookups(false)
        sync(source(), "p", library(), "t")
        val wants = Wanted.list(env)
        assertEquals(3, wants.size)
        assertEquals(0, Wanted.lidarr(env, wants).json.size)
        assertEquals(0, Wanted.lidarr(env, wants, lookUp = true).json.size)
        assertEquals("asked: $hits", emptyList<String>(), hits)
        lookups(true)
        assertTrue(Wanted.lidarr(env, wants).json.isNotEmpty())
        assertTrue(hits.isNotEmpty())
    }

    @Test fun whatWasLearnedBeforeIsStillUsedHoweverOld() = runBlocking {
        lookups(true)
        MusicBrainz.recordings(env, "FRZ118100004")
        val names = MusicBrainz.otherTitles(env, "FRZ118100004")
        ArtistAliases.learn(env, "周杰倫")
        assertEquals(artist, MusicBrainz.artistByName(env, "周杰倫"))
        hits.clear()

        lookups(false)
        forget()
        clock += 400L * 24 * 3_600_000 // Long past the day each would be asked again.
        assertEquals(listOf(rec), MusicBrainz.recordings(env, "FRZ118100004"))
        assertEquals(names, MusicBrainz.otherTitles(env, "FRZ118100004"))
        ArtistAliases.learn(env, "周杰倫")
        assertTrue(ArtistAliases.same("周杰伦", "jay chou"))
        assertEquals(artist, MusicBrainz.artistByName(env, "周杰倫"))
        assertEquals("asked: $hits", emptyList<String>(), hits)

        // On again: they are old, so each is asked again, without a restart.
        lookups(true)
        MusicBrainz.recordings(env, "FRZ118100004"); ArtistAliases.learn(env, "周杰倫"); MusicBrainz.artistByName(env, "周杰倫")
        assertEquals(hits.toString(), 3, hits.size)
    }

    /** A page opened to ask MusicBrainz (Setlists, Concerts, Records) goes on asking: this setting is the syncs'. */
    @Test fun aPageThatAsksMusicBrainzStillDoes() = runBlocking {
        lookups(false)
        assertTrue(MusicBrainz.get("artist?query=x")!!.contains("Jay Chou"))
        assertTrue(ArtistSuggest.musicBrainz("jay chou").isNotEmpty())
        assertEquals(2, hits.size)
    }
}
