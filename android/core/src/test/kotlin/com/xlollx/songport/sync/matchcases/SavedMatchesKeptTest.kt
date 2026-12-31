package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ArtistAliases
import com.xlollx.songport.sync.DecisionKind
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.MatchExplain.Reason
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.ReviewDecision
import com.xlollx.songport.sync.RuleChanges
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchbench.MatchBench
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Matches saved by the matching before revision 5, met by the one of now: the playlists stay as they
 * are, a match that was sure is not asked about again, and the log says what changed for the new ones.
 * On the gold set's songs and the invented cases, both sides in memory.
 */
class SavedMatchesKeptTest {
    private lateinit var env: ContractEnv
    private lateinit var src: MemoryService
    private lateinit var dst: MemoryService
    private var before = false

    @Before fun setUp() {
        before = Features.build
        Features.build = true
        env = ContractEnv()
        src = MemoryService("msrc")
        dst = object : MemoryService("jellyfin") {
            override val searchesTitleOnly: Boolean get() = true
            override val scoresAllOfArtist: Boolean get() = true
            override suspend fun artistSongs(ctx: Env, names: List<String>): List<Track> = catalogue.filter { Matcher.isBy(names, it) }
        }
        Providers.testDoubles = listOf(src, dst)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = before }

    /** What the matching before took of each song's candidates, over the gold set and the cases: the source, its match, whether it was sure. */
    private fun oldMatches(policy: MatchPolicy): List<Triple<Track, Track, Boolean>> =
        (MatchBench.loadGold().filter { it.policy == MatchPolicy() || it.policy == policy }.map { it.source to it.candidates } + MatchCases.cases.map { c -> c.source.copy(id = "${c.id}/s") to c.candidates.mapIndexed { i, t -> t.copy(id = "${c.id}/$i") } })
            .mapNotNull { (s, found) -> RuleChanges.before(s, found, policy)?.let { Triple(s, it.track, it.score >= policy.reviewThreshold) } }

    private fun saved(matches: List<Triple<Track, Track, Boolean>>, revision: Int = 4): SyncJob {
        src.lists["p"] = matches.map { it.first }.toMutableList()
        dst.lists["t"] = matches.map { it.second }.toMutableList()
        dst.catalogue += matches.map { it.second }
        val keys = matches.associate { (s, c) -> FileStore.cacheKey("msrc", s.id, "jellyfin") to c.id }
        env.store.putMatches(keys, auto = true)
        env.store.update { d -> d.copy(autoMatches = keys.mapValues { (_, id) -> "$revision|$id" }) }
        return SyncJob(id = "j", name = "Kept", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jellyfin", "t", "t"), mirrorRemovals = true).also { env.store.upsertJob(it) }
    }

    @Test fun thePlaylistIsTheSameAndWhatWasSureIsNotAsked() = runBlocking {
        val matches = oldMatches(Matcher.SERVER_POLICY)
        assertTrue("${matches.size} saved matches", matches.size > 120)
        val job = saved(matches)
        val there = dst.lists["t"]!!.map { it.id }
        val report = SyncEngine(env).run(job)
        assertEquals("the same songs, in the same order", there, dst.lists["t"]!!.map { it.id })
        assertEquals(0, report.added); assertEquals(0, report.removed); assertEquals(emptyList<Track>(), report.unmatchedTracks)
        for ((s, c) in matches) assertEquals(c.id, env.store.cachedMatch("msrc", s.id, "jellyfin"))
        // Asked: only live takes in place of a studio one, asked about under any revision.
        val sure = matches.filter { it.third }.associate { it.first.id to it.second }
        val live = matches.filter { Matcher.liveInPlaceOf(it.first, it.second) }.map { it.first.id }.toSet()
        val asked = report.reviewTracks.map { it.source.id }.toSet()
        println("MATCH-STEP-1 saved matches: ${matches.size}, of them sure ${sure.size}; asked about now: ${asked.size} (${asked.joinToString()})")
        assertEquals("what was sure stays so, what was not was asked about when it was made", emptySet<String>(), asked - live)
        // Once answered, never again; and the rest is noted under the matching of now.
        SyncEngine(env).confirmMatches(report.id, report.reviewTracks)
        assertEquals(0, SyncEngine(env).run(env.store.job("j")!!).reviewTracks.size)
        assertEquals(there, dst.lists["t"]!!.map { it.id })
    }

    /** How many of the gold set's sure matches the update asks about: none. */
    @Test fun ofTheGoldSetsSureMatchesNoneIsAsked() {
        val asked = MatchBench.loadGold().mapNotNull { e ->
            ArtistAliases.reset(); e.aliases.forEach { ArtistAliases.teach(it) }
            val old = RuleChanges.before(e.source, e.candidates, e.policy)?.takeIf { it.score >= e.policy.reviewThreshold } ?: return@mapNotNull null
            e.id to (!Matcher.liveInPlaceOf(e.source, old.track) && listOf(4, 5).any { Matcher.asksAgain(e.source, old.track, e.policy, it) != null })
        }
        ArtistAliases.reset()
        println("MATCH-STEP-1 gold set: ${asked.size} sure before, asked about now: ${asked.filter { it.second }.map { it.first }}")
        assertEquals(emptyList<String>(), asked.filter { it.second }.map { it.first })
    }

    /** 2.6.0 asked about old matches on every run and every service: the first run after it asks nothing, and every song stays. */
    @Test fun whatTheUpdateTo260AskedAboutIsSettled() = runBlocking {
        val s = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20", "s"); val c = song("Slow Antidote (Take 1)", "Marrowbrook", "Thin Weather", "3:18", "c")
        val job = saved(listOf(Triple(s, c, true)))
        repeat(2) { assertEquals(0, SyncEngine(env).run(env.store.job(job.id)!!).reviewTracks.size) }
        assertEquals(listOf("c"), dst.lists["t"]!!.map { it.id })
        assertEquals(Matcher.REVISION, env.store.autoRevision(FileStore.cacheKey("msrc", "s", "jellyfin")))
    }

    @Test fun whatThePersonChoseIsNeverAsked() = runBlocking {
        val s = song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20", "s"); val c = song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:20", "c")
        val job = saved(listOf(Triple(s, c, true)))
        env.store.update { d -> d.copy(reviewDecisions = mapOf(FileStore.cacheKey("msrc", "s", "jellyfin") to ReviewDecision(DecisionKind.MATCH, "c", 1L))) }
        val r = SyncEngine(env).run(job)
        assertEquals(0, r.reviewTracks.size)
        assertEquals(listOf("c"), dst.lists["t"]!!.map { it.id })
    }

    // ------------------------------------------------------------------ the log

    private fun changes() = env.logs.filter { "matching changed" in it }

    @Test fun theLogSaysWhereTheVerdictChangedAndWhy() = runBlocking {
        src.lists["p"] = mutableListOf(MatchCases.hiddenSource, song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20", "s2"), song("Salt Road", "Ash Of A Crown", "Salinity", "3:30", "s3"))
        dst.lists["t"] = mutableListOf()
        dst.catalogue += listOf(MatchCases.hiddenTrack, song("Salt Road", "Ash Of A Crown", "Salinity", "3:30", "d3"), song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21", "d2"))
        val job = SyncJob(id = "j", name = "New", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jellyfin", "t", "t")).also { env.store.upsertJob(it) }
        val r = SyncEngine(env).run(job)
        assertEquals(setOf("hidden-long", "d3"), dst.lists["t"]!!.map { it.id }.toSet())
        assertEquals(listOf("s2"), r.unmatchedTracks.map { it.id })
        assertEquals(0, r.reviewTracks.size)
        val lines = changes()
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines.toString(), lines.any { "Kestrels" in it && "before not found, now taken as sure (length +2:16 · taken all the same: title, artist and album agree)" in it })
        assertTrue(lines.toString(), lines.any { "before taken as sure, now not found (another version: Revisited)" in it })
    }

    @Test fun theLinesOfARunAreBounded() = runBlocking {
        val n = RuleChanges.MAX_LINES + 7
        saved((1..n).map { i -> Triple(song("Lantern ${'a' + i % 26}${'a' + i / 26}x", "Marrowbrook", "Thin Weather", "3:20", "s$i"), song("Lantern ${'a' + i % 26}${'a' + i / 26}x (Revisited)", "Marrowbrook", "Thin Weather", "3:20", "d$i"), true) })
        // Songs the playlist holds, with no match saved: asked about ([StandingPairs]).
        env.store.update { d -> d.copy(matchCache = emptyMap(), autoMatches = emptyMap()) }
        val r = SyncEngine(env).run(env.store.job("j")!!)
        assertEquals(n, r.reviewTracks.size)
        assertEquals(RuleChanges.MAX_LINES, changes().count { "→" in it })
        assertEquals(1, changes().count { "for 7 more songs, not listed" in it })
    }

    // ------------------------------------------------------------------ the card

    /** The plain song is on the playlist for itself: offered for its edition, it says so and is not the likeliest. */
    @Test fun aResultThePlaylistHoldsForAnotherSongSaysSo() = runBlocking {
        val plain = song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:41", "s1"); val there = song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:41", "d1")
        val edition = song("Nightjar: Synthwave Edition", listOf("Hollow Meridian", "Vax Corliss"), "Nightjar: Synthwave Edition", "3:41", "s2")
        dst.catalogue += there
        src.lists["p"] = mutableListOf(plain, edition)
        dst.lists["t"] = mutableListOf()
        val job = SyncJob(id = "j", name = "Held", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jellyfin", "t", "t")).also { env.store.upsertJob(it) }
        val engine = SyncEngine(env)
        val r = engine.run(job)
        assertEquals(listOf("d1"), dst.lists["t"]!!.map { it.id })
        val review = r.reviewTracks.single()
        assertEquals("s2", review.source.id)
        val why = MatchExplain.ofReview(env.store.data, job, review, engine.matchPolicy(job))
        assertTrue(why.toString(), MatchExplain.Note(Reason.PLAIN_SONG, "Synthwave Edition") in why)
        val hit = engine.searchOnTarget(job, "Hollow Meridian - Nightjar", edition).hits.first { it.track.id == "d1" }
        assertEquals(Reason.HELD, hit.why!!.label.first().reason)
        assertEquals(false, hit.why!!.likely)
        // For the song it is the match of, nothing of the kind is said.
        val own = engine.searchOnTarget(job, "Hollow Meridian - Nightjar", plain).hits.first { it.track.id == "d1" }
        assertTrue(own.why!!.likely); assertEquals(emptyList<MatchExplain.Note>(), own.why!!.label)
    }

    /** The search by hand and the run agree: a forgiven length is a match in the card too. */
    @Test fun theCardScoresAsTheRunDoes() = runBlocking {
        dst.lists["t"] = mutableListOf(); src.lists["p"] = mutableListOf(MatchCases.hiddenSource)
        dst.catalogue += listOf(MatchCases.hiddenTrack, song("Brine", "Ash Of A Crown", "Salinity", "2:58", "b"))
        val job = SyncJob(id = "j", name = "Agree", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jellyfin", "t", "t")).also { env.store.upsertJob(it) }
        val found = SyncEngine(env).searchOnTarget(job, "Ash Of A Crown - Kestrels", MatchCases.hiddenSource)
        assertEquals("hidden-long", found.hits.first().track.id)
        assertEquals(Matcher.REVIEW_THRESHOLD, found.hits.first().score, 1e-9)
        assertTrue(MatchExplain.explained(found, MatchCases.hiddenSource, Matcher.SERVER_POLICY).first().matched)
    }
}
