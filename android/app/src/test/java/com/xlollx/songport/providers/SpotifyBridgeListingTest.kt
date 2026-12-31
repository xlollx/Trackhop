package com.xlollx.songport.providers

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * A Spotify playlist read through the connectors in pages: when another read fetched it again between two
 * pages, this one starts over, and forgets the songs and the person's own files of the pages it had.
 */
class SpotifyBridgeListingTest {
    /** Nothing of the platform is touched here. */
    private object NoEnv : Env {
        override val dataDir: File get() = error("not in this test")
        override val store: FileStore get() = error("not in this test")
        override val tokens: TokenVault get() = error("not in this test")
        override val redirectUri = ""
        override fun text(name: String, vararg args: Any) = name
        override fun log(tag: String, message: String) {}
        override fun startAuth(provider: MusicProvider, mode: AuthMode) {}
        override fun keyValues(name: String): KeyValues = error("not in this test")
        override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? = null
    }

    private fun answer(vararg values: Pair<String, Any>) = object : BridgePlugin.Answer {
        val m = mapOf(*values)
        override fun has(key: String) = key in m
        override fun string(key: String) = m[key] as? String
        override fun int(key: String) = m[key] as? Int
        override fun bool(key: String) = m[key] as? Boolean
    }

    private fun song(n: Int) = """[{"id":"s$n","title":"Song $n","artists":["Band"],"album":"Album","durationMs":200000}]"""
    private fun file(title: String) = """[{"uri":"spotify:local:Band:Album:$title:200","title":"$title","artists":["Band"],"album":"Album","durationMs":200000,"before":0}]"""

    @Test fun theFoldersOfThePlaylistsAndABridgeThatDoesNotKnowThem() = runBlocking {
        val spotify = SpotifyBridgeProvider()
        spotify.foldersAnswer = { """{"of":{"p1":[{"id":"f1","name":"Rock"},{"id":"f2","name":"90s"}]},"whole":false}""" }
        val map = spotify.playlistFolders(NoEnv)!!
        assertEquals(mapOf("p1" to listOf("f1" to "Rock", "f2" to "90s")), map.of.mapValues { (_, l) -> l.map { it.id to it.name } })
        assertEquals("said to be only a part", false, map.whole)
        // One from before 2.6 has no such call: no folders, and no error.
        spotify.foldersAnswer = { null }
        assertEquals(null, spotify.playlistFolders(NoEnv))
    }

    /** The list goes with the moves; a plugin from before is asked its own way only where every entry is a listed song. */
    @Test fun movesNameTheListAndAnOlderPluginMovesOnlyWhatItCanPlace() = runBlocking {
        val asked = ArrayList<String>()
        var old = false
        var entries = 3
        fun spotify() = SpotifyBridgeProvider().apply {
            moveCall = { _, method, _, from, to, ids ->
                if (old && method == "spotify.move") "unknown method spotify.move" else null.also { asked += "$method ${from.toList()} ${to.toList()} $ids" }
            }
            entryCount = { _, _ -> entries }
        }
        val now = listOf("a", "b", "c").map { com.xlollx.songport.model.Track(it, it, listOf("Band")) }
        val wanted = listOf(now[1], now[2], now[0])
        BridgePlugin.forgetUnknownMethods()
        try {
            spotify().reorderTracks(NoEnv, "PL", now, wanted)
            assertEquals(listOf("spotify.move [0] [3] [a, b, c]"), asked); asked.clear()
            old = true
            spotify().reorderTracks(NoEnv, "PL", now, wanted)
            assertEquals(listOf("spotify.reorder [0] [3] null"), asked); asked.clear()
            entries = 4
            val e = runCatching { spotify().reorderTracks(NoEnv, "PL", now, wanted) }.exceptionOrNull()
            assertEquals(true, e is com.xlollx.songport.model.ProviderException && "4 entries and 3" in e.message.orEmpty())
            assertEquals(emptyList<String>(), asked)
        } finally { BridgePlugin.forgetUnknownMethods() }
    }

    @Test fun aListingThatStartsOverForgetsItsFiles() = runBlocking {
        val asked = ArrayList<Int>()
        // The second page is of another fetch (2): from there on every page is of that one.
        val pages = ArrayDeque(listOf(
            answer("listing" to 1, "json" to song(1), "ownFiles" to file("Demo"), "next" to 400),
            answer("listing" to 2, "json" to song(2), "ownFiles" to file("Other")),
            answer("listing" to 2, "json" to song(1), "ownFiles" to file("Demo"), "next" to 400),
            answer("listing" to 2, "json" to song(2), "ownFiles" to file("Other")),
        ))
        val spotify = SpotifyBridgeProvider().apply {
            tracksPage = { _, id, extras -> assertEquals("PL", id); asked += extras["offset"] as Int; pages.removeFirst() }
        }
        assertEquals(listOf("s1", "s2"), spotify.tracks(NoEnv, "PL").map { it.id })
        assertEquals(listOf(0, 400, 0, 400), asked)
        assertEquals("each file once", listOf("Demo", "Other"), spotify.ownFiles("PL").map { it.track.title })
    }
}
