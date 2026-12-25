package com.xlollx.songport.providers

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.AuthMode
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Qobuz's Liked songs in a two-way pair on the phone, through the connectors (built in, or the
 * Bridge app): Qobuz's own count of the favourites comes with the first page of their listing, and a
 * favourite gone from the list is looked up by id (`qobuz.offer`). A Bridge from before says neither:
 * no count, no lookup, and the sync keeps to its bound of five unconfirmed unlikes. The connectors
 * are a fake here, answering with the keys the Bridge puts in its Bundles.
 */
class QobuzBridgeLikedTest {
    private class Call(val method: String, val arg: String?, val extras: Map<String, Any>)

    /** The connectors: an answer per method (the keys of its Bundle); a method not here is one an older Bridge does not know. */
    private class Fake : QobuzBridgeProvider.Connectors {
        val calls = ArrayList<Call>()
        val answers = HashMap<String, (String?, Map<String, Any>) -> Map<String, Any>>()

        override fun installed(ctx: Env) = true

        override fun call(ctx: Env, method: String, arg: String?, extras: Map<String, Any>, slot: String): QobuzBridgeProvider.Answer {
            calls += Call(method, arg, extras)
            val m = answers[method]?.invoke(arg, extras) ?: mapOf("error" to "unknown method $method")
            return object : QobuzBridgeProvider.Answer {
                override fun has(key: String) = key in m
                override fun string(key: String) = m[key] as? String
                override fun int(key: String) = m[key] as? Int
                override fun bool(key: String) = m[key] as? Boolean
            }
        }
    }

    /** The little of the platform a connector touches here: the log. */
    private class LogEnv : Env {
        val logs = ArrayList<String>()
        override val dataDir: File get() = error("not in this test")
        override val store: FileStore get() = error("not in this test")
        override val tokens: TokenVault get() = error("not in this test")
        override val redirectUri = ""
        override fun text(name: String, vararg args: Any) = name
        override fun log(tag: String, message: String) { logs += "[$tag] $message" }
        override fun startAuth(provider: MusicProvider, mode: AuthMode) {}
        override fun keyValues(name: String): KeyValues = error("not in this test")
        override fun squareJpeg(raw: ByteArray, minSide: Int, maxSide: Int, maxBytes: Int): ByteArray? = null
    }

    private val env = LogEnv()
    private val bridge = Fake()
    private val qobuz = QobuzBridgeProvider().apply { connectors = bridge }
    private val liked = MusicProvider.LIKED_ID

    // A Bridge app's "unknown method" is remembered for the whole process (BridgePlugin.knows): in the
    // store builds, where the connectors are a plugin, one test's older Bridge must not be the next one's.
    @Before @After fun forgetTheOlderBridge() = BridgePlugin.forgetUnknownMethods()

    private fun track(n: Int) = """{"id":"${100 + n}","title":"Song $n","artists":["Band"],"album":"Album","durationMs":200000}"""

    /** The favourites in pages of two, as the connectors serve a listing; [first] adds what the first page carries besides. */
    private fun favourites(n: Int, first: Map<String, Any> = emptyMap()) {
        bridge.answers["qobuz.tracks"] = { _, extras ->
            val offset = extras["offset"] as Int
            val page = (offset + 1..minOf(n, offset + 2)).joinToString(",", "[", "]") { track(it) }
            mapOf("json" to page, "total" to n) + (if (offset + 2 < n) mapOf("next" to offset + 2) else emptyMap()) + (if (offset == 0) first else emptyMap())
        }
    }

    @Test fun qobuzsCountComesWithTheFirstPageOfTheFavourites() = runBlocking {
        // Three readable, and two Qobuz gave that the connectors could not read: Qobuz counts the five.
        favourites(3, mapOf(
            "likedTotal" to 5,
            "likedSkipped" to """[{"id":"104","title":"","artists":["Band"],"album":"Album"},{"id":"","title":"Lost Song","artists":["Band"],"album":""}]""",
        ))
        assertEquals(listOf("101", "102", "103"), qobuz.tracks(env, liked).map { it.id })
        assertEquals(listOf(0, 2), bridge.calls.map { it.extras["offset"] })
        assertTrue(bridge.calls.all { it.method == "qobuz.tracks" && it.arg == "__liked__" })
        val count = qobuz.likedCount(env)!!
        assertEquals(5, count.total)
        assertEquals(listOf("104" to "", "" to "Lost Song"), count.skipped.map { it.id to it.title })
        assertTrue("the listing and the entries left out make the count", count.whole(3))
        assertTrue(env.logs.toString(), env.logs.any {
            it == "[qobuz_web] Liked songs: 2 favourites not readable on Qobuz (no id or no title), left out: an entry without a title by Band, from Album, id 104; Band – Lost Song (no id)"
        })
    }

    @Test fun aBridgeBeforeTheCountGivesNone() = runBlocking {
        favourites(3, mapOf("likedTotal" to 3))
        qobuz.tracks(env, liked)
        assertEquals(LikedCount(3), qobuz.likedCount(env))
        // The Bridge app replaced by an older one: the pages as before, without the count. None is kept from before.
        favourites(3)
        assertEquals(3, qobuz.tracks(env, liked).size)
        assertNull(qobuz.likedCount(env))
        assertTrue(env.logs.isEmpty())
    }

    @Test fun aPlaylistLeavesTheCountOfTheFavouritesAlone() = runBlocking {
        favourites(2, mapOf("likedTotal" to 2))
        qobuz.tracks(env, liked)
        qobuz.tracks(env, "7001")
        assertEquals("7001", bridge.calls.last().arg)
        assertEquals(LikedCount(2), qobuz.likedCount(env))
    }

    @Test fun aGoneFavouriteIsLookedUpById() = runBlocking {
        val words = mapOf("1" to "playable", "2" to "unavailable", "3" to "unknown", "4" to "a word from a later Bridge")
        bridge.answers["qobuz.offer"] = { id, _ -> mapOf("offer" to words.getValue(id!!)) }
        assertEquals(listOf(Offer.PLAYABLE, Offer.UNAVAILABLE, Offer.UNKNOWN, Offer.UNKNOWN), listOf("1", "2", "3", "4").map { qobuz.offer(env, it) })
        assertEquals(listOf("1", "2", "3", "4"), bridge.calls.map { it.arg })
        assertTrue(bridge.calls.all { it.method == "qobuz.offer" && it.extras.isEmpty() })
    }

    @Test fun aBridgeBeforeTheLookupHasNone() = runBlocking {
        // Not in the fake: "unknown method qobuz.offer", as an older Bridge answers.
        assertNull(qobuz.offer(env, "101"))
        // The Bridge app (store builds) is not asked again until it reports another version; built in, it always is.
        assertNull(qobuz.offer(env, "102"))
        assertEquals(if (BridgePlugin.builtIn) 2 else 1, bridge.calls.count { it.method == "qobuz.offer" })
    }

    @Test fun aFailedLookupCarriesQobuzsStatus() = runBlocking {
        bridge.answers["qobuz.offer"] = { id, _ ->
            when (id) {
                "429" -> mapOf("error" to "Qobuz asks to slow down (429): try again in a few minutes", "status" to 429)
                else -> mapOf("error" to "Qobuz: no track in the answer for $id")
            }
        }
        try { qobuz.offer(env, "429"); fail() } catch (e: ProviderException) {
            assertEquals("${qobuz.displayName}: Qobuz asks to slow down (429): try again in a few minutes", e.message)
            assertEquals(429, e.code)
        }
        try { qobuz.offer(env, "5"); fail() } catch (e: ProviderException) {
            assertEquals("about that song alone", 0, e.code)
        }
    }

    /** Pages of two of the listing [now] names; [between] runs before each answer (another read, a write). */
    private fun listing(now: () -> Pair<Int, List<Int>>, between: (offset: Int) -> Unit = {}) {
        bridge.answers["qobuz.tracks"] = { _, extras ->
            val offset = extras["offset"] as Int
            between(offset)
            val (stamp, songs) = now()
            mapOf("json" to songs.drop(offset).take(2).joinToString(",", "[", "]") { track(it) }, "total" to songs.size, "listing" to stamp) +
                (if (offset + 2 < songs.size) mapOf("next" to offset + 2) else emptyMap()) + (if (offset == 0) mapOf("likedTotal" to songs.size) else emptyMap())
        }
    }

    @Test fun aReadWhoseListingIsReplacedStartsAgainAndNeverMixesTwo() = runBlocking {
        var kept = 7 to listOf(1, 2, 3, 4)
        // Between its two pages another read fetches the playlist again: song 1 is gone, 5 and 6 are new.
        listing({ kept }) { if (it == 2) kept = 8 to listOf(2, 3, 4, 5, 6) }
        val got = kotlinx.coroutines.withContext(MusicProvider.FreshRead) { qobuz.tracks(env, liked) }
        assertEquals(listOf("102", "103", "104", "105", "106"), got.map { it.id })
        assertEquals(listOf(0, 2, 0, 2, 4), bridge.calls.map { it.extras["offset"] })
        assertEquals("the count is the listing's it gives", LikedCount(5), qobuz.likedCount(env))
        // Asked fresh once: two fresh reads would otherwise go on replacing each other's listing.
        assertEquals(listOf(true, false, false, false, false), bridge.calls.map { "fresh" in it.extras })
    }

    @Test fun aListingReplacedAtEveryPageIsAnErrorNotAMix() = runBlocking {
        var stamp = 0
        listing({ ++stamp to listOf(1, 2, 3, 4) })
        val e = runCatching { qobuz.tracks(env, liked) }.exceptionOrNull()
        assertTrue("$e", e?.message.orEmpty().contains("kept changing"))
        assertEquals(12, bridge.calls.size)
    }

}
