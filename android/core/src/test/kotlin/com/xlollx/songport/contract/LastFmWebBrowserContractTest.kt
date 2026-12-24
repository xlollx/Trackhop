package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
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

/**
 * #238: signed in on the last.fm website, the profile pages are asked as that browser asks them
 * (the session's cookies, its User-Agent, a browser's headers); a page that is not the list is said
 * in the log with what it was, and read once out of sight where the platform has a page reader.
 * Made-up fixtures and placeholder cookies only: no real page is fetched.
 */
class LastFmWebBrowserContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private val cookies = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER; lfmanon=0"
    private val signInUa = "Mozilla/5.0 (Linux; Android 15; Pixel; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36"
    private val engineUa = "Mozilla/5.0 (Linux; Android 15; Engine; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/141.0.0.0 Mobile Safari/537.36"

    private fun page(name: String) = javaClass.getResource("/lastfm/$name")!!.readText()
    private fun html(name: String, code: Int = 200, vararg headers: Pair<String, String>) = text(page(name), code, "text/html; charset=utf-8", *headers)
    private fun signedIn(ua: String? = signInUa) = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser",
        extra = mapOf(LastFmWebLove.COOKIES to cookies) + listOfNotNull(ua?.let { LastFmWebLove.USER_AGENT to it })))
    private fun noSession() = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))

    private suspend fun refused(block: suspend () -> Unit): ProviderException =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: ProviderException) { e }

    private class Asked(val url: String, val cookies: String?, val ua: String?, val ready: (String) -> Boolean)

    private fun reader(vararg pages: String?, asked: MutableList<Asked>, jar: String? = null) {
        val queue = ArrayDeque(pages.toList())
        LastFmWeb.pageReader = LastFmWeb.PageReader { url, c, ua, ready ->
            asked += Asked(url, c, ua, ready)
            queue.removeFirst()?.let { LastFmWeb.Hidden(page(it), jar) }
        }
    }

    @Before fun on() { LastFmWeb.enabled = true; LastFmProvider.refusedBuildKey = null }
    @After fun off() {
        LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null
        LastFmWeb.pageReader = null; LastFmWeb.browserUserAgent = { null }
    }

    /** With a web session: its cookies, the sign-in's User-Agent and a browser's headers; renewed cookies kept; no value logged. */
    @Test fun theSessionsCookiesAndBrowserGoWithThePages() = runBlocking {
        signedIn()
        LastFmWeb.browserUserAgent = { engineUa }
        html("loved-signed-in.html", 200, "Set-Cookie" to "csrftoken=CSRF-ROTATED; Path=/; Secure")
        val ts = lf.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(listOf("Get Lucky", "Teardrop"), ts.map { it.title })
        assertEquals(listOf("Daft Punk", "Massive Attack"), ts.map { it.artists.single() })
        val r = next()
        assertCall(r, "GET", "www.last.fm", "/user/fixtureuser/loved")
        assertEquals(cookies, r.getHeader("Cookie"))
        assertEquals(signInUa, r.getHeader("User-Agent"))
        assertTrue(r.getHeader("Accept")!!.startsWith("text/html,application/xhtml+xml"))
        assertTrue(r.getHeader("Accept-Language")!!.startsWith("en"))
        noMoreRequests()
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-ROTATED; lfmanon=0", lf.webCookies(env))
        assertFalse(env.logs.toString(), env.logs.any { "PLACEHOLDER" in it || "ROTATED" in it })
    }

    /** A session kept before the User-Agent was: the engine's own; the engine's too without a session, and no cookie. */
    @Test fun theEnginesUserAgentOtherwise() = runBlocking {
        signedIn(ua = null)
        LastFmWeb.browserUserAgent = { engineUa }
        html("loved-signed-in.html")
        lf.tracks(env, MusicProvider.LIKED_ID)
        next().let { assertEquals(engineUa, it.getHeader("User-Agent")); assertEquals(cookies, it.getHeader("Cookie")) }
        noSession()
        html("loved-signed-in.html")
        lf.tracks(env, MusicProvider.LIKED_ID)
        next().let { assertEquals(engineUa, it.getHeader("User-Agent")); assertNull(it.getHeader("Cookie")) }
        // Neither (the server, Desktop): the app's own name without a session, as before.
        LastFmWeb.browserUserAgent = { null }
        html("loved-signed-in.html")
        lf.tracks(env, MusicProvider.LIKED_ID)
        next().let { assertTrue(it.getHeader("User-Agent")!!.startsWith("Trackhop")); assertNull(it.getHeader("Cookie")) }
        noMoreRequests()
    }

    /** A browser check where a page reader is: the page read once out of sight, with the session; the list's next pages there too. */
    @Test fun aBrowserCheckIsReadOutOfSight() = runBlocking {
        signedIn()
        html("challenge.html")
        val asked = ArrayList<Asked>()
        reader("loved-1.html", "loved-2.html", asked = asked, jar = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-HIDDEN; cf_clearance=CLEAR")
        val ts = lf.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(listOf("Get Lucky", "Zitti e buoni", "Rock & Roll \"Live\"", "Teardrop"), ts.map { it.title })
        next(); noMoreRequests()
        assertEquals(listOf("https://www.last.fm/user/fixtureuser/loved", "https://www.last.fm/user/fixtureuser/loved?page=2"), asked.map { it.url })
        assertEquals(cookies, asked[0].cookies); assertEquals(signInUa, asked[0].ua)
        // The reader waits for the list, not for a check page.
        assertTrue(asked[0].ready(page("loved-signed-in.html")))
        assertFalse(asked[0].ready(page("challenge.html")))
        assertFalse(asked[0].ready(page("cf-challenge.html")))
        assertTrue(lf.webCookies(env)!!.contains("csrftoken=CSRF-HIDDEN"))
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web: loved tracks page 1: read in a page out of sight instead") })
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web loved tracks (2 page(s)) out of sight: 4 listed") })
        assertFalse(env.logs.toString(), env.logs.any { "PLACEHOLDER" in it || "HIDDEN" in it || "CLEAR" in it })
    }

    /** Cloudflare's check answers 403: a page that is not the list (read out of sight), not a refusal; a bare 403 stays one. */
    @Test fun aCheckAnswered403IsReadOutOfSight() = runBlocking {
        signedIn()
        val asked = ArrayList<Asked>()
        html("cf-challenge.html", 403); reader("loved-signed-in.html", asked = asked)
        assertEquals(2, lf.tracks(env, MusicProvider.LIKED_ID).size)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("page 1 is not the list: HTTP 403,") })
        text("", 403)
        assertEquals("lastfm_web_refused(403)", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        assertEquals(1, asked.size)
        next(); next(); noMoreRequests()
    }

    /** Not the list out of sight either, or no page from the reader: the plain stop. */
    @Test fun aCheckOutOfSightTooStops() = runBlocking {
        signedIn()
        val asked = ArrayList<Asked>()
        html("challenge.html"); reader("cf-challenge.html", null, asked = asked)
        assertEquals("lastfm_web_unreadable", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web: loved tracks (out of sight) page 1 is not the list: out of sight") && it.contains("cf-browser-verification") })
        assertTrue(env.logs.toString(), env.logs.any { it.contains("is not the list out of sight either: stopped") })
        html("challenge.html")
        assertEquals("lastfm_web_unreadable", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("could not be read out of sight: stopped") })
        assertEquals(2, asked.size)
        next(); next(); noMoreRequests()
    }

    /** No page reader (the server, Desktop): what the page was goes to the log, then the plain stop. */
    @Test fun theDiagnosticsLine() = runBlocking {
        signedIn()
        html("challenge.html")
        assertEquals("lastfm_web_unreadable", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        next(); noMoreRequests()
        val size = page("challenge.html").length
        val line = env.logs.single { it.contains("is not the list:") }
        assertEquals("[lastfm] web: loved tracks page 1 is not the list: HTTP 200, $size chars, title \"Client Challenge\", check-page markers: Client Challenge, cookies sent: yes", line)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web: loved tracks page 1 is not the list (a browser check?): stopped") })
        assertFalse(env.logs.toString(), env.logs.any { "PLACEHOLDER" in it })
        // Cloudflare's marks, the user's name in a title never written, no cookies without a session.
        val d = LastFmWeb.diagnostics(LastFmWeb.Fetched(403, "<title>FixtureUser's loved tracks</title>" + page("cf-challenge.html"), false), "fixtureuser")
        assertTrue(d, d.startsWith("HTTP 403, ") && d.contains("title \"<user>'s loved tracks\"") && d.contains("cookies sent: no"))
        assertTrue(d, d.contains("challenge-platform") && d.contains("cf-browser-verification") && d.contains("Just a moment..."))
    }

    /** More pages of loved tracks than are read: the ones read go on, with word that there are more, so that none past the stop looks like a love taken back. */
    @Test fun lovedPagesPastTheStopAreTold() = runBlocking {
        signedIn()
        LastFmWeb.maxLovedPages = 1
        try {
            html("loved-1.html")
            val read = lf.tracks(env, MusicProvider.LIKED_ID).size
            assertTrue(read > 0)
            assertFalse(lf.likedCount(env)!!.whole(read))
        } finally { LastFmWeb.maxLovedPages = LastFmWeb.MAX_LOVED_PAGES }
        // Read to the end, it says nothing.
        html("loved-1.html"); html("loved-2.html")
        lf.tracks(env, MusicProvider.LIKED_ID)
        assertNull(lf.likedCount(env))
    }

    /** The signed-in layout reads as the public one; a signed-in page that is not the user's list is never "nothing loved". */
    @Test fun theSignedInLayout() {
        val p = LastFmWeb.parse(page("loved-signed-in.html"), "fixtureuser")
        assertEquals(listOf("Get Lucky", "Teardrop"), p.rows.map { it.title })
        assertEquals("https://www.last.fm/music/Massive+Attack/_/Teardrop", p.rows[1].url)
        assertEquals(0, p.unreadable); assertEquals(1, p.lastPage)
        try { LastFmWeb.parse(page("signed-in-other.html"), "fixtureuser"); fail() } catch (_: LastFmWeb.NotAList) { }
        try { LastFmWeb.parse(page("cf-challenge.html"), "fixtureuser"); fail() } catch (_: LastFmWeb.NotAList) { }
        assertEquals(0, LastFmWeb.parse(page("no-loved.html"), "fixtureuser").rows.size)
        assertEquals(0, LastFmWeb.parse(page("no-loved.html").replace("no-data-message", "message").replace("/user/fixtureuser", "https://www.last.fm/user/FixtureUser/"), "fixtureuser").rows.size)
    }

    /** Love/unlove and the keep-alive go out as the same browser as the reads; the cookies the site rotates are kept. */
    @Test fun lovingUsesTheSameBrowser() = runBlocking {
        val t = listOf(com.xlollx.songport.model.Track("x", "Get Lucky", listOf("Daft Punk")))
        signedIn()
        LastFmWeb.browserUserAgent = { engineUa }
        json("""{"result": true}""", 200, "Set-Cookie" to "csrftoken=CSRF-ROTATED; Path=/; Secure")
        lf.addTracks(env, MusicProvider.LIKED_ID, t)
        next().let { assertEquals(signInUa, it.getHeader("User-Agent")); assertEquals(cookies, it.getHeader("Cookie")) }
        assertEquals("sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-ROTATED; lfmanon=0", lf.webCookies(env))
        text("<html>settings</html>", 200)
        lf.keepAlive(env)
        assertEquals(signInUa, next().getHeader("User-Agent"))
        // A session kept before its User-Agent was: the engine's; without an engine (server, Desktop): desktop Chrome.
        signedIn(ua = null)
        json("""{"result": true}""")
        lf.removeTracks(env, MusicProvider.LIKED_ID, t)
        assertEquals(engineUa, next().getHeader("User-Agent"))
        LastFmWeb.browserUserAgent = { null }
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, t)
        assertEquals(com.xlollx.songport.net.Http.DESKTOP_UA, next().getHeader("User-Agent"))
        noMoreRequests()
    }

    /** Signing in on the website keeps the page's User-Agent with the session; dropping the session drops it. */
    @Test fun theSignInsUserAgentIsKept() {
        lf.signInWeb(env, "fixtureuser", cookies, signInUa)
        assertEquals(signInUa, lf.webUserAgent(env))
        lf.forgetWebSession(env)
        assertNull(lf.webUserAgent(env))
        assertNull(env.tokens.get("lastfm")!!.extra[LastFmWebLove.USER_AGENT])
    }
}
