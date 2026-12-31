package com.xlollx.songport.ytmbridge

import android.app.Application
import android.content.pm.PackageInfo
import android.os.Bundle
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A song added on the service right after a sync read the playlist: the next read, seconds later,
 * lists it (it got the listing kept for paging, for two minutes). Through the connectors' own calls,
 * with Qobuz on a local mock server; every value is made up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class FirstPageFreshTest {
    companion object { init { BridgeMock.install() } }

    private lateinit var app: Application
    private val realPage = QobuzRenewal.hiddenPage
    private var now = 5_000_000L
    private var songs = 0

    @Before fun setUp() {
        QobuzRenewal.forget()
        QobuzRenewal.hiddenPage = { _, _, _ -> HiddenSessionPage.Result(null, "no page in tests") }
        BridgeMock.start()
        app = RuntimeEnvironment.getApplication()
        assertNull(QobuzBridge.keep(app, "Ab3_" + "q".repeat(80) + "-Z", "798273057"))
        BridgeCore.forgetCached("qobuz", "")
        QobuzWebClient.gapMs = 0
        ListCache.time = { now }
        BridgeMock.fixed = { r ->
            val url = r.requestUrl!!
            if (!url.encodedPath.endsWith("/favorite/getUserFavorites")) null else {
                val offset = url.queryParameter("offset")!!.toInt()
                val items = (1..songs).drop(offset).take(url.queryParameter("limit")!!.toInt()).joinToString(",") {
                    """{"id":${1000 + it},"title":"Song $it","performer":{"id":9,"name":"Band"},"album":{"title":"Album","artist":{"name":"Band"}},"duration":200,"streamable":true}"""
                }
                MockResponse().setBody("""{"user":{"id":"7"},"tracks":{"offset":$offset,"limit":500,"total":$songs,"items":[$items]}}""")
            }
        }
    }

    @After fun tearDown() {
        ListCache.time = System::currentTimeMillis
        BridgeMock.fixed = { null }
        BridgeMock.stop()
        BridgeCore.forgetCached("qobuz", "")
        QobuzRenewal.hiddenPage = realPage
        QobuzRenewal.forget()
        QobuzWebClient.gapMs = 400
    }

    private fun page(offset: Int?): Bundle =
        BridgeCore.call(app, "qobuz.tracks", "__liked__", offset?.let { Bundle().apply { putInt("offset", it) } }).also { assertNull(it.getString("error")) }
    private fun fetches() = BridgeMock.all.count { it.requestUrl!!.encodedPath.endsWith("/favorite/getUserFavorites") && it.requestUrl!!.queryParameter("offset") == "0" }

    @Test fun aSongAddedAfterTheLastReadIsListedByTheNext() {
        songs = 22
        assertEquals(22, page(0).getInt("total"))
        songs = 23
        now += 14_000
        assertEquals("the other half of the pair, a moment later: the same fetch", 22, page(0).getInt("total"))
        assertEquals(1, fetches())
        now += 51_000
        assertEquals("the next sync, a minute after the first read", 23, page(0).getInt("total"))
        assertEquals(2, fetches())
        // A caller that gives no offset asks for the first page too.
        songs = 24
        now += 15_000
        assertEquals(24, page(null).getInt("total"))
    }

    @Test fun thePagesOfOneReadSayTheyAreOfOneListing() {
        songs = 450
        val first = page(0)
        assertEquals(400, first.getInt("next"))
        now += 60_000
        val second = page(400)
        assertFalse(second.containsKey("next"))
        assertEquals("a later page is not fetched again", 1, fetches())
        assertTrue(first.containsKey("listing"))
        assertEquals(first.getInt("listing"), second.getInt("listing"))
        // Another read starts and fetches it again: a page the first one asks for now says it is of another listing.
        songs = 451
        assertEquals(451, page(0).getInt("total"))
        assertEquals(2, fetches())
        assertNotEquals(first.getInt("listing"), page(400).getInt("listing"))
    }

    private fun trackhop(versionCode: Int) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = "com.xlollx.songport"
        @Suppress("DEPRECATION")
        this.versionCode = versionCode
    })

    /**
     * A Trackhop before 2.5.0 does not look at `listing`: another read, 15 seconds or more after the fetch,
     * does not fetch the playlist again under one still paging, which would get pages of two fetches.
     */
    @Test fun aTrackhopThatDoesNotKnowTheMarkerGetsItsPagesOfOneFetch() {
        trackhop(208)
        songs = 450
        val first = page(0)
        songs = 451
        now += 60_000
        assertEquals("the other read is served the same fetch, as before 1.15.7", 450, page(0).getInt("total"))
        assertEquals(first.getInt("listing"), page(400).getInt("listing"))
        assertEquals(1, fetches())
        now += 60_000
        assertEquals("two minutes on it is fetched again", 451, page(0).getInt("total"))
    }

    @Test fun aTrackhopThatKnowsItGetsAFreshRead() {
        trackhop(209)
        songs = 22
        page(0)
        songs = 23
        now += 15_000
        assertEquals(23, page(0).getInt("total"))
    }
}
