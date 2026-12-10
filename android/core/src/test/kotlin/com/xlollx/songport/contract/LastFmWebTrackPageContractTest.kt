package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LastFmWebLove
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * #2311: the real search page had no chart list, so matching asks the track's own page first
 * (its canonical address names the track), and reads a search page by its links to tracks.
 * Made-up fixtures only.
 */
class LastFmWebTrackPageContractTest : ContractTest() {
    private val lf = LastFmProvider()
    private fun page(name: String) = javaClass.getResource("/lastfm/$name")!!.readText()
    private fun signedIn() = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser",
        extra = mapOf(LastFmWebLove.COOKIES to "sessionid=SESSION-PLACEHOLDER; csrftoken=CSRF-PLACEHOLDER")))

    @Before fun on() { LastFmWeb.enabled = true }
    @After fun off() { LastFmWeb.enabled = false; LastFmWeb.pageReader = null }

    @Test fun theTrackPageNamesTheTrack() {
        val row = LastFmWeb.parseTrack(page("track-page.html")).rows.single()
        assertEquals(LastFmWeb.Row("The Downfall of Us All", "A Day to Remember", "https://www.last.fm/music/A+Day+to+Remember/_/The+Downfall+of+Us+All"), row)
        // Without the canonical link: og:url; without either: the header's title and artist link.
        val noCanonical = page("track-page.html").replace(Regex("<link rel=\"canonical\"[^>]*>"), "")
        assertEquals(row, LastFmWeb.parseTrack(noCanonical).rows.single())
        val headerOnly = noCanonical.replace(Regex("<meta property=\"og:url\"[^>]*>"), "")
        assertEquals(row, LastFmWeb.parseTrack(headerOnly).rows.single())
        for (bad in listOf("search.html", "challenge.html")) {
            try { LastFmWeb.parseTrack(page(bad)); fail(bad) } catch (_: LastFmWeb.NotAList) { }
        }
        // Last.fm's addresses: "+" for a space, the rest percent-encoded.
        assertEquals("/music/AC%2FDC/_/Rock+%26+Roll+Ain%27t+Noise+Pollution", LastFmWeb.trackPath("AC/DC", "Rock & Roll Ain't Noise Pollution"))
        assertEquals("/music/Mumford+%2B+Sons/_/Why%3F", LastFmWeb.trackPath("Mumford + Sons", "Why?"))
    }

    @Test fun aSearchPageReadByItsLinks() {
        val p = LastFmWeb.parseSearch(page("search-links.html"))
        assertEquals(listOf("Get Lucky", "Get Lucky (Radio Edit)", "Rock & Roll Ain't Noise Pollution"), p.rows.map { it.title })
        assertEquals(listOf("Daft Punk", "Daft Punk", "AC/DC"), p.rows.map { it.artist })
        assertEquals("https://www.last.fm/music/Daft+Punk/_/Get+Lucky+(Radio+Edit)", p.rows[1].url)
        val hint = LastFmWeb.structure(page("search-links.html").replace("/_/", "/x/"), "Daft Punk Get Lucky")
        assertTrue(hint, hint.startsWith("track links 0, classes: ") && hint.contains("search-results-tracks") && hint.endsWith("query in the page: yes"))
    }

    /** The track's page found: one request, the track as the site names it (the loved list's id). */
    @Test fun matchingAsksTheTrackPageFirst() = runBlocking {
        signedIn()
        text(page("track-page.html"), 200, "text/html; charset=utf-8")
        val found = lf.search(env, Track("s", "The Downfall Of Us All", listOf("A Day To Remember")))
        assertEquals(listOf("https://www.last.fm/music/A+Day+to+Remember/_/The+Downfall+of+Us+All"), found.map { it.id })
        assertEquals(listOf("A Day to Remember"), found.single().artists)
        assertEquals("/music/A+Day+To+Remember/_/The+Downfall+Of+Us+All", next().pathOnly())
        noMoreRequests()
    }

    /** A 406 is kept: the next run, the matching starts out of sight. */
    @Test fun a406IsRememberedAcrossRuns() = runBlocking {
        signedIn()
        text("<title>Last.fm - Rate Limited</title>", 406)
        LastFmWeb.pageReader = LastFmWeb.PageReader { _, _, _, _ -> LastFmWeb.Hidden(page("track-page.html"), null) }
        assertEquals(1, lf.search(env, Track("s", "The Downfall Of Us All", listOf("A Day To Remember"))).size)
        next()
        LastFmWeb.forgetRun()
        assertTrue(LastFmWeb.outOfSightFirst(env))
        assertEquals(1, lf.search(env, Track("s", "The Downfall Of Us All", listOf("A Day To Remember"))).size)
        noMoreRequests()
    }
}
