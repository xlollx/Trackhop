package com.xlollx.songport.net

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.providers.PlaylistUrlProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

/** Links that may lead to the internet only (a phone's, on Desktop): 127.0.0.2 stands for the internet, 127.0.0.1 for this computer. */
class PublicOnlyTest {
    private lateinit var out: MockWebServer
    private lateinit var own: MockWebServer

    @Before fun start() {
        out = MockWebServer().apply { start(InetAddress.getByName("127.0.0.2"), 0) }
        own = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
        PublicOnly.forTests = setOf(InetAddress.getByName("127.0.0.2"))
    }

    @After fun stop() {
        PublicOnly.applies = { false }; PublicOnly.forTests = emptySet()
        out.shutdown(); own.shutdown()
    }

    private fun follow(url: String): Result<Http.Landing> = runCatching { runBlocking { Http.follow(url) } }

    @Test fun nothingIsHeldUntilItIsAsked() {
        own.enqueue(MockResponse().setBody("home"))
        assertEquals("home", follow("http://127.0.0.1:${own.port}/x").getOrThrow().page)
        assertNull(PublicOnly.clientFor(own.url("/x")))
    }

    @Test fun thisComputerIsNotAskedByNumberByNameNorByARedirect() {
        PublicOnly.applies = { true }
        for (u in listOf("http://127.0.0.1:${own.port}/x", "http://localhost:${own.port}/x", "http://2130706433:${own.port}/x", "http://0x7f000001:${own.port}/x", "http://[::ffff:127.0.0.1]:${own.port}/x", "http://127.1:${own.port}/x")) {
            assertTrue(u, follow(u).isFailure)
        }
        for (to in listOf("http://127.0.0.1:${own.port}/settings", "http://localhost:${own.port}/settings")) {
            out.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/again"))
            out.enqueue(MockResponse().setResponseCode(302).setHeader("Location", to))
            assertTrue(to, follow("http://127.0.0.2:${out.port}/x").exceptionOrNull() is PublicOnly.Refused)
        }
        assertEquals("no request arrived", 0, own.requestCount)
        // The rule goes with the link asked first, wherever it leads; the internet itself is read as ever.
        PublicOnly.applies = { it.host == "127.0.0.2" }
        out.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://127.0.0.1:${own.port}/settings"))
        assertTrue(follow("http://127.0.0.2:${out.port}/x").isFailure)
        out.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/there"))
        out.enqueue(MockResponse().setBody("a page"))
        assertEquals("http://127.0.0.2:${out.port}/there", follow("http://127.0.0.2:${out.port}/x").getOrThrow().url)
        assertEquals(0, own.requestCount)
    }

    @Test fun aPlaylistFileIsReadUnderTheSameRule() {
        val link = "http://127.0.0.1:${own.port}/settings/notifications?x=.m3u"
        PublicOnly.applies = { true }
        assertTrue(runCatching { runBlocking { PlaylistUrlProvider.tracks(ContractEnv(), link) } }.isFailure)
        out.enqueue(MockResponse().setResponseCode(302).setHeader("Location", link))
        assertTrue(runCatching { runBlocking { PlaylistUrlProvider.tracks(ContractEnv(), "http://127.0.0.2:${out.port}/a.m3u") } }.isFailure)
        assertEquals(0, own.requestCount)
        PublicOnly.applies = { false }
        own.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:1,A - B\nb.mp3\n"))
        assertEquals("B", runBlocking { PlaylistUrlProvider.tracks(ContractEnv(), link) }.single().title)
    }

    @Test fun whatIsOutsideAndWhatIsNot() {
        PublicOnly.forTests = emptySet()
        for (a in listOf("127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.100.1.1", "0.0.0.0", "::1", "fe80::1", "fd7a:115c:a1e0::1", "::ffff:192.168.1.1", "64:ff9b::a00:1", "224.0.0.1"))
            assertFalse(a, PublicOnly.outside(InetAddress.getByName(a)))
        for (a in listOf("1.1.1.1", "2606:4700:4700::1111")) assertTrue(a, PublicOnly.outside(InetAddress.getByName(a)))
        assertTrue(PublicOnly.sameNet(InetAddress.getByName("2001:db8:1:2::5").address, InetAddress.getByName("2001:db8:1:2:ffff::9").address, 64))
        assertFalse(PublicOnly.sameNet(InetAddress.getByName("2001:db8:1:2::5").address, InetAddress.getByName("2001:db8:1:3::9").address, 64))
        assertTrue(PublicOnly.sameNet(InetAddress.getByName("203.0.113.9").address, InetAddress.getByName("203.0.113.14").address, 29))
        assertFalse(PublicOnly.sameNet(InetAddress.getByName("203.0.113.9").address, InetAddress.getByName("203.0.113.17").address, 29))
        assertNull(PublicOnly.literal("example.com")); assertNull(PublicOnly.literal("1.example.com")); assertEquals("127.0.0.1", PublicOnly.literal("127.0.0.1")!!.hostAddress)
    }
}
