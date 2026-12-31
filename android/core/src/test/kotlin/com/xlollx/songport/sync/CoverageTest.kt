package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.DailyLimit
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** "How much of my music is there?" ([Coverage]) on two invented services: what is counted, what is asked, and going on after a stop. */
class CoverageTest {
    private class Service(override val serviceId: String) : MusicProvider {
        val lists = LinkedHashMap<String, List<Track>>()
        val catalogue = ArrayList<Track>()
        val searched = ArrayList<String>()
        var writes = 0
        var broken: Set<String> = emptySet()
        var onSearch: (Track) -> Unit = {}
        override val displayName = serviceId.replaceFirstChar { it.uppercase() }
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val searchParallelism get() = 1
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = lists.map { (id, t) -> Playlist(id, "List $id", t.size) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> {
            if (playlistId in broken) throw ProviderException("$displayName: 500")
            return lists.getValue(playlistId)
        }
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            onSearch(track)
            synchronized(searched) { searched += track.title }
            return catalogue.filter { Matcher.normalizeTitle(it.title) == Matcher.normalizeTitle(track.title) }
        }
        override suspend fun createPlaylist(ctx: Env, name: String, description: String): Playlist { writes++; return Playlist(name, name, 0) }
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) { writes++ }
    }

    private lateinit var env: ContractEnv
    private val from = Service("deezer")
    private val to = Service("tidal")
    private val words = listOf("Amber", "Bridge", "Cobalt", "Desert", "Ember", "Falcon", "Glacier", "Harbor")
    private fun song(p: String, i: Int) = Track("$p$i", "${words[i]} Song", listOf("Artist ${words[i]}"), "${words[i]} Album", 150_000L + i * 11_000)

    @Before fun setUp() {
        env = ContractEnv()
        env.store.updateSettings { it.copy(isrcLookup = false) }
        from.lists["A"] = listOf(0, 1, 2, 3).map { song("d", it) }
        from.lists["B"] = listOf(2, 3, 4, 5).map { song("d", it) }
        // 0, 1 and 4 are there; 2 only as another version; 3 and 5 are not.
        to.catalogue += listOf(0, 1, 4).map { song("t", it) }
        to.catalogue += song("t", 2).copy(id = "t2live", title = "Cobalt Song", durationMs = 171_000, album = "Other", artists = listOf("Artist Cobalt", "Somebody Else"))
        Providers.testDoubles = listOf(from, to)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun look(anew: Boolean = false, playlist: String? = null, onStep: (Coverage.Step) -> Unit = {}) = runBlocking { Coverage.look(env, from, to, playlist, anew, onStep) }
    private fun Coverage.Look.missingIds() = missing.mapTo(sortedSetOf()) { it.id }

    @Test fun everySongIsCountedOnceAndNothingIsWritten() {
        val steps = ArrayList<Coverage.Step>()
        val l = look { steps += it }
        assertEquals(6, l.songs)
        assertEquals(setOf("d3", "d5"), l.missingIds())
        assertEquals(6, l.found.size + l.doubts.size + l.missing.size)
        assertTrue(l.found.containsAll(listOf("d0", "d1", "d4")))
        assertTrue(l.ended > 0); assertEquals(2, l.parts.size)
        assertEquals(l.found.size * 100 / 6, l.percent)
        assertEquals(0, from.writes + to.writes)
        assertTrue(steps.any { it.name == "List B" && it.lists == 1 && it.allLists == 2 })
        assertEquals("the playlists that would lose songs", setOf("List A", "List B"), l.byPlaylist().map { it.first }.toSet())
        assertEquals(l, Coverage.last(env, "deezer", "tidal"))
        // What was sure is kept for a sync, and a second look asks nothing about it.
        assertEquals("t0", env.store.cachedMatch("deezer", "d0", "tidal"))
        to.searched.clear()
        val again = look(anew = true)
        assertEquals(l.found, again.found); assertEquals(l.missingIds(), again.missingIds())
        assertTrue("only what is in doubt is searched again: ${to.searched}", to.searched.all { it.startsWith("Cobalt") })
    }

    @Test fun whatThePersonSaidIsNotThereIsMissing() {
        env.store.putIgnored("deezer", "d0", "tidal")
        val l = look()
        assertTrue("d0" in l.missingIds()); assertTrue(to.searched.none { it.startsWith("Amber") })
    }

    @Test fun stoppedHalfWayItGoesOnWhereItWas() {
        try {
            look { if (it.name == "List B") throw CancellationException("stop") }
            fail("not stopped")
        } catch (_: CancellationException) {}
        val half = Coverage.last(env, "deezer", "tidal")!!
        assertEquals(0L, half.ended); assertEquals(listOf("A"), half.parts.map { it.id }); assertEquals(4, half.songs)
        to.searched.clear()
        val l = look()
        assertTrue(l.ended > 0); assertEquals(6, l.songs); assertEquals(half.at, l.at)
        assertTrue("the first playlist is not looked for again: ${to.searched}", to.searched.none { it.startsWith("Amber") || it.startsWith("Cobalt") })
    }

    @Test fun aLimitOfTheDayStopsItAndIsSaid() {
        val renews = System.currentTimeMillis() + 3_600_000
        to.onSearch = { if (it.title.startsWith("Ember")) throw ProviderException("Tidal: enough for today", DailyLimit("tomorrow", renews), 403) }
        val l = look()
        assertEquals(0L, l.ended); assertTrue(l.stopped.isNotEmpty())
        assertEquals("what was found stays", 4, l.songs)
        to.onSearch = {}
        assertEquals(6, look().songs)
    }

    @Test fun aPlaylistThatCannotBeReadIsSaidAndTheOthersGoOn() {
        from.broken = setOf("A")
        val l = look()
        assertEquals(listOf("List A"), l.notRead.map { it.name }); assertEquals(4, l.songs); assertTrue(l.ended > 0)
    }

    @Test fun oneOfTheBlocklistIsNotLookedFor() {
        env.store.updateSettings { it.copy(blocklist = listOf(Blocklist.Entry(artist = "Artist Bridge"))) }
        val l = look()
        assertEquals(setOf("d1"), l.left); assertEquals(5, l.songs); assertTrue(l.ended > 0)
    }

    @Test fun onlyOnePlaylistAndOnlyOtherServices() {
        assertEquals(4, look(playlist = "B").songs)
        val twin = Service("deezer")
        assertEquals(listOf("tidal"), Coverage.targets(env, from, listOf(from, twin, to)).map { it.id })
        assertNull(Coverage.last(env, "tidal", "deezer"))
        Coverage.forget(env, "deezer", "tidal"); assertNull(Coverage.last(env, "deezer", "tidal"))
        assertEquals("deezer", FileStore.service("deezer"))
    }

    @Test fun youTubesDayIsSharedWithTheSyncs() {
        val yt = Service("youtube").also { it.catalogue += to.catalogue }
        Providers.testDoubles = listOf(from, yt)
        repeat((QuotaMeter.YOUTUBE_SEARCH_DAILY / 2).toInt()) { QuotaMeter.addSearch(env, "youtube") }
        val l = runBlocking { Coverage.look(env, from, yt) }
        assertEquals(0, yt.searched.size); assertEquals(0L, l.ended); assertTrue(l.stopped.isNotEmpty()); assertTrue(l.renews > System.currentTimeMillis())
    }
}
