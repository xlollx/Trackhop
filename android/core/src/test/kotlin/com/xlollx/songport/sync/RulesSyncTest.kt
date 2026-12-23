package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A playlist by rules as the source of an ordinary sync, and everything that keeps it from emptying the target. */
class RulesSyncTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Counting
    private lateinit var two: MemoryService
    private lateinit var dst: Counting
    private lateinit var engine: SyncEngine

    open class Counting(id: String) : MemoryService(id) {
        var searches = 0
        var lost = 0
        override fun leftOut(playlistId: String) = lost
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; return super.search(ctx, track) }
    }

    private fun t(n: Int, prefix: String = "o", year: Int = 1995) = Track(id = "$prefix$n", title = "Song number $n", artists = listOf("Band $n"), album = "Album", durationMs = 200_000L + n * 5_000, year = year)

    @Before fun setUp() {
        env = ContractEnv()
        one = Counting("one"); two = MemoryService("two"); dst = Counting("dst")
        Providers.testDoubles = listOf(one, two, dst)
        FileStore.install(env.store)
        engine = SyncEngine(env)
        (1..60).forEach { dst.catalogue += t(it, "d") }
        one.lists["p"] = (1..20).map { t(it) }.toMutableList()
        dst.lists["t"] = mutableListOf()
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun save(change: (RuleList) -> RuleList = { it }): RuleList =
        RulesProvider.save(env, change(RuleList(id = "r", name = "By rules", from = listOf(RuleInput("one", "p", "First")))))

    private fun job(mirror: Boolean = true, follows: Boolean = false, target: PlaylistRef = PlaylistRef("dst", "t", "t")) =
        SyncJob(id = "j", name = "J", source = PlaylistRef(RulesProvider.SERVICE, "r", "By rules"), target = target, mirrorRemovals = mirror, followsChanges = follows)
            .also { env.store.upsertJob(it) }

    private fun target() = dst.lists["t"]!!.map { it.id }

    @Test fun theTargetFollowsTheRulesAndTheLists() = runBlocking {
        two.lists["q"] = mutableListOf(t(3, "w"), t(30, "w"))
        save { it.copy(from = it.from + RuleInput("two", "q", "Second"), minus = listOf(RuleInput("one", "heard", "Heard")), yearFrom = 1990, yearTo = 1999) }
        one.lists["heard"] = mutableListOf(t(1))
        one.lists["p"]!![4] = t(5, year = 1970)
        val j = job()
        assertNull(engine.run(j).error)
        assertEquals((listOf(2, 3, 4) + (6..20) + 30).map { "d$it" }, target())
        one.lists["heard"]!! += t(2)
        one.lists["p"]!! += t(40)
        val r = engine.run(env.store.job("j")!!)
        assertEquals(1 to 1, r.added to r.removed)
        assertFalse("d2" in target())
        assertTrue("d40" in target())
    }

    @Test fun songsOfTheTargetsOwnServiceAreNotSearched() = runBlocking {
        dst.lists["mine"] = mutableListOf(t(7, "d"))
        env.store.putMatches(mapOf(FileStore.cacheKey("one", "o1", "dst") to "d50"))
        one.lists["p"] = mutableListOf(t(1), t(2))
        save { it.copy(from = listOf(RuleInput("dst", "mine"), RuleInput("one", "p"))) }
        engine.run(job())
        assertEquals("a match another sync made is used", setOf("d7", "d50", "d2"), target().toSet())
        assertEquals("only the song nobody knew", 1, dst.searches)
    }

    /** One number, two songs: Deezer's 7 is not TIDAL's 7. */
    @Test fun twoServicesMayGiveOneNumberToTwoSongs() = runBlocking {
        one.lists["p"] = mutableListOf(t(1).copy(id = "7")); two.lists["q"] = mutableListOf(t(2).copy(id = "7"))
        save { it.copy(from = it.from + RuleInput("two", "q")) }
        engine.run(job())
        assertEquals(listOf("d1", "d2"), target())
    }

    // ------------------------------------------------------------------ nothing empties the target

    private fun filled(songs: Int = 20) = runBlocking {
        one.lists["p"] = (1..songs).map { t(it) }.toMutableList()
        save(); assertNull(engine.run(job()).error); assertEquals(songs, target().size)
    }

    @Test fun aRuleThatGivesNothingRemovesNothing() = runBlocking {
        filled()
        save { it.copy(yearFrom = 2050) }
        for (unattended in listOf(true, false)) {
            val r = engine.run(env.store.job("j")!!, unattended = unattended)
            assertEquals(0, r.removed)
            assertEquals(20, target().size)
        }
        assertTrue(engine.run(env.store.job("j")!!.copy(followsChanges = true)).notes.contains("error_source_empty"))
        assertEquals(20, target().size)
    }

    @Test fun aMuchShorterListWaitsForTheUser() = runBlocking {
        filled()
        save { it.copy(limit = 3) }
        for (follows in listOf(false, true)) {
            val r = engine.run(env.store.job("j")!!.copy(followsChanges = follows), unattended = true)
            assertEquals("follows changes: $follows", 0 to 17, r.removed to r.heldBack)
            assertEquals(20, target().size)
        }
        val plan = engine.plan(env.store.job("j")!!, createTarget = false, interactive = true)
        assertTrue(plan.removalsNeedConfirmation)
        env.store.confirmRemovals("j", plan.toRemove.map { it.id })
        assertEquals(17, engine.run(env.store.job("j")!!).removed)
        assertEquals(3, target().size)
    }

    @Test fun aSmallTargetIsAskedAboutToo() = runBlocking {
        filled(8)
        save { it.copy(limit = 2) }
        assertEquals(0 to 6, engine.run(env.store.job("j")!!).let { it.removed to it.heldBack })
        assertEquals(8, target().size)
        // A song or two that go are what a mirror is for.
        save { it.copy(limit = 6) }
        assertEquals(2, engine.run(env.store.job("j")!!).removed)
    }

    /** Songs that change places with others go through where the user said the source renews itself. */
    @Test fun aListThatRenewsItselfGoesThrough() = runBlocking {
        filled()
        one.lists["p"] = (21..40).map { t(it) }.toMutableList()
        val r = engine.run(env.store.job("j")!!.copy(followsChanges = true))
        assertEquals(20 to 20, r.added to r.removed)
    }

    @Test fun aListThatCannotBeReadStopsTheRun() = runBlocking {
        filled()
        two.lists["q"] = mutableListOf(t(50, "w"))
        save { it.copy(from = it.from + RuleInput("two", "q", "Second")) }
        two.failure = ProviderException("two is down")
        assertTrue(engine.run(env.store.job("j")!!).error!!.contains("Second: two is down"))
        two.failure = null
        two.lists.remove("q")
        assertTrue(engine.run(env.store.job("j")!!).error!!.startsWith("error_source_gone(Second"))
        save { it.copy(from = it.from + RuleInput("nowhere", "q", "Third")) }
        assertTrue(engine.run(env.store.job("j")!!).error!!.startsWith("rules_error_no_service(Third"))
        assertEquals(20, target().size)
    }

    @Test fun aListReadShortRemovesNothingAndTakenAwayStopsTheRun() = runBlocking {
        filled()
        one.lists["p"]!!.removeAt(0)
        one.lost = 4
        assertEquals(0 to 1, engine.run(env.store.job("j")!!).let { it.removed to it.heldBack })
        save { it.copy(from = listOf(RuleInput("two", "q")), minus = listOf(RuleInput("one", "p", "Heard"))) }
        two.lists["q"] = (1..25).map { t(it, "w") }.toMutableList()
        assertTrue(engine.run(env.store.job("j")!!).error!!.startsWith("error_listed_short(Heard"))
        assertEquals(20, target().size)
    }

    /** A list taken away that reads empty from one run to the next would let in all it kept out. */
    @Test fun aListTakenAwayThatReadsEmptyIsNotBelievedAtOnce() = runBlocking {
        one.lists["heard"] = (1..15).map { t(it) }.toMutableList()
        save { it.copy(minus = listOf(RuleInput("one", "heard", "Heard"))) }
        assertNull(engine.run(job()).error)
        one.lists["heard"]!!.clear()
        assertTrue(engine.run(env.store.job("j")!!).error!!.startsWith("error_listed_short(Heard"))
        assertEquals(5, target().size)
        // A day later it is what the user did.
        val later = System.currentTimeMillis() + PlaylistHistory.EMPTY_BELIEVED_MS + 1000
        assertEquals(20, RulesProvider.evaluate(env, RulesProvider.list(env, "r")!!, later).result.tracks.size)
    }

    // ------------------------------------------------------------------ what could not be judged

    @Test fun aSongThatLosesItsYearIsNamedAndStays() = runBlocking {
        save { it.copy(yearFrom = 1990, yearTo = 1999) }
        val j = job()
        engine.run(j)
        assertEquals(20, target().size)
        one.lists["p"]!![0] = t(1, year = 0)
        one.lists["p"]!![1] = t(2, year = 1970)
        one.lists["p"]!! += t(41, year = 0)
        val r = engine.run(env.store.job("j")!!)
        assertEquals("only the song that is surely out", listOf("d2"), r.removedTracks.map { it.id })
        assertEquals("nor added in silence", 0, r.added)
        assertTrue(r.notes.toString(), r.notes.any { it.startsWith("rules_note_unjudged(2,rules_missing_year(2),${t(1)}; ${t(41)})") })
        assertTrue(r.notes.toString(), "rules_note_kept(1,dst)" in r.notes)
        save { it.copy(yearFrom = 1990, yearTo = 1999, keepUnjudged = true) }
        val kept = engine.run(env.store.job("j")!!)
        assertEquals(1, kept.added)
        assertTrue(kept.notes.any { it.startsWith("rules_note_unjudged_kept(2,") })
    }

    @Test fun aServiceWithNoDatesIsReadFromTheHistory() = runBlocking {
        val day = 24 * 60 * 60_000L
        val now = System.currentTimeMillis()
        PlaylistHistory.record(env, one, "p", "First", (1..18).map { t(it) }, now - 60 * day)
        PlaylistHistory.record(env, one, "p", "First", (1..19).map { t(it) }, now - 40 * day)
        val rules = save { it.copy(addedDays = 30) }
        // 1 to 19 were there before; 20 is first seen now.
        val out = RulesProvider.evaluate(env, rules, now).result
        assertEquals(listOf("one|o20"), out.tracks.map { it.id })
        assertTrue(out.unjudged.isEmpty())
        // With nothing to go by, it says so.
        PlaylistHistory.clear(env)
        assertEquals(20, RulesProvider.evaluate(env, rules, now).result.unjudged.size)
    }

    // ------------------------------------------------------------------ lists of lists, loops, keeping them

    @Test fun rulesOverRulesAndNoCircles() = runBlocking {
        save { it.copy(limit = 5) }
        val outer = RulesProvider.save(env, RuleList(id = "o", name = "Outer", from = listOf(RuleInput("rules", "r")), order = RuleList.Order.TITLE))
        assertEquals(5, RulesProvider.evaluate(env, outer).result.tracks.size)
        assertEquals(listOf(PlaylistRef("one", "p", "First")), RulesProvider.readsFrom(env, "o"))
        fun failure(block: () -> Unit) = runCatching(block).exceptionOrNull()?.message
        assertEquals("rules_error_loop", failure { save { it.copy(from = it.from + RuleInput("rules", "o")) } })
        assertEquals("rules_error_loop", failure { save { it.copy(from = listOf(RuleInput("rules", "r"))) } })
        job()
        assertEquals("rules_error_used(J, Outer)", failure { RulesProvider.delete(env, "r") })
        assertTrue(RulesProvider.delete(env, "o"))
        assertFalse(RulesProvider.delete(env, "o"))
        assertEquals(listOf("r"), RulesProvider.lists(env).map { it.id })
    }

    @Test fun aPlaylistItReadsIsNeverItsTarget() = runBlocking {
        dst.lists["t"] = mutableListOf(t(1, "d"))
        save { it.copy(from = it.from + RuleInput("dst", "t")) }
        assertTrue(engine.run(job()).error!!.startsWith("rules_error_target_inside"))
        assertEquals(1, target().size)
    }

    @Test fun aNewTargetTakesTheListsName() = runBlocking {
        save()
        val r = engine.run(job(target = PlaylistRef("dst", null, "")))
        assertNull(r.error)
        assertEquals(20, dst.lists["By rules"]!!.size)
    }

    @Test fun aListGoneIsSaidAndTheTargetStays() = runBlocking {
        filled()
        env.store.updateSettings { it.copy(ruleLists = emptyList()) }
        assertEquals("rules_error_gone", engine.run(env.store.job("j")!!).error)
        assertEquals(20, target().size)
    }

    @Test fun unchangedListsAndRulesAreNotReadAgain() = runBlocking {
        one.versions["p"] = "v1"
        save()
        val v = RulesProvider.playlistVersion(env, "r")
        assertEquals(v, RulesProvider.playlistVersion(env, "r"))
        one.versions["p"] = "v2"
        val w = RulesProvider.playlistVersion(env, "r")
        assertTrue(v != w)
        save { it.copy(limit = 3) }
        assertTrue(w != RulesProvider.playlistVersion(env, "r"))
        one.versions.clear()
        assertNull(RulesProvider.playlistVersion(env, "r"))
    }

    @Test fun likedSongsTheServiceCountsAndDoesNotGiveHoldTheRemovals() = runBlocking {
        val likes = object : MemoryService("likes") {
            override suspend fun likedCount(ctx: Env) = com.xlollx.songport.providers.LikedCount(100)
        }
        likes.lists["__liked__"] = (1..20).map { t(it) }.toMutableList()
        Providers.testDoubles = listOf(likes, dst)
        val out = RulesProvider.evaluate(env, RuleList("x", "X", from = listOf(RuleInput("likes", "__liked__"))))
        assertEquals(80, out.short)
    }

    @Test fun aConfigurationFileCarriesThemAndKeepsTheOnesHere() {
        save()
        val text = com.xlollx.songport.data.ConfigBackup.export(env, "test")
        val other = ContractEnv()
        RulesProvider.save(other, RuleList("mine", "Mine", from = listOf(RuleInput("one", "p"))))
        com.xlollx.songport.data.ConfigBackup.import(other, com.xlollx.songport.data.ConfigBackup.read(text))
        assertEquals(setOf("r", "mine"), RulesProvider.lists(other).map { it.id }.toSet())
    }
}
