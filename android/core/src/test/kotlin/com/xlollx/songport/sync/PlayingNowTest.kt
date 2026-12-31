package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.NowPlaying
import com.xlollx.songport.providers.Playing
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The song that is playing, or the one played last, and into a playlist ([PlayingNow]). The songs are invented. */
class PlayingNowTest {
    /** An account that says what plays, and keeps the latest plays. */
    private class Listens(id: String, val lists0: Boolean = false) : MemoryService(id), NowPlaying {
        var playing: List<Track> = emptyList()
        var recent: List<Track> = emptyList()
        var broken = false
        var slow = 0L
        var asked = 0
        override val supportsRecent = true
        override val canCreatePlaylists: Boolean get() = lists0
        override suspend fun nowPlaying(ctx: Env): List<Playing> { asked++; delay(slow); if (broken) throw ProviderException("$serviceId: 500"); return playing.map { Playing(it) } }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> = if (playlistId == MusicProvider.RECENT_ID) recent else super.tracks(ctx, playlistId)
    }
    private lateinit var env: ContractEnv
    private val scrobbles = Listens("scrobbles")
    private val server = Listens("ownserver", lists0 = true)
    private val shop = MemoryService("shop")
    private fun song(p: String, w: String, at: Long = 0) = Track("$p-$w", "$w Song", listOf("Artist $w"), "$w Album", 200_000, addedAt = at)
    private fun read() = runBlocking { PlayingNow.read(env, Providers.testDoubles) }

    @Before fun setUp() {
        env = ContractEnv()
        FileStore.install(env.store)
        shop.catalogue += listOf("Amber", "Bridge").map { song("shop", it) }
        shop.lists["Evening"] = mutableListOf(song("shop", "Bridge"))
        Providers.testDoubles = listOf(scrobbles, server, shop)
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); PlayingNow.askMs = 12_000L }

    @Test fun whatPlaysNowBeatsWhatWasPlayed() {
        scrobbles.recent = listOf(song("s", "Cobalt", at = 5_000))
        scrobbles.playing = listOf(song("s", "Amber"))
        val a = read()
        assertEquals("two accounts can say; the shop cannot", 2, a.asked)
        assertEquals(listOf("Amber Song"), a.heard.map { it.track.title }); assertTrue(a.heard[0].now)
    }

    @Test fun oneSongToldTwiceIsOneAndTheServersOwnComesFirst() {
        scrobbles.playing = listOf(song("s", "Amber")); server.playing = listOf(song("o", "Amber"))
        assertEquals(listOf("ownserver"), read().heard.map { it.provider })
    }

    @Test fun withNothingPlayingTheLastPlayOfAll() {
        scrobbles.recent = listOf(song("s", "Cobalt", at = 5_000)); server.recent = listOf(song("o", "Desert", at = 9_000))
        val h = read().heard.single()
        assertEquals("Desert Song", h.track.title); assertFalse(h.now); assertEquals(9_000L, h.at)
        scrobbles.recent = emptyList(); server.recent = emptyList()
        assertTrue(read().heard.isEmpty())
    }

    @Test fun oneThatFailsOrNeverAnswersIsSaidAndAskedOnce() {
        PlayingNow.askMs = 200
        scrobbles.broken = true; server.slow = 5_000
        val a = read()
        assertTrue(a.heard.isEmpty())
        assertEquals(mapOf("scrobbles" to "scrobbles: 500", "ownserver" to "play_no_answer"), a.notRead.associate { it.provider to it.why })
        assertEquals(1, scrobbles.asked)
    }

    private fun add(w: String) = runBlocking { PlayingNow.add(env, PlayingNow.Heard("scrobbles", song("s", w), now = true), "shop", "Evening") }

    @Test fun itGoesIntoThePlaylistOnceAndOnlyWhenItIsSure() {
        val a = add("Amber")
        assertFalse(a.already); assertEquals("shop-Amber", a.track.id)
        assertEquals(listOf("shop-Bridge", "shop-Amber"), shop.lists["Evening"]!!.map { it.id })
        assertTrue(add("Amber").already); assertTrue(add("Bridge").already)
        try { add("Cobalt"); fail() } catch (e: ProviderException) { assertTrue(e.message!!, e.message!!.startsWith("play_not_found")) }
        assertEquals(2, shop.lists["Evening"]!!.size)
    }
}
