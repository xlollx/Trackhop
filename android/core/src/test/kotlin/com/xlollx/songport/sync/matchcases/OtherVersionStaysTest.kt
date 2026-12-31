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
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.RuleChanges
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A playlist that holds a song in another version than the source's, with no saved match between the
 * two: the matching before took them for one song, the one of now does not. No sync takes the song off
 * for that, nor adds the other version beside it, whatever way it removes: the review asks, once.
 * Where not said otherwise the catalogues have both versions. Invented songs.
 */
class OtherVersionStaysTest {
    /** A service whose search brings every song that shares a word of the title. */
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

    /** Each pair: the song, and what the playlist holds in its place. */
    private val pairs: Map<String, Pair<Track, Track>> = mapOf(
        "revisited" to (song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20") to song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21")),
        "piano" to (song("Paper Tide", "Veltro", "Low Tide Letters", "3:44") to song("Paper Tide (Piano Version)", "Veltro", "Low Tide Letters", "3:45")),
        "extended" to (song("Undertow", "Lumenfall", "Glass Orchard", "4:02") to song("Undertow (Extended Version)", "Lumenfall", "Glass Orchard", "4:04")),
        "edition" to (song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:41") to song("Nightjar: Synthwave Edition", "Hollow Meridian", "Glass Orchard", "3:41")),
        "number" to (song("Lantern", "Tin Sparrow Parade", "Northern Idiom", "3:10") to song("Lantern 2", "Tin Sparrow Parade", "Northern Idiom", "3:10")),
        "words" to (song("Brine", "Ash Of A Crown", "Salinity", "3:30") to song("Brine Over Gravel", "Ash Of A Crown", "Salinity", "3:36")),
        // Another song of the album, told by a word and its place; the same where nothing gives the place.
        "sibling" to (song("Prima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:13").copy(trackNo = 2, discNo = 1) to song("Ultima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:14").copy(trackNo = 11)),
        "unplaced" to (song("Quiet Harbour Road", "Veltro", "Forbice Mixtape", "3:13") to song("Silent Harbour Road", "Veltro", "Forbice Mixtape", "3:14")),
    )

    /** One the matching before took only where the search brought nothing better: another artist's song. */
    private val lone = song("Faultless", "Not For Hire Yet", "Low Tide Letters", "3:28") to song("Faultless", "North Fort", "Carbon Summer", "3:29")

    private fun on(s: MemoryService, t: Track) = t.copy(id = s.serviceId + "|" + t.title + "|" + t.artists.first())

    @Before fun setUp() {
        was = Features.build; Features.build = true
        SigCache.clear()
        env = ContractEnv()
        a = Shop("ova"); b = Shop("ovb")
        for (s in listOf(a, b)) { s.catalogue += pairs.values.flatMap { listOf(it.first, it.second) }.map { on(s, it) }; s.lists["p"] = ArrayList() }
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun titles(s: MemoryService) = s.lists["p"]!!.map { it.title + "|" + it.artists.first() }.sorted()
    private fun ref(s: MemoryService) = PlaylistRef(s.serviceId, "p", "p")

    /** [a] holds one side of every pair and [b] the other; [flip]: the source has the other version, the target the plain song. */
    private fun fill(flip: Boolean = false) {
        a.lists["p"] = pairs.values.map { on(a, if (flip) it.second else it.first) }.toMutableList()
        b.lists["p"] = pairs.values.map { on(b, if (flip) it.first else it.second) }.toMutableList()
    }

    private fun one(mirror: Boolean): SyncJob =
        SyncJob("j", "One", ref(a), ref(b), mirrorRemovals = mirror).also { env.store.upsertJob(it) }

    private fun twoWay() {
        env.store.upsertJob(SyncJob("ab", "Pair", ref(a), ref(b), linkedJobId = "ba", twoWayRemovals = true))
        env.store.upsertJob(SyncJob("ba", "Pair ↔", ref(b), ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true))
    }

    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { SyncEngine(env).run(env.store.job(it)!!) } }

    /** Nothing moved on either side over [rounds] runs, and each pair is asked about once: by one of the two halves. */
    private fun stays(rounds: Int = 3, questions: Int = pairs.size, sync: () -> List<SyncReport>) {
        val sides = titles(a) to titles(b)
        repeat(rounds) { n ->
            val r = sync()
            assertTrue(r.toString(), r.all { it.ok })
            assertEquals("run ${n + 1}: what the source holds", sides.first, titles(a))
            assertEquals("run ${n + 1}: what the target holds", sides.second, titles(b))
            assertEquals("run ${n + 1}: questions", questions, r.sumOf { it.reviewTracks.size })
        }
    }

    /** The pairs are what this is about: one song for the matching before, not surely one for the matching of now. */
    @Test fun theMatchingBeforeTookEachPairForOneSong() {
        for ((name, p) in pairs + ("artist" to lone)) for ((s, d) in listOf(p, p.second to p.first)) {
            assertTrue("$name: not taken before", RuleChanges.before(s, listOf(d), com.xlollx.songport.model.MatchPolicy()) != null)
            assertTrue("$name: sure now", Matcher.score(s, d) < Matcher.REVIEW_THRESHOLD)
        }
    }

    @Test fun mirrorKeepsTheOtherVersion() { fill(); one(mirror = true); stays { run("j") } }

    @Test fun mirrorKeepsThePlainSongForTheOtherVersion() { fill(flip = true); one(mirror = true); stays { run("j") } }

    @Test fun mirrorKeepsItWhereTheCatalogueHasNothingElse() {
        fill(); one(mirror = true)
        a.lists["p"]!! += on(a, lone.first); b.lists["p"]!! += on(b, lone.second)
        b.catalogue.clear(); b.catalogue += b.lists["p"]!!
        stays(questions = pairs.size + 1) { run("j") }
    }

    @Test fun aSyncThatOnlyAddsMakesNoSecondCopy() { fill(); one(mirror = false); stays { run("j") } }

    @Test fun twoWayMovesNothing() { fill(); twoWay(); stays { run("ab", "ba") } }

    @Test fun twoWayMovesNothingWhicheverSideHasIt() { fill(flip = true); twoWay(); stays { run("ab", "ba") } }

    @Test fun playlistsKeptEqualMoveNothing() {
        for (flip in listOf(false, true)) {
            tearDown(); setUp(); fill(flip)
            val g = Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true))
            stays { runBlocking { Nway.run(env, SyncEngine(env), g) } }
        }
    }

    @Test fun anExactCopyOfAMultiSyncKeepsIt() {
        for (flip in listOf(false, true)) {
            tearDown(); setUp(); fill(flip)
            fun item(s: MemoryService, m: NwayEdit.Mode) = NwayEdit.Item(s.serviceId, "p", "p", mode = m, asked = true)
            NwayEdit.create(env, NwayEdit.Draft("Copy", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
            stays { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } }
        }
    }

    /**
     * The search now takes another track by a rule that forgives, while the playlist holds the one the
     * matching before preferred: it stays, and is asked about.
     */
    @Test fun aTrackTakenByForgivingDoesNotTakeAnothersPlace() {
        val s = song("Il sarto contro la nebbia", "Veltro", "Forbice Mixtape", "2:58")
        val held = song("Il sarto contro la nebbia", "Veltro", "Altre Storie", "3:15"); val forgiven = song("Il sarto contro la nebbia", "Various Artists", "Forbice Mixtape", "2:58")
        b.catalogue += listOf(on(b, held), on(b, forgiven)); a.catalogue += on(a, s)
        a.lists["p"] = mutableListOf(on(a, s)); b.lists["p"] = mutableListOf(on(b, held))
        one(mirror = true)
        val r = run("j").single()
        assertEquals(listOf(held.artists.first()), b.lists["p"]!!.map { it.artists.first() })
        assertEquals(1, r.reviewTracks.size)
        assertEquals(0, r.added + r.removed)
    }

    // ------------------------------------------------------------------ the answers

    /** "Looks right": one song from now on, never asked again, whichever half of the pair asked. */
    @Test fun keptItIsNeverAskedAgain() {
        fill(); twoWay(); run("ab", "ba")
        for (r in env.store.data.reports.filter { it.reviewTracks.isNotEmpty() }) SyncEngine(env).confirmMatches(r.id, r.reviewTracks)
        stays(questions = 0) { run("ab", "ba") }
    }

    /** "Two songs": each goes its own way, and they are not taken for one again. Nothing is written by the answer itself. */
    @Test fun saidTwoSongsEachGoesItsOwnWay() {
        fill(); twoWay(); run("ab", "ba")
        val sides = titles(a) to titles(b)
        for (r in env.store.data.reports.filter { it.reviewTracks.isNotEmpty() }) SyncEngine(env).twoSongs(env.store.job(r.jobId)!!, r.reviewTracks)
        assertEquals(sides, titles(a) to titles(b))
        assertTrue(env.store.data.reports.all { it.reviewTracks.isEmpty() })
        repeat(3) { run("ab", "ba") }
        val both = (sides.first + sides.second).sorted()
        assertEquals("both versions on both sides, once each", both, titles(a)); assertEquals(both, titles(b))
        assertEquals(0, run("ab", "ba").sumOf { it.reviewTracks.size + it.added + it.removed })
    }

    /** The same on an exact copy: the source's version comes, the other goes, as the person was told. */
    @Test fun saidTwoSongsAnExactCopyIsTheSourcesVersion() {
        fill(); one(mirror = true); val r = run("j").single()
        SyncEngine(env).twoSongs(env.store.job("j")!!, r.reviewTracks)
        repeat(2) { run("j") }
        assertEquals(titles(a), titles(b))
        assertEquals(0, run("j").single().reviewTracks.size)
    }

    /** An open question is no saved match for another playlist: there the song itself is looked for. */
    @Test fun anotherPlaylistDoesNotTakeAnOpenQuestionAsSettled() {
        fill(); one(mirror = true); run("j")
        a.lists["q"] = a.lists["p"]!!.toMutableList(); b.lists["q"] = ArrayList()
        env.store.upsertJob(SyncJob("k", "Two", PlaylistRef("ova", "q", "q"), PlaylistRef("ovb", "q", "q")))
        run("k")
        assertEquals(titles(a), b.lists["q"]!!.map { it.title + "|" + it.artists.first() }.sorted())
        stays(rounds = 2) { run("j") }
    }

    /** The person's word goes with a configuration file, and an older store reads as one without any. */
    @Test fun theAnswerIsInAConfigurationFile() {
        env.store.putTwoSongs("ova", "ovb", listOf("x" to "y"))
        assertTrue(env.store.areTwoSongs("ovb", "y", "ova", "x"))
        val file = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        val other = ContractEnv()
        com.xlollx.songport.data.ConfigBackup.import(other, com.xlollx.songport.data.ConfigBackup.read(file))
        assertTrue(other.store.areTwoSongs("ova", "x", "ovb", "y"))
    }

    /**
     * How many pairs fall under the rule: where a playlist holds just what the matching before took for the
     * song and nothing is saved. Asked: the two stay one song and the review asks. Of those, the ones the
     * rules alone would have taken off or doubled.
     */
    @Test fun thePairsThatFallUnderTheRule() {
        fun count(name: String, all: List<Triple<Track, List<Track>, com.xlollx.songport.model.MatchPolicy>>): Pair<List<String>, List<String>> {
            val asked = ArrayList<String>(); val lost = ArrayList<String>(); var taken = 0
            for ((s, found, policy) in all) {
                val old = RuleChanges.before(s, found, policy) ?: continue
                taken++
                val now = Matcher.score(s, old.track, policy)
                if (now >= policy.reviewThreshold || now >= Matcher.before(s, old.track, policy)) continue
                asked += s.id
                if (now < policy.acceptThreshold) lost += s.id
            }
            println("MATCH-STEP-1 $name: $taken pairs taken before; asked ${asked.size} $asked; taken off or doubled without the rule ${lost.size} $lost")
            return asked to lost
        }
        val gold = count("gold set, nothing saved", com.xlollx.songport.sync.matchbench.MatchBench.loadGold().map { Triple(it.source, it.candidates, it.policy) })
        assertEquals(setOf("artist_names-05/s", "title_style-08/s"), gold.first.toSet())
        count("invented cases, nothing saved", MatchCases.cases.map { c -> Triple(c.source.copy(id = c.id), c.candidates, c.policy) })
        Unit
    }
}
