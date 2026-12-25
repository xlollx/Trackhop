package com.xlollx.songport.ytmbridge

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The relay of the Google Play build's link sources: only their services, long answers in pieces. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NetRelayTest {
    companion object { init { BridgeMock.install() } }

    @Before fun setUp() { BridgeMock.start() }
    @After fun tearDown() { BridgeMock.stop() }

    @Test fun onlyTheLinkSourcesServicesAreReached() {
        assertTrue(NetRelay.allowed("https://music.163.com/api/v6/playlist/detail?id=1"))
        assertTrue(NetRelay.allowed("https://u.y.qq.com/cgi-bin/musicu.fcg"))
        assertTrue(NetRelay.allowed("https://coussa.anghami.com/gateway.php"))
        assertTrue(NetRelay.allowed("https://vm.tiktok.com/abc/"))
        assertTrue(NetRelay.allowed("https://www.jiosaavn.com/api.php?__call=webapi.get"))
        assertTrue(NetRelay.allowed("https://www.tunefind.com/show/123/season-1/9"))
        assertFalse(NetRelay.allowed("https://www.tunefind.com/api-request/search?q=x"))
        assertTrue(NetRelay.allowed("https://api.gaana.com/playlist/detail?seokey=x"))
        assertFalse(NetRelay.allowed("https://example.com/"))
        assertFalse(NetRelay.allowed("https://evil-qq.com/"))
        assertFalse(NetRelay.allowed("http://music.163.com/"))
        assertNotNull(NetRelay.fetch("https://example.com/", null).getString("error"))
        assertTrue(BridgeMock.calls.isEmpty())
    }

    /** Addresses written to look like one of the services: refused, and what is allowed is the host that is then asked. */
    @Test fun anAddressThatOnlyLooksLikeAServiceIsRefused() {
        for (url in listOf(
            "https://qq.com\\@evil.example/", "https://qq.com@evil.example/", "https://qq.com:443@evil.example/", "https://qq.com.evil.example/",
            "https://evil.example/?@qq.com", "https://evil.example#@qq.com", "https://evil.example/https://qq.com/", "https://evil.example\\.qq.com/",
            "https://qq.com./", "HTTPS://qq.com/", " https://qq.com/", "https:/qq.com/", "https:qq.com", "https:///qq.com/", "https://.qq.com/",
            "https://q\u0071\u200b.com/", "https://\uff51\uff51.com/", "https://evil.example\u3002qq.com/", "https://evil.example%2f.qq.com/", "https://qq.com%00.evil.example/", "",
        )) assertFalse(url, NetRelay.allowed(url))
        for (url in listOf("https://qq.com/", "https://y.QQ.com:443/a?b=https://evil.example/", "https://user@qq.com/", "https://qq.com/@evil.example/#@evil.example"))
            if (NetRelay.allowed(url)) assertTrue(url, url.toHttpUrl().host.let { it == "qq.com" || it.endsWith(".qq.com") })
        assertTrue(NetRelay.allowed("https://qq.com/@evil.example/#@evil.example"))
    }

    @Test fun aLongAnswerComesBackInPieces() {
        val body = "x".repeat(NetRelay.CHUNK * 2 + 10)
        BridgeMock.answer(body)
        val first = NetRelay.fetch("https://music.163.com/api/x", android.os.Bundle().apply {
            putString("method", "POST"); putString("body", "c=1"); putString("contentType", "application/x-www-form-urlencoded")
            putStringArray("headers", arrayOf("Referer\nhttps://music.163.com/"))
        })
        assertEquals(200, first.getInt("code"))
        assertEquals(body.length, first.getInt("length"))
        val id = first.getString("id")!!
        val text = StringBuilder(first.getString("chunk")!!)
        while (text.length < body.length) text.append(NetRelay.chunk(id, text.length).getString("chunk")!!)
        assertEquals(body, text.toString())
        assertNotNull(NetRelay.chunk(id, 0).getString("error"))
        val r = BridgeMock.calls[0]
        assertEquals("POST", r.method)
        assertEquals("c=1", r.body.readUtf8())
        assertEquals("https://music.163.com/", r.getHeader("Referer"))
        assertNull(BridgeMock.calls.getOrNull(1))
    }

    @Test fun aRedirectWithinTheServicesIsFollowed() {
        BridgeMock.answer("", 302, "Location" to "https://www.tiktok.com/@a/video/1")
        BridgeMock.answer("page")
        val b = NetRelay.fetch("https://vm.tiktok.com/abc/", android.os.Bundle().apply { putStringArray("headers", arrayOf("Cookie\nx=1")) })
        assertEquals(200, b.getInt("code"))
        assertEquals("page", b.getString("chunk"))
        assertEquals("https://www.tiktok.com/@a/video/1", b.getString("finalUrl"))
        assertEquals(2, BridgeMock.calls.size)
        assertEquals("www.tiktok.com", BridgeMock.calls[1].getHeader(BridgeMock.ORIGINAL_HOST))
        // The same service: Trackhop's cookie goes on.
        assertEquals("x=1", BridgeMock.calls[1].getHeader("Cookie"))
    }

    /** A redirect to another of the services: followed, without Trackhop's cookie or token for the first one. */
    @Test fun aRedirectToAnotherServiceLeavesTheCredentialsBehind() {
        BridgeMock.answer("", 302, "Location" to "https://www.anghami.com/song/1")
        BridgeMock.answer("page")
        val b = NetRelay.fetch("https://vm.tiktok.com/abc/", android.os.Bundle().apply {
            putStringArray("headers", arrayOf("Cookie\nx=1", "Authorization\nBearer t", "X-Token\nsecret", "User-Agent\nTrackhop", "Accept\ntext/html"))
        })
        assertEquals("page", b.getString("chunk"))
        val r = BridgeMock.calls[1]
        assertEquals("www.anghami.com", r.getHeader(BridgeMock.ORIGINAL_HOST))
        assertNull(r.getHeader("Cookie"))
        assertNull(r.getHeader("Authorization"))
        assertNull(r.getHeader("X-Token"))
        assertEquals("Trackhop", r.getHeader("User-Agent"))
        assertEquals("text/html", r.getHeader("Accept"))
    }

    @Test fun aRedirectOffTheServicesIsNeverAsked() {
        BridgeMock.answer("", 302, "Location" to "https://192.168.1.1/admin")
        BridgeMock.answer("should not be read")
        val b = NetRelay.fetch("https://vm.tiktok.com/abc/", android.os.Bundle().apply { putStringArray("headers", arrayOf("Cookie\nx=1")) })
        assertEquals(302, b.getInt("code"))
        assertEquals("https://192.168.1.1/admin", b.getString("finalUrl"))
        assertEquals("", b.getString("chunk"))
        // Only the first request went out: the one off the list (with Trackhop's cookie) was never made.
        assertEquals(1, BridgeMock.calls.size)
    }

    @Test fun anAnswerOverTheLimitIsAnErrorEvenWithoutALength() {
        val big = okhttp3.mockwebserver.MockResponse().setChunkedBody("y".repeat((NetRelay.MAX_BYTES + 10).toInt()), 1 shl 20)
        synchronized(BridgeMock.queue) { BridgeMock.queue.add(big) }
        val b = NetRelay.fetch("https://music.163.com/api/big", null)
        assertTrue(b.getString("error")!!.contains("too large"))
    }

    @Test fun piecesNeverAskedForAreNotKeptForever() {
        repeat(NetRelay.MAX_PENDING + 3) {
            BridgeMock.answer("z".repeat(NetRelay.CHUNK + 1))
            assertNotNull(NetRelay.fetch("https://music.163.com/api/x", null).getString("id"))
        }
        assertTrue(NetRelay.pendingCount <= NetRelay.MAX_PENDING)
    }
}
