package com.xlollx.songport.providers

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.model.TracksRefused
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QQ Music with an account on the phone: what the provider asks the connectors, and what it makes of their answers. The connectors are a fake here. */
class QqMusicBridgeProviderTest {
    private class Call(val method: String, val arg: String?, val extras: Map<String, Any>)

    private class PlainEnv : Env {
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

    private val env = PlainEnv()
    private val calls = ArrayList<Call>()
    private var answers: (Call) -> Map<String, Any> = { emptyMap() }
    private val qqMusic = QqMusicBridgeProvider().apply {
        connectors = { _, method, arg, extras ->
            val m = answers(Call(method, arg, extras).also { calls += it })
            object : BridgePlugin.Answer {
                override fun has(key: String) = key in m
                override fun string(key: String) = m[key] as? String
                override fun int(key: String) = m[key] as? Int
                override fun bool(key: String) = m[key] as? Boolean
                override fun strings(key: String) = (m[key] as? List<*>).orEmpty().map { it as String }
            }
        }
    }

    private fun songs(n: Int) = (1..n).map { Track("$it", "Song $it") }

    @Test fun songsGoInBatchesAndTheOnesAlreadyThereAreSaid() = runBlocking {
        answers = { c -> if ("7" in (c.extras["ids"] as Array<*>)) mapOf("present" to listOf("7")) else emptyMap() }
        assertEquals(setOf("7"), qqMusic.addTracksReportingPresent(env, "9002", songs(120)))
        assertEquals(listOf(50, 50, 20), calls.map { (it.extras["ids"] as Array<*>).size })
        assertTrue(calls.all { it.method == "qqmusic.add" && it.arg == "9002" })
    }

    @Test fun aSongQqMusicTookAndDoesNotListIsARefusedOne() = runBlocking {
        answers = { mapOf("present" to listOf("1"), "missing" to listOf("2")) }
        val e = runCatching { qqMusic.addTracksReportingPresent(env, "9002", songs(3)) }.exceptionOrNull() as TracksRefused
        assertEquals(mapOf("2" to "qqmusic_not_taken"), e.refused)
        assertEquals(setOf("1"), e.present)
    }

    @Test fun aSongStillListedAfterARemovalIsSaid() = runBlocking {
        answers = { mapOf("kept" to listOf("2")) }
        assertEquals(setOf("2"), qqMusic.removeTracksReportingKept(env, "9002", songs(3)))
        val e = runCatching { qqMusic.removeTracks(env, "9002", songs(3)) }.exceptionOrNull()
        assertTrue("$e", e is ProviderException && e.message == "removal_still_listed")
    }

    @Test fun onlySongsAreLookedFor() = runBlocking {
        assertTrue(qqMusic.search(env, Track("x", "One", kind = Track.KIND_ALBUM)).isEmpty())
        assertTrue(calls.isEmpty())
    }

    @Test fun aRefusalNamesTheService() = runBlocking {
        answers = { mapOf("error" to "asks this account to slow down") }
        val e = runCatching { qqMusic.playlists(env) }.exceptionOrNull()
        assertTrue("$e", e is ProviderException && e.message!!.startsWith("QQ Music") && e.message!!.contains("slow down"))
    }
}
