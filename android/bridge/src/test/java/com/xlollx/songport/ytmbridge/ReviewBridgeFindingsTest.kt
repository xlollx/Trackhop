package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Review of 2.6.0 (25 December 2026): two findings of the automatic reviewer on the Bridge's side, each as what
 * happens TODAY. Made-up answers only; nothing reaches a real service.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class ReviewBridgeFindingsTest {
    companion object { init { BridgeMock.install() } }

    private val app: Application = RuntimeEnvironment.getApplication()

    @After fun tearDown() { BridgeMock.stop(); BridgeMock.lost = { false } }

    private fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()
    private fun library(vararg playlists: Triple<String, String, Int>) = """{"data":{"user":{"id":"U","playlists":{"edges":[${playlists.joinToString(",") { (id, title, n) -> """{"node":{"id":"$id","title":${q(title)},"trackCount":$n}}""" }}]}}}}"""

    /**
     * Finding (b). Amazon Music made the playlist and its answer was lost. The account already had an empty playlist
     * of the same name, listed first. TODAY (GraphQL route): that older one is taken, the new one is left empty
     * beside it. WANTED: PLNEW, as the skill route does (it compares with the playlists that were there before).
     */
    @Test fun amazonTakesAnEmptyPlaylistOfTheSameNameThatWasThereBefore() {
        BridgeMock.start()
        BridgeMock.fixed = { r ->
            if (r.getHeader(BridgeMock.ORIGINAL_HOST) == "music.amazon.it" && r.requestUrl!!.encodedPath == "/") MockResponse().setBody("""<html><script>
                window.amznMusic = window.amznMusic || {};
                amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1CUSTOMER","deviceId":"13700000000000000","deviceType":"A16ZV8BU3SN1N3",
                  "csrf":{"token":"gCSRF+tok=","ts":1700000000,"rnd":"424242"},"displayName":"Tester"};
                </script></html>""") else null
        }
        AmazonSession.save(app, "session-id=262-1234567-7654321; ubid-main=133-1; at-main=Atza|" + "x".repeat(40), "music.amazon.it", null)
        AmazonClient.forgetConfig()
        val amazon = AmazonClient(app)
        BridgeMock.lost = { "CreatePlaylist" in (okio.Buffer().also { b -> it.body?.writeTo(b) }.readUtf8()) }
        BridgeMock.answer("""{"data":{"createPlaylist":{"id":"PLNEW","title":"Mix"}}}""")
        BridgeMock.answer(library(Triple("PLOLD", "Mix", 0), Triple("PLNEW", "Mix", 0)))
        assertEquals("the empty playlist that was there before", "PLOLD", amazon.createPlaylist("Mix").id)
        AmazonSession.clear(app)
    }

    /**
     * Finding (c). The secure storage did not open, so a session is kept in the plain file and its card says so. Then
     * it opens again, but the move into it fails. TODAY: the warning is gone, the plain file is still on the phone
     * with the session in it, and nothing is logged. WANTED: the warning stays until the plain file is really gone.
     */
    @Test fun theWarningGoesWhileThePlainFileIsStillThere() {
        val plainFile = File(File(app.applicationInfo.dataDir, "shared_prefs"), "rvsession_plain.xml")
        PlainFallback.open(app, "rvsession", "test") { throw java.security.KeyStoreException("no keystore") }.edit().putString("cookies", "made-up=1").commit()
        assertTrue(PlainFallback.inUse("rvsession"))
        assertTrue("the plain file is written", plainFile.exists())
        // The secure storage opens, and refuses the write (a Keystore that fails when it encrypts).
        val real = app.getSharedPreferences("rvsession_secure", Context.MODE_PRIVATE)
        val refuses = object : SharedPreferences by real { override fun edit(): SharedPreferences.Editor = throw SecurityException("the key cannot be used") }
        PlainFallback.open(app, "rvsession", "test") { refuses }
        assertFalse("TODAY: the card no longer says that the session is kept unencrypted", PlainFallback.inUse("rvsession"))
        assertTrue("and the plain file, with the session, is still there", plainFile.exists())
        assertEquals("made-up=1", app.getSharedPreferences("rvsession_plain", Context.MODE_PRIVATE).getString("cookies", null))
        assertFalse("which the secure storage did not get", real.contains("cookies"))
        app.deleteSharedPreferences("rvsession_plain")
    }

    /**
     * Not one of the three findings: seen while reading [ListCache] again. Two syncs read two long playlists through the
     * same connector, a page each in turns (the lock is taken per page), 4,000 songs each: together more than the 6,000
     * entries kept, so each fetch pushes the other listing out. TODAY: every page is a new fetch of the whole playlist.
     * Trackhop 2.5.0 sees the fetch change, starts its read again, and gives up after 5 times; 2.4.6 put the pages together.
     */
    @Test fun twoLongPlaylistsReadInTurnsPushEachOtherOut() {
        var now = 1_000_000L
        val fetched = ArrayList<String>()
        val cache = ListCache<Int>(ListCache.MAX_LISTS, ListCache.MAX_ENTRIES, ListCache.TTL_MS) { now }
        fun page(id: String) = cache.get(id) { fetched += id; List(4_000) { it } }
        val seen = HashMap<String, MutableSet<Int>>()
        repeat(8) { for (id in listOf("liked", "long")) { seen.getOrPut(id) { HashSet() } += System.identityHashCode(page(id)); now += 200 } }
        assertEquals("fetches for 8 pages of each", 16, fetched.size)
        assertEquals("a different fetch behind every page", 8, seen.getValue("liked").size)
        // Within the bound they share nothing and are fetched once each.
        fetched.clear()
        val small = ListCache<Int>(ListCache.MAX_LISTS, ListCache.MAX_ENTRIES, ListCache.TTL_MS) { now }
        repeat(8) { for (id in listOf("a", "b")) small.get(id) { fetched += id; List(2_900) { it } } }
        assertEquals(2, fetched.size)
    }
}
