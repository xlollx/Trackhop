package com.xlollx.songport.server

import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.notify.SiteNotices
import com.xlollx.songport.shared.Ed25519
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.util.Base64

/** A small site with a signed notices.json, about the service "deezer" of [PhoneFixture]. */
internal class NoticesSite(words: String = "Deezer changed something: some songs are not found. A fix is on its way.") : AutoCloseable {
    private val seed = ByteArray(32) { (it * 5 + 1).toByte() }
    private val file = """{"format":1,"generated":"${java.time.Instant.now()}","notices":[{"id":"one","services":["deezer"],"from":"2.0.0","to":"2.9.0","until":"${LocalDate.now().plusDays(5)}",
        "in":["app","server"],"text":{"en":"$words","it":"Deezer ha cambiato qualcosa: alcuni brani non si trovano. La correzione è in arrivo."},"link":"https://trackhop.org/whats-new"}]}"""
    val http = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/notices.json" -> MockResponse().setBody(file)
                "/notices.json.sig" -> MockResponse().setBody(Base64.getEncoder().encodeToString(Ed25519.sign(seed, (SiteNotices.SIGNED_AS + file).toByteArray())))
                else -> MockResponse().setResponseCode(404)
            }
        }
        start()
    }

    init {
        SiteNotices.testing = SiteNotices.Source(http.url("/").toString().trimEnd('/'), listOf(Ed25519.publicKey(seed)))
        ServerNotices.version = "2.6.0"
    }

    override fun close() {
        runBlocking { SiteNotices.look(false, java.io.File("."), "2.6.0", SiteNotices.Place.SERVER) }
        SiteNotices.testing = null
        ServerNotices.version = serverVersion()
        http.shutdown()
    }
}

/** The notices from us on Docker, Desktop and the iPhone app: the bell, the service's card and page, the switch, the API. */
class SiteNoticesWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    private lateinit var site: NoticesSite

    @Before fun start() { f = PhoneFixture(tmp.newFolder("data")).settled(); site = NoticesSite() }
    @After fun stop() { site.close(); f.close(); Updates.reset() }

    private fun page(path: String) = f.get(path).body()
    private fun tick() = runBlocking { ServerNotices.tick(f.env, asked = true) }
    private fun bell() = NotifyHistory.of(f.env).run { settle(); entries.value }.filter { it.kind == SiteNotices.KIND }
    private fun waitFor(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }

    @Test fun itIsOnTheServicesCardOnItsPageAndOnceInTheBell() {
        repeat(3) { tick() }
        assertEquals("one read, with its signature", 2, site.http.requestCount)
        assertTrue(page("/connectors").substringAfter("/connectors/deezer\"").substringBefore("/connectors/tidal\"").contains("Deezer changed something"))
        assertTrue(page("/connectors/deezer").contains("""href="https://trackhop.org/whats-new""""))
        assertFalse(page("/connectors/tidal").contains("Deezer changed something"))
        assertEquals(1, bell().size)
        assertTrue(page("/notifications").contains("A notice from Trackhop"))
    }

    @Test fun offFromThePageItLeavesAndNothingMoreIsAsked() {
        tick()
        assertTrue("""name="siteNotices" checked""" in page("/settings"))
        assertEquals(303, f.post("/settings", "action=site-notices").statusCode())
        waitFor("the bell without it") { bell().isEmpty() }
        assertFalse("""name="siteNotices" checked""" in page("/settings"))
        assertFalse(page("/connectors/deezer").contains("Deezer changed something"))
        val asked = site.http.requestCount
        tick()
        assertEquals(asked, site.http.requestCount)
    }

    /** Who said no to the look for updates has said no to this one too, until they choose. */
    @Test fun itFollowsTheUpdateCheckUntilChosen() {
        Updates.configure(f.env.dataDir, "2.6.0", Html.Edition.SERVER, emptyMap())
        assertTrue(ServerNotices.on(f.env))
        Updates.setEnabled(false)
        assertFalse(ServerNotices.on(f.env))
        f.env.store.updateSettings { it.copy(siteNotices = true) }
        assertTrue(ServerNotices.on(f.env))
        Updates.configure(f.env.dataDir, "2.6.0", Html.Edition.SERVER, mapOf("SONGPORT_UPDATE_CHECK" to "false"))
        assertFalse("the environment has the last word", ServerNotices.on(f.env))
        assertFalse("name=\"siteNotices\"" in page("/settings"))
        tick()
        assertEquals(0, site.http.requestCount)
    }

    @Test fun whatTheFileSaysIsWordsNeverHtml() {
        site.close()
        site = NoticesSite("Deezer <img src=x onerror=alert(1)> <b>now</b>")
        tick()
        for (p in listOf("/connectors", "/connectors/deezer", "/notifications")) {
            assertFalse(p, page(p).contains("<img src=x"))
            assertTrue(p, page(p).contains("&lt;img src=x"))
        }
    }

    /** A server that is not set up (a test) asks nothing of the real address. */
    @Test fun nothingIsAskedOfTheRealAddressHere() {
        site.close()
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val old = com.xlollx.songport.net.Http.onRequest
        com.xlollx.songport.net.Http.onRequest = { host -> asked += host; throw java.io.IOException("closed") }
        try { tick() } finally { com.xlollx.songport.net.Http.onRequest = old }
        assertEquals(emptyList<String>(), asked)
        site = NoticesSite()
    }
}
