package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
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

/** Playlists that are new every week, merged into one that is made again by itself. */
class KeptMergeTest {
    private lateinit var env: ContractEnv
    private lateinit var svc: Service
    private lateinit var engine: SyncEngine

    private class Service : MemoryService("svc") {
        var searches = 0
        var removes = true
        override val canRemoveTracks: Boolean get() = removes
        override val canReorder: Boolean get() = true
        override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; return super.search(ctx, track) }
    }

    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"), album = "Album", durationMs = 200_000L + n * 5_000)
    private fun songs(r: IntRange) = r.map { t(it) }.toMutableList()

    @Before fun setUp() {
        env = ContractEnv()
        svc = Service()
        Providers.testDoubles = listOf(svc)
        shrinkRereadMs = 0
        FileStore.install(env.store)
        engine = SyncEngine(env)
        svc.lists["radar"] = songs(1..30); svc.names["radar"] = "New this week"
        svc.lists["found"] = songs(25..60); svc.names["found"] = "Found for me"
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun make(name: String = "All in one", keepAll: Boolean = false, from: List<String> = listOf("radar", "found")): SyncJob =
        KeptMerge.make(env, svc, name, from.map { Playlist(it, svc.names[it] ?: it) }, keepAll) { Timing.apply(it, KeptMerge.EVERY, "07:30", emptyList()) }

    private fun run(): com.xlollx.songport.model.SyncReport = runBlocking { engine.run(env.store.data.jobs.single(), unattended = true) }
    private fun target(): List<Int> = svc.lists.getValue(env.store.data.jobs.single().target.playlistId!!).map { it.id.drop(1).toInt() }

    @Test fun oneStepMakesTheRulesAndTheSyncAndTheFirstRunThePlaylist() {
        val job = make()
        val rules = env.store.data.settings.ruleLists.single()
        assertEquals(listOf("radar" to "New this week", "found" to "Found for me"), rules.from.map { it.playlistId to it.name })
        assertEquals(listOf(rules.id, "All in one"), listOf(job.source.playlistId, rules.name))
        assertEquals("daily at 07:30", Timing.describe(env.store.data.jobs.single()))
        val r = run()
        assertNull(r.error)
        assertEquals("one list after the other, each song once", (1..60).toList(), target())
        assertEquals("All in one", env.store.data.jobs.single().target.playlistName)
        assertEquals("the songs are the service's own", 0, svc.searches)
        assertEquals("the same songs as the preview", target(), KeptMerge.songs(listOf(svc.lists["radar"]!!, svc.lists["found"]!!)).map { it.id.drop(1).toInt() })
    }

    /** "Several playlists in one" (the ready-made rules) and Merge's "Keep it up to date" are two ways into the same playlist by rules. */
    @Test fun theReadyMadeOneFillsInTheSameRules() {
        val merged = make().let { RulesProvider.list(env, it.source.playlistId!!)!! }
        val made = runBlocking { RuleRecipes.rules(env, RuleRecipes.Recipe(RuleRecipes.Kind.TOGETHER), merged.from, "other") }
        assertEquals(merged.copy(id = "", name = ""), made.copy(id = "", name = ""))
    }

    /** Every song of last week leaves and nobody is asked: that is what these playlists do. */
    @Test fun theNextWeekItHoldsThatWeeksSongs() {
        make(); run()
        svc.lists["radar"] = songs(101..130); svc.lists["found"] = songs(131..160)
        val r = run()
        assertNull(r.error)
        assertEquals((101..160).toList(), target())
        assertEquals(60 to 60, r.added to r.removed)
        // Only one of the two is new yet.
        svc.lists["radar"] = songs(201..230)
        run()
        assertEquals("in the order of the lists", (201..230) + (131..160), target())
    }

    @Test fun keepingEverySongItOnlyGrows() {
        val job = make(keepAll = true)
        assertTrue(job.archive); assertFalse(job.mirrorRemovals)
        run()
        svc.lists["radar"] = songs(101..130)
        assertEquals(0, run().removed)
        assertEquals((1..60) + (101..130), target())
    }

    /** A week in which one of them does not answer, or comes empty: last week's songs stay. */
    @Test fun aListThatIsNotReadTakesNothingAway() {
        make(); run()
        svc.lists["radar"] = mutableListOf()
        assertEquals("rules_error_short(New this week,0,30)", run().error)
        svc.failure = ProviderException("svc is down")
        assertTrue(run().error!!.contains("svc is down"))
        assertEquals((1..60).toList(), target())
    }

    @Test fun whatCannotBeMadeLeavesNothingBehind() {
        fun why(block: () -> Unit) = runCatching(block).exceptionOrNull()?.message
        assertEquals("merge_keep_two", why { make(from = listOf("radar")) })
        assertEquals("merge_keep_two", why { make(from = listOf("radar", "radar")) })
        assertEquals("rules_error_name", why { make(name = "  ") })
        assertEquals("rules_error_too_many", why { make(from = (1..21).map { "l$it" }) })
        assertEquals("bad time", why { KeptMerge.make(env, svc, "x", listOf(Playlist("radar", ""), Playlist("found", "")), false) { throw IllegalArgumentException("bad time") } })
        svc.removes = false
        assertEquals("merge_keep_no_removals(svc)", why { make() })
        assertEquals(0 to 0, env.store.data.jobs.size to env.store.data.settings.ruleLists.size)
        assertNull("there it can only grow", why { make(keepAll = true) })
    }

    @Test fun theSentenceSaysWhatWasMadeAndWhereToChangeIt() {
        assertEquals("merge_keep_done(All in one,2,every day,rules_label)", KeptMerge.said(env, make(), "every day"))
    }

    /** One step: the likes of every service in a new playlist, the latest on top, each new one in its place; one taken back leaves it. */
    @Test fun allLikesInAPlaylistByDate() {
        class Liker(id: String, override val canReorder: Boolean = true) : MemoryService(id) {
            override val requiresAuth = true
            override val supportsLikedSongs = true
            override fun likeDates(ctx: Env, playlistId: String, tracks: List<Track>) = com.xlollx.songport.providers.MusicProvider.datesOf(playlistId, tracks)
            override suspend fun reorderTracks(ctx: Env, playlistId: String, current: List<Track>, ordered: List<Track>) { lists[playlistId] = ordered.toMutableList() }
        }
        val liked = com.xlollx.songport.providers.MusicProvider.LIKED_ID
        fun on(id: String, n: Int, day: Int) = t(n).copy(id = "$id$n", addedAt = 1_767_000_000_000 + day * 86_400_000L)
        for (moves in listOf(true, false)) {
            env.store.update { d -> d.copy(jobs = emptyList()) }
            val a = Liker("lka", moves); val b = Liker("lkb")
            connected(env, a, b)
            a.catalogue += (1..9).map { on("a", it, 0).copy(addedAt = 0) }
            a.lists[liked] = mutableListOf(on("a", 3, 3), on("a", 1, 1))
            b.lists[liked] = mutableListOf(on("b", 4, 4), on("b", 2, 2))
            val job = KeptMerge.likesByDate(env, a, "") { Timing.apply(it, KeptMerge.EVERY, "07:30", emptyList()) }
            assertEquals("recipe_all_likes_name", job.name)
            fun now(): List<Int> {
                assertNull(runBlocking { engine.run(env.store.job(job.id)!!, unattended = true) }.error)
                return a.lists.getValue(env.store.job(job.id)!!.target.playlistId!!).map { it.id.drop(1).toInt() }.let { if (moves) it else it.reversed() }
            }
            assertEquals("moves=$moves", listOf(4, 3, 2, 1), now())
            b.lists[liked]!!.add(0, on("b", 5, 5))
            b.lists[liked]!!.removeAll { it.id == "b2" }
            assertEquals("moves=$moves", listOf(5, 4, 3, 1), now())
            // Its likes themselves are only read.
            assertEquals(listOf("a3", "a1"), a.lists[liked]!!.map { it.id })
        }
    }
}
