package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RulesProvider
import com.xlollx.songport.sync.RuleRecipes.Kind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The ready-made playlists by rules: which are offered with what is connected, and the rules each one fills in. */
class RuleRecipesTest {
    private lateinit var env: ContractEnv

    class Service(id: String, override val supportsLikedSongs: Boolean = true) : MemoryService(id) {
        override val requiresAuth = true
    }

    @Before fun setUp() { env = ContractEnv(); FileStore.install(env.store); shrinkRereadMs = 0 }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun t(n: Int, artist: String = "Band $n", explicit: Boolean? = null, addedAt: Long = 0) = Track(id = "s$n", title = "Song $n", artists = listOf(artist), explicit = explicit, addedAt = addedAt)
    private fun kinds(only: String? = null) = RuleRecipes.offered(env, only).map { it.kind }
    private fun recipe(k: Kind) = RuleRecipes.offered(env).first { it.kind == k }

    @Test fun whereDiscoverWeeklyCanBeReadItComesFirst() {
        connected(env, Service("spotify_bridge"))
        assertEquals(listOf(Kind.WEEKLY_NEW, Kind.TOGETHER, Kind.LAST_DAYS, Kind.ALL_LIKES, Kind.NOT_ARTISTS, Kind.CLEAN), kinds())
        assertNull(RuleRecipes.offered(env).first().problem)
    }

    /** Spotify's own rule for its official connection: said on the card, last, before anything is chosen. */
    @Test fun whereItCannotItIsLastAndSaysWhy() = runBlocking {
        val sp = Service("spotify"); connected(env, sp)
        assertEquals(listOf(Kind.TOGETHER, Kind.LAST_DAYS, Kind.ALL_LIKES, Kind.NOT_ARTISTS, Kind.CLEAN, Kind.WEEKLY_NEW), kinds())
        val r = RuleRecipes.offered(env).last()
        assertEquals("spotify_own_playlists_note", r.problem)
        assertEquals("the line of the card is the reason", r.problem, RuleRecipes.line(env, r))
        assertTrue(runCatching { RuleRecipes.rules(env, r, emptyList(), "x") }.isFailure)
        // The route that can read it is connected too: that one is offered, and no word of the other.
        connected(env, sp, Service("spotify_bridge"))
        assertEquals(listOf<String?>("spotify_bridge"), RuleRecipes.offered(env).filter { it.kind == Kind.WEEKLY_NEW }.map { it.provider })
    }

    @Test fun aServiceWithoutOneOrWithoutLikedSongsHasNoCardForIt() {
        connected(env, Service("deezer", supportsLikedSongs = false))
        assertEquals(listOf(Kind.TOGETHER, Kind.NOT_ARTISTS, Kind.CLEAN), kinds())
        assertEquals(emptyList<Kind>(), kinds("tidal"))
        connected(env)
        assertEquals(emptyList<Kind>(), kinds())
    }

    @Test fun discoverWeeklyLessWhatTheUserHas() = runBlocking {
        val sp = Service("spotify_bridge"); connected(env, sp)
        sp.lists[MusicProvider.LIKED_ID] = mutableListOf(t(1)); sp.lists["mine"] = mutableListOf(t(2))
        val r = recipe(Kind.WEEKLY_NEW)
        assertEquals("recipe_weekly_missing(Discover Weekly,${sp.label(env)})", runCatching { RuleRecipes.rules(env, r, emptyList(), "x") }.exceptionOrNull()?.message)
        sp.lists["37i9dQZEVXcQ"] = (1..5).map { t(it) }.toMutableList(); sp.names["37i9dQZEVXcQ"] = "Découvertes de la semaine"
        assertEquals(listOf(MusicProvider.LIKED_ID), RuleRecipes.suggested(env, r).map { it.playlistId })
        val l = RuleRecipes.rules(env, r, RuleRecipes.suggested(env, r) + RuleInput(sp.id, "mine", "Mine"), "x")
        assertEquals(listOf("s3", "s4", "s5"), RulesProvider.evaluate(env, RulesProvider.save(env, l)).result.tracks.map { it.id.substringAfter('|') })
        assertTrue("most of it goes every week", RuleRecipes.renews(l))
    }

    @Test fun theOthersFillInWhatTheySay() = runBlocking {
        val sp = Service("deezer"); connected(env, sp)
        val now = System.currentTimeMillis(); val day = 24 * 60 * 60_000L
        sp.lists["a"] = mutableListOf(t(1, explicit = true), t(2, explicit = false)); sp.lists["b"] = mutableListOf(t(2, explicit = false), t(3, "Nope", explicit = false))
        sp.lists[MusicProvider.LIKED_ID] = mutableListOf(t(7, addedAt = now - 100 * day), t(8, addedAt = now - 50 * day), t(9, addedAt = now - 2 * day))
        env.store.updateSettings { it.copy(blocklist = listOf(Blocklist.Entry("Nope"), Blocklist.Entry("Some", "Song"))) }
        val a = RuleInput(sp.id, "a", "A"); val b = RuleInput(sp.id, "b", "B")
        suspend fun songs(k: Kind, vararg chosen: RuleInput) = RulesProvider.evaluate(env, RuleRecipes.rules(env, recipe(k), chosen.toList(), "x").also { assertNull(it.problem()); assertFalse(RuleRecipes.renews(it)) }).result.tracks.map { it.id.substringAfter('|') }
        assertEquals(listOf("s1", "s2", "s3"), songs(Kind.TOGETHER, a, b))
        assertEquals("newest first", listOf("s9", "s8"), songs(Kind.LAST_DAYS))
        assertEquals("the blocked artist is filled in", listOf("s2"), songs(Kind.NOT_ARTISTS, b))
        assertEquals(listOf("s2"), songs(Kind.CLEAN, a))
        assertEquals("one is not several", "recipe_ask_many", runCatching { RuleRecipes.rules(env, recipe(Kind.TOGETHER), listOf(a, a), "x") }.exceptionOrNull()?.message)
    }

    @Test fun withNobodyBlockedTheRulesAreStillToBeWritten() = runBlocking {
        val sp = Service("deezer"); connected(env, sp); sp.lists["p"] = mutableListOf(t(1))
        val one = listOf(RuleInput(sp.id, "p", "P"))
        assertTrue(RuleRecipes.unwritten(RuleRecipes.rules(env, recipe(Kind.NOT_ARTISTS), one, "x")))
        assertFalse(RuleRecipes.unwritten(RuleRecipes.rules(env, recipe(Kind.CLEAN), one, "x")))
        assertFalse(RuleRecipes.unwritten(RuleRecipes.rules(env, recipe(Kind.TOGETHER), one + RuleInput(sp.id, "q", "Q"), "x")))
    }

    /** Every service's likes in one, by the day of the like: a copy a sync made later does not move the song. */
    @Test fun allLikesByTheDayTheyWereLiked() = runBlocking {
        class Dated(id: String) : Service2(id) { override fun likeDates(ctx: com.xlollx.songport.platform.Env, playlistId: String, tracks: List<Track>) = MusicProvider.datesOf(playlistId, tracks) }
        val a = Dated("tidal"); val b = Dated("deezer"); val files = Service2("jellyfin")
        connected(env, a, b, files)
        val day = 1_767_000_000_000
        a.lists[MusicProvider.LIKED_ID] = mutableListOf(t(2, addedAt = day + 5), t(3, addedAt = day + 3), t(1, addedAt = day + 1))
        b.lists[MusicProvider.LIKED_ID] = mutableListOf(t(2, addedAt = day + 2), t(4, addedAt = day + 4))
        // A media server's day is that of the file, not of the like: no day here.
        files.lists[MusicProvider.LIKED_ID] = mutableListOf(t(5, addedAt = day + 9))
        val r = recipe(Kind.ALL_LIKES)
        assertTrue("nothing to choose", r.ready)
        val l = RuleRecipes.rules(env, r, emptyList(), "x")
        assertEquals(listOf("tidal", "deezer", "jellyfin"), l.from.map { it.provider })
        assertEquals(listOf(4, 3, 2, 1, 5), RulesProvider.evaluate(env, l).result.tracks.map { it.title.removePrefix("Song ").toInt() })
        assertEquals(listOf(5, 1, 2, 3, 4), RulesProvider.evaluate(env, l.copy(order = RuleList.Order.ADDED_OLD)).result.tracks.map { it.title.removePrefix("Song ").toInt() })
    }

    open class Service2(id: String) : MemoryService(id) { override val requiresAuth = true; override val supportsLikedSongs = true }
}
