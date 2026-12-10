package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.AddsLimited
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * #239: with the API key refused (Last.fm Pro since 1 December 2026), matching and the review's
 * search use the site's own search page, gently, and the refusal is not asked again for every
 * search. The pages are made-up fixtures in the site's chart-list layout: nothing real is fetched.
 */
class LastFmWebSearchContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private val cookies = "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER"
    private val wanted = Track("src1", "The Downfall Of Us All", listOf("A Day To Remember"))
    private val proRefusal = """{"error":33,"message":"Pro Required - The owner of this API key must have an active Pro subscription to call this method"}"""

    private fun page(name: String) = javaClass.getResource("/lastfm/$name")!!.readText()
    private fun html(name: String) = text(page(name), 200, "text/html; charset=utf-8")
    private fun signedIn() = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser", extra = mapOf(LastFmWebLove.COOKIES to cookies)))
    /** The track's page the matching asks first: not on the site here, so the search page follows. */
    private fun noTrackPage() = text("<html><title>Page not found</title></html>", 404)
    private fun ownKey() = env.store.updateSettings { it.copy(clientIds = it.clientIds + ("lastfm" to "MINE"), clientSecrets = it.clientSecrets + ("lastfm" to "S")) }

    private suspend fun refused(block: suspend () -> Unit): Exception =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: Exception) { e }

    @Before fun on() { LastFmWeb.enabled = true; LastFmProvider.refusedBuildKey = null }
    @After fun off() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null }

    @Test fun theSearchPageIsParsed() {
        val p = LastFmWeb.parseSearch(page("search.html"))
        assertEquals(listOf("The Downfall of Us All", "The Downfall of Us All (Live)", "The Downfall of Us All & More"), p.rows.map { it.title })
        assertEquals(listOf("A Day to Remember", "A Day to Remember", "Fixture Covers"), p.rows.map { it.artist })
        assertEquals("https://www.last.fm/music/A+Day+to+Remember/_/The+Downfall+of+Us+All", p.rows[0].url)
        assertEquals(1, p.unreadable)
        // Page 1 only, whatever the pagination says.
        assertEquals(1, p.lastPage)
        assertEquals(emptyList<LastFmWeb.Row>(), LastFmWeb.parseSearch(page("search-empty.html")).rows)
        for (bad in listOf("challenge.html", "cf-challenge.html")) {
            try { LastFmWeb.parseSearch(page(bad)); fail(bad) } catch (_: LastFmWeb.NotAList) { }
        }
        // A page that neither lists results nor says there are none is not taken for "nothing found".
        try { LastFmWeb.parseSearch("<html><title>Last.fm</title><body>Something else</body></html>"); fail() } catch (_: LastFmWeb.NotAList) { }
    }

    /** The user's own key refused (the log of 2.3.8): the site's search instead, and the key not asked again. */
    @Test fun aRefusedKeySearchesOnTheWebsiteAndIsNotAskedAgain() = runBlocking {
        ownKey(); signedIn()
        json(proRefusal, 403)
        noTrackPage(); html("search.html")
        val found = lf.search(env, wanted)
        assertEquals(listOf("The Downfall of Us All", "The Downfall of Us All (Live)", "The Downfall of Us All & More"), found.map { it.title })
        // The id the loved list gives the same track: its page.
        assertEquals("https://www.last.fm/music/A+Day+to+Remember/_/The+Downfall+of+Us+All", found[0].id)
        assertEquals(listOf("A Day to Remember"), found[0].artists)
        assertEquals("ws.audioscrobbler.com", next().host())
        // The track's page first (none here), then the search.
        assertEquals("/music/A+Day+To+Remember/_/The+Downfall+Of+Us+All", next().pathOnly())
        val r = next()
        assertCall(r, "GET", "www.last.fm", "/search/tracks")
        assertEquals("A Day To Remember The Downfall Of Us All", r.query("q"))
        assertEquals(null, r.query("page"))
        assertEquals(cookies, r.getHeader("Cookie"))
        // The next searches go to the site at once: the refused key is not asked again.
        noTrackPage(); html("search-empty.html")
        assertEquals(emptyList<Track>(), lf.search(env, Track("src2", "Nothing", listOf("Nobody"))))
        assertEquals("www.last.fm", next().host()); assertEquals("www.last.fm", next().host())
        noMoreRequests()
        assertEquals(1, env.logs.count { it.contains("API key was refused") })
        assertTrue(env.logs.toString(), env.logs.any { it.contains("searching on the website instead") })
        // One search a second at most.
        assertEquals(List(3) { LastFmWeb.PAGE_GAP_MS }, pauses)
        // A new sign-in asks the key again.
        assertTrue(lf.keyKnownRefused(env))
        json("""{"user":{"name":"fixtureuser"}}""")
        lf.login(env, "", "fixtureuser", "")
        assertEquals("ws.audioscrobbler.com", next().host())
    }

    /** The track found is loved with the site's spelling of its names. */
    @Test fun aFoundTrackIsLovedAsTheSiteNamesIt() = runBlocking {
        signedIn()
        noTrackPage(); html("search.html")
        val hit = lf.search(env, wanted).first()
        json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, listOf(hit))
        next(); assertEquals("/search/tracks", next().pathOnly())
        val love = next()
        assertEquals("The Downfall of Us All", love.form()["track"]); assertEquals("A Day to Remember", love.form()["artist"])
    }

    /** The build's key refused: the same, and the build's key stays refused for the run. */
    @Test fun aRefusedBuildKeySearchesOnTheWebsite() = runBlocking {
        BuildDefaults.values = mapOf("LASTFM_API_KEY" to "LFKEY", "LASTFM_SHARED_SECRET" to "SECRET")
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        noTrackPage(); html("search.html"); noTrackPage(); html("search.html")
        assertEquals(3, lf.search(env, wanted).size)
        assertEquals(3, lf.search(env, wanted).size)
        assertEquals("ws.audioscrobbler.com", next().host())
        repeat(4) { assertEquals("www.last.fm", next().host()) }
        noMoreRequests()
    }

    /** A 429 (or 403) stops: said plainly, not to be retried by the sync, and no search asked of the site for a while. */
    @Test fun aRefusedSearchStopsAndIsNotRetried() = runBlocking {
        signedIn()
        text("", 429, "text/html", "Retry-After" to "1")
        val e = refused { lf.search(env, wanted) } as ProviderException
        assertEquals("lastfm_web_refused(429)", e.message)
        assertTrue(e.cause is NoRetry)
        next()
        val again = refused { lf.search(env, wanted) } as ProviderException
        assertEquals("lastfm_web_refused(429)", again.message); assertTrue(again.cause is NoRetry)
        noMoreRequests()
        // Rested long enough: the site is asked again.
        LastFmWeb.clock = { LastFmWeb.SEARCH_REST_MS + 1 }
        noTrackPage(); html("search-empty.html")
        assertEquals(emptyList<Track>(), lf.search(env, wanted))
        next(); next(); noMoreRequests()
    }

    @Test fun aForbiddenSearchStopsToo() = runBlocking {
        signedIn()
        text("<html>Forbidden</html>", 403)
        val e = refused { lf.search(env, wanted) } as ProviderException
        assertEquals("lastfm_web_refused(403)", e.message); assertTrue(e.cause is NoRetry)
        next(); noMoreRequests()
    }

    /** A browser check instead of the results, and no page out of sight here: a plain stop, not "not found". */
    @Test fun aBrowserCheckIsNotNotFound() = runBlocking {
        signedIn()
        html("challenge.html")
        val e = refused { lf.search(env, wanted) } as ProviderException
        assertEquals("lastfm_web_unreadable", e.message); assertTrue(e.cause is NoRetry)
    }

    /** Store builds: the API only, the refusal said as before and asked again each time. */
    @Test fun storeBuildsKeepToTheApi() = runBlocking {
        LastFmWeb.enabled = false
        ownKey(); signedIn()
        json(proRefusal, 403); json(proRefusal, 403)
        assertEquals("lastfm_key_needs_pro", refused { lf.search(env, wanted) }.message)
        assertEquals("lastfm_key_needs_pro", refused { lf.search(env, wanted) }.message)
        assertEquals("ws.audioscrobbler.com", next().host()); assertEquals("ws.audioscrobbler.com", next().host())
        noMoreRequests()
    }

    /** Loving ~2000 tracks in a sync's blocks: paced across blocks; a 429 stops with what was loved kept. */
    @Test fun lovesArePacedAndA429KeepsWhatWasDone() = runBlocking {
        signedIn()
        val ts = (1..3).map { Track("t$it", "Song $it", listOf("Artist")) }
        json("""{"result": true}"""); json("""{"result": true}""")
        lf.addTracks(env, MusicProvider.LIKED_ID, ts.take(2))
        json("""{"result": true}"""); text("", 429, "text/html")
        val e = refused { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(ts[2], Track("t4", "Song 4", listOf("Artist")), Track("t5", "Song 5", listOf("Artist")))) }
        assertTrue(e.toString(), e is AddsLimited)
        assertEquals(setOf("t4", "t5"), (e as AddsLimited).notAdded)
        assertEquals("lastfm_web_refused(429)", e.why)
        repeat(4) { next() }
        noMoreRequests()
        // A gap before every write but the first, the first of the second block too.
        assertEquals(List(3) { LastFmWebLove.GAP_MS }, pauses)
        // The first write refused: the plain message, nothing loved.
        pauses.clear()
        text("", 429, "text/html")
        assertEquals("lastfm_web_refused(429)", refused { lf.addTracks(env, MusicProvider.LIKED_ID, ts) }.message)
        next(); noMoreRequests()
    }
}
