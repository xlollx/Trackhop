package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.KeepAlive
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * #2310: after a few searches the site answered every request of the app with 406 (reads, the loved
 * page, love). Every answer but a 2xx is said in one line; a 406 is asked out of sight (a real
 * browser's request) where the platform has a page there, and stops plainly elsewhere, what was done kept.
 * Made-up fixtures and placeholder cookies only.
 */
class LastFmWeb406ContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private val cookies = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER"
    private val signInUa = "Mozilla/5.0 (Linux; Android 15; Pixel; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36"
    private val wanted = Track("src1", "The Downfall Of Us All", listOf("A Day To Remember"))

    private fun page(name: String) = javaClass.getResource("/lastfm/$name")!!.readText()
    private fun html(name: String, code: Int = 200, vararg h: Pair<String, String>) = text(page(name), code, "text/html; charset=utf-8", *h)
    private fun blocked() = html("blocked-406.html", 406, "Server" to "Varnish", "X-Served-By" to "cache-fixture", "Via" to "1.1 varnish")
    private fun signedIn() = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser",
        extra = mapOf(LastFmWebLove.COOKIES to cookies, LastFmWebLove.USER_AGENT to signInUa)))

    private suspend fun refused(block: suspend () -> Unit): Exception =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: Exception) { e }

    private val asked = ArrayList<String>()
    private fun reader(vararg pages: String) {
        val queue = ArrayDeque(pages.toList())
        LastFmWeb.pageReader = LastFmWeb.PageReader { url, _, _, ready ->
            asked += url
            val html = page(queue.removeFirst())
            assertTrue("the reader waits for this page", ready(html))
            LastFmWeb.Hidden(html, null)
        }
    }

    /** A page out of sight that answers each post with the next of [answers]; what it was asked goes to [posts]. */
    private val posts = ArrayList<Map<String, String>>()
    private val opened = ArrayList<String>()
    private fun writer(vararg answers: Pair<Int, String>, jar: String? = null) {
        val queue = ArrayDeque(answers.toList())
        LastFmWeb.pageWriter = LastFmWeb.PageWriter { url, c, ua, block ->
            opened += url
            assertTrue(c.startsWith("sessionid=SESSION-PLACEHOLDER")); assertEquals(signInUa, ua)
            block(object : LastFmWeb.HiddenPage {
                override suspend fun post(url: String, fields: Map<String, String>): LastFmWeb.Posted {
                    assertEquals("https://www.last.fm/user/fixtureuser/loved", url)
                    posts += fields
                    val (code, body) = queue.removeFirst()
                    return LastFmWeb.Posted(code, body)
                }
            })
            jar
        }
    }

    @Before fun on() { LastFmWeb.enabled = true; LastFmProvider.refusedBuildKey = null }
    @After fun off() {
        LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null
        LastFmWeb.pageReader = null; LastFmWeb.pageWriter = null
    }

    /** No page out of sight (the server, Desktop): one line says what the 406 was, then the plain stop. */
    @Test fun a406IsSaidAndStopsWhereNothingElseCanAsk() = runBlocking {
        signedIn()
        blocked()
        assertEquals("lastfm_web_refused(406)", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        next(); noMoreRequests()
        val line = env.logs.single { it.contains("HTTP 406") }
        val size = page("blocked-406.html").length
        assertEquals("[lastfm] web loved tracks GET: HTTP 406, $size chars, title \"406 Not Acceptable\", " +
            "firewall/check marks: Not Acceptable, Request blocked, Reference #, Varnish, server: Varnish, headers: Via, X-Served-By; " +
            "sent: cookies yes, ua Android WebView (Chrome/140), accept \"text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8\"", line)
        assertFalse(env.logs.toString(), env.logs.any { "PLACEHOLDER" in it })
    }

    /** Any other answer but a 2xx is said too (a 500 here). */
    @Test fun everyFailureIsSaid() = runBlocking {
        signedIn()
        text("<html><title>Oops</title></html>", 500)
        refused { lf.tracks(env, MusicProvider.LIKED_ID) }
        assertTrue(env.logs.toString(), env.logs.any { it.startsWith("[lastfm] web loved tracks GET: HTTP 500,") && it.contains("title \"Oops\"") })
    }

    /** A 406 on a list: read out of sight, the rest of it there, and the next reads there at once for a while. */
    @Test fun a406IsReadOutOfSightAndRemembered() = runBlocking {
        signedIn()
        blocked(); reader("loved-1.html", "loved-2.html", "loved-signed-in.html")
        assertEquals(4, lf.tracks(env, MusicProvider.LIKED_ID).size)
        next(); noMoreRequests()
        assertEquals(2, lf.tracks(env, MusicProvider.LIKED_ID).size)
        noMoreRequests()
        assertEquals(listOf("/user/fixtureuser/loved", "/user/fixtureuser/loved?page=2", "/user/fixtureuser/loved").map { LastFmWeb.SITE + it }, asked)
        // Later on, the app's own requests are tried again.
        LastFmWeb.clock = { LastFmWeb.BLOCK_REST_MS + 1 }
        LastFmWeb.wallClock = { System.currentTimeMillis() + LastFmWeb.LIMITED_MEMORY_MS + 1 }
        html("loved-signed-in.html")
        assertEquals(2, lf.tracks(env, MusicProvider.LIKED_ID).size)
        next(); noMoreRequests()
    }

    /** Android closed the page out of sight: opened once more after a pause; closed again: the plain message. */
    @Test fun aClosedPageIsOpenedOnceMore() = runBlocking {
        signedIn()
        blocked()
        var calls = 0
        LastFmWeb.pageReader = LastFmWeb.PageReader { _, _, _, _ ->
            if (++calls == 1) throw LastFmWeb.PageGone()
            LastFmWeb.Hidden(page("loved-signed-in.html"), null)
        }
        assertEquals(2, lf.tracks(env, MusicProvider.LIKED_ID).size)
        assertEquals(2, calls)
        assertEquals(listOf(LastFmWeb.RATE_PAUSE_MS, 2 * LastFmWeb.RATE_PAUSE_MS), pauses)
        LastFmWeb.pageReader = LastFmWeb.PageReader { _, _, _, _ -> throw LastFmWeb.PageGone() }
        assertEquals("web_page_crashed", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
    }

    /** A search refused with 406: asked out of sight; without a page there, a stop not retried. */
    @Test fun aSearchRefusedWith406() = runBlocking {
        signedIn()
        blocked(); reader("track-page.html")
        assertEquals(listOf("The Downfall of Us All"), lf.search(env, wanted).map { it.title })
        val r = next()
        assertEquals("/music/A+Day+To+Remember/_/The+Downfall+Of+Us+All", r.pathOnly())
        assertEquals("https://www.last.fm/music/A+Day+To+Remember/_/The+Downfall+Of+Us+All", asked.single())
        LastFmWeb.forgetRun(); LastFmWeb.pageReader = null
        blocked()
        val e = refused { lf.search(env, wanted) } as ProviderException
        assertEquals("lastfm_web_refused(406)", e.message); assertTrue(e.cause is NoRetry)
        next()
        assertTrue((refused { lf.search(env, wanted) } as ProviderException).cause is NoRetry)
        noMoreRequests()
    }

    /** Love refused with 406: the rest from the loved page out of sight, paced, with the page's own token. */
    @Test fun lovesRefusedWith406GoOutOfSight() = runBlocking {
        signedIn()
        val ts = (1..3).map { Track("t$it", "Song $it", listOf("Artist")) }
        json("""{"result": true}"""); blocked()
        writer(200 to """{"result": true}""", 200 to """{"result": true}""", jar = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-HIDDEN")
        lf.addTracks(env, MusicProvider.LIKED_ID, ts)
        next(); next(); noMoreRequests()
        assertEquals(listOf("https://www.last.fm/user/fixtureuser/loved"), opened)
        assertEquals(listOf("Song 2", "Song 3"), posts.map { it["track"] })
        assertTrue(posts.all { "csrfmiddlewaretoken" !in it && it["action"] == "love" && it["artist"] == "Artist" })
        // The gap, the pause after the 406, then the slower pace while the site limits.
        assertEquals(listOf(LastFmWebLove.GAP_MS, LastFmWeb.RATE_PAUSE_MS, LastFmWeb.RATE_PAUSE_MS, LastFmWeb.RATE_PAUSE_MS), pauses)
        assertTrue(lf.webCookies(env)!!.contains("csrftoken=CSRF-HIDDEN"))
        // The next loves go out of sight at once.
        posts.clear(); writer(200 to """{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, ts.take(1))
        noMoreRequests()
        assertEquals(1, posts.size)
    }

    /** Out of sight refused too (429): stopped, what was loved kept. */
    @Test fun outOfSightRefusedStopsKeepingWhatWasDone() = runBlocking {
        signedIn()
        val ts = (1..3).map { Track("t$it", "Song $it", listOf("Artist")) }
        blocked()
        // Refused out of sight: waited out and sent once more, refused again: stopped.
        writer(200 to """{"result": true}""", 429 to "", 429 to "")
        val e = refused { lf.addTracks(env, MusicProvider.LIKED_ID, ts) }
        assertTrue(e.toString(), e is AddsLimited)
        assertEquals(setOf("t2", "t3"), (e as AddsLimited).notAdded)
        assertEquals("lastfm_web_refused(429)", e.why)
        assertTrue(env.logs.toString(), env.logs.any { it.startsWith("[lastfm] web love POST (out of sight): HTTP 429,") })
        // The session stays.
        assertEquals(cookies, lf.webCookies(env))
    }

    /** No page out of sight: a 406 stops the adds, all of them left for the next run, the session kept. */
    @Test fun a406OnLoveWithoutAPageStops() = runBlocking {
        signedIn()
        val ts = (1..2).map { Track("t$it", "Song $it", listOf("Artist")) }
        blocked()
        val e = refused { lf.addTracks(env, MusicProvider.LIKED_ID, ts) }
        assertEquals(setOf("t1", "t2"), (e as AddsLimited).notAdded)
        next(); noMoreRequests()
        assertTrue(env.logs.toString(), env.logs.any { it.startsWith("[lastfm] web love POST: HTTP 406,") && it.contains("accept \"*/*\"") })
        assertEquals(cookies, lf.webCookies(env))
        // Unloving: the plain refusal.
        blocked()
        assertEquals("lastfm_web_refused(406)", refused { lf.removeTracks(env, MusicProvider.LIKED_ID, ts.take(1)) }.message)
    }

    /** A 403 on love, then 406 on the loved page read again: the site's limit, never the session's end. */
    @Test fun a406OnTheRefreshKeepsTheSession() = runBlocking {
        signedIn()
        json("{}", 403); blocked()
        refused { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("t1", "Song", listOf("Artist")))) }
        next(); next(); noMoreRequests()
        assertEquals(cookies, lf.webCookies(env))
    }

    /** What goes out: a browser's navigation for pages (the search from the site's home), an XHR's for love. */
    @Test fun theHeadersOfABrowser() = runBlocking {
        signedIn()
        text("", 404); html("search.html")
        lf.search(env, wanted)
        val r = next()
        assertEquals("/search/tracks", next().pathOnly())
        assertEquals("1", r.getHeader("Upgrade-Insecure-Requests"))
        assertEquals("navigate", r.getHeader("Sec-Fetch-Mode")); assertEquals("document", r.getHeader("Sec-Fetch-Dest"))
        assertEquals("same-origin", r.getHeader("Sec-Fetch-Site")); assertEquals("https://www.last.fm/", r.getHeader("Referer"))
        assertEquals(LastFmWeb.acceptLanguage(), r.getHeader("Accept-Language"))
        assertNull(r.getHeader("sec-ch-ua"))
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("t1", "Song", listOf("Artist"))))
        val l = next()
        assertEquals("*/*", l.getHeader("Accept")); assertEquals("cors", l.getHeader("Sec-Fetch-Mode")); assertEquals("XMLHttpRequest", l.getHeader("X-Requested-With"))
        assertEquals("it-IT,it;q=0.9,en-US;q=0.8,en;q=0.7", LastFmWeb.acceptLanguage(Locale.ITALY))
        assertEquals("en-US,en;q=0.9", LastFmWeb.acceptLanguage(Locale.US))
        assertEquals("ja,en-US;q=0.8,en;q=0.7", LastFmWeb.acceptLanguage(Locale.JAPANESE))
    }

    /** The keep-alive's 406: not renewed this time, with the whole line; the session stays. */
    @Test fun theKeepAlivesFailureIsSaid() = runBlocking {
        signedIn()
        blocked()
        val k = lf.keepAlive(env)!!
        assertEquals(KeepAlive.State.FAILED, k.state)
        assertTrue(k.problem, k.problem!!.contains("web keep-alive GET: HTTP 406") && k.problem!!.contains("server: Varnish"))
        assertEquals(cookies, lf.webCookies(env))
    }
}
