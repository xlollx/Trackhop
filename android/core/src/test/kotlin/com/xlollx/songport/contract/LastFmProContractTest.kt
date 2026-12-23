package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.LibreFmProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Listening
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * #134: since 1 December 2026 a Last.fm API key works only while its account has Last.fm Pro. The
 * refusal is said plainly (and the build's key is not asked again), and where the unofficial sources
 * are allowed the lists are read from the public profile pages instead ([LastFmWeb]). The pages are
 * made-up fixtures in Last.fm's chart-list layout (resources/lastfm): no real page is fetched.
 */
class LastFmProContractTest : ContractTest() {
    private val lf = LastFmProvider()

    private fun page(name: String) = javaClass.getResource("/lastfm/$name")!!.readText()
    private fun html(name: String, code: Int = 200) = text(page(name), code, "text/html; charset=utf-8")
    private fun user() = env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser"))
    private fun buildKey() = BuildDefaults.values.let { BuildDefaults.values = it + mapOf("LASTFM_API_KEY" to "LFKEY", "LASTFM_SHARED_SECRET" to "SECRET") }
    private fun ownKey() = env.store.updateSettings { it.copy(clientIds = it.clientIds + ("lastfm" to "MINE"), clientSecrets = it.clientSecrets + ("lastfm" to "S")) }

    private suspend fun refused(block: suspend () -> Unit): ProviderException =
        try { block(); fail("no refusal"); throw AssertionError() } catch (e: ProviderException) { e }

    @Before fun reset() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null }
    @After fun resetAfter() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null }

    // ---------------------------------------------------------------- the refused key

    @Test fun refusedCodesAndNotOthers() {
        for (code in listOf(10, 12, 26)) assertTrue("$code", LastFmProvider.refusesKey(code, 200))
        assertTrue(LastFmProvider.refusesKey(null, 403))
        // A wrong password, an ended session, the rate limit, a missing user: what they always were.
        for (code in listOf(4, 6, 9, 29)) assertFalse("$code", LastFmProvider.refusesKey(code, 403))
        assertFalse(LastFmProvider.refusesKey(null, 503))
        // Last.fm's answer to a key without Pro (09/12/2026), whatever code it carries.
        assertTrue(LastFmProvider.refusesKey(13, 200, "Pro Required - The owner of this API key must have an active Pro subscription to call this method"))
        assertFalse(LastFmProvider.refusesKey(6, 200, "User not found"))
    }

    /** Play: the build's key refused says Pro is needed, and is not asked again for the rest of the run. */
    @Test fun aRefusedBuildKeyIsSaidAndNotAskedAgain() = runBlocking {
        buildKey(); user()
        json("""{"error":10,"message":"Invalid API key - You must be granted a valid key by last.fm"}""", 403)
        val e = refused { lf.tracks(env, MusicProvider.LIKED_ID) }
        assertEquals("lastfm_key_needs_pro", e.message)
        assertEquals(LastFmProvider.REFUSED, e.code)
        next()
        assertEquals("lastfm_key_needs_pro", refused { lf.tracks(env, LastFmProvider.TOP_MONTH_ID) }.message)
        assertEquals("lastfm_key_needs_pro", refused { lf.listening(env, Listening.Period.MONTH) }.message)
        noMoreRequests()
        assertTrue(env.logs.any { it.contains("build's API key was refused (error 10, HTTP 403)") })
    }

    /** An HTTP 403 that is not JSON (and names no other error) is a refusal too. */
    @Test fun aBare403IsARefusal() = runBlocking {
        buildKey(); user()
        text("<html>Forbidden</html>", 403)
        assertEquals("lastfm_key_needs_pro", refused { lf.tracks(env, MusicProvider.RECENT_ID) }.message)
    }

    /** The user's own key is asked again each time: they may have just taken Pro. */
    @Test fun aRefusedOwnKeyIsAskedAgain() = runBlocking {
        ownKey(); user()
        json("""{"error":26,"message":"Suspended API key"}""", 403)
        json("""{"lovedtracks":{"track":[],"@attr":{"totalPages":"0"}}}""")
        assertEquals("lastfm_key_needs_pro", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        assertEquals(emptyList<Track>(), lf.tracks(env, MusicProvider.LIKED_ID))
        assertEquals("MINE", next().query("api_key")); assertEquals("MINE", next().query("api_key"))
    }

    /** Loving with a refused key: the same message, from the signed call. */
    @Test fun aRefusedKeyOnLoving() = runBlocking {
        buildKey()
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser", extra = mapOf("sk" to "SK1")))
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        assertEquals("lastfm_key_needs_pro", refused { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "b", listOf("c")))) }.message)
    }

    /** Libre.fm takes any key: its errors stay as it says them. */
    @Test fun libreFmIsUntouched() = runBlocking {
        val libre = LibreFmProvider()
        env.tokens.set("librefm", Tokens("fixtureuser", userName = "fixtureuser"))
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        assertEquals("Libre.fm: Invalid API key", refused { libre.tracks(env, MusicProvider.LIKED_ID) }.message)
    }

    // ---------------------------------------------------------------- the public pages

    @Test fun withoutWebNoKeyIsNotConfigured() {
        assertFalse(lf.isConfigured(env))
        assertEquals("provider_note_lastfm", lf.noteName)
        LastFmWeb.enabled = true
        assertTrue(lf.isConfigured(env))
        assertFalse(lf.hasKey(env))
        assertEquals("provider_note_lastfm_web", lf.noteName)
    }

    @Test fun lovedReadFromThePublicPagesWithoutAKey() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("loved-1.html"); html("loved-2.html")
        val ts = lf.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(listOf("Get Lucky", "Zitti e buoni", "Rock & Roll \"Live\"", "Teardrop"), ts.map { it.title })
        assertEquals(listOf("Daft Punk", "Måneskin", "Led Zeppelin", "Massive Attack"), ts.map { it.artists.single() })
        // The same id the API gives a track without a MusicBrainz id: its page.
        assertEquals("https://www.last.fm/music/Daft+Punk/_/Get+Lucky", ts[0].id)
        val first = next()
        assertCall(first, "GET", "www.last.fm", "/user/fixtureuser/loved")
        assertTrue(first.getHeader("User-Agent")!!.startsWith("Trackhop"))
        val second = next()
        assertEquals("/user/fixtureuser/loved", second.pathOnly()); assertEquals("2", second.query("page"))
        noMoreRequests()
        assertEquals(listOf(LastFmWeb.PAGE_GAP_MS), pauses)
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web loved tracks (2 page(s)): 4 listed, 1 unreadable") })
    }

    /** The row of loved-1.html no name can be read from: the list comes back without it, and says so. */
    @Test fun aRowThatCouldNotBeReadIsSaidAsLeftOut() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("loved-1.html"); html("loved-2.html")
        assertEquals(4, lf.tracks(env, MusicProvider.LIKED_ID).size)
        assertEquals(1, lf.leftOut(MusicProvider.LIKED_ID))
        // A list read whole says none.
        html("top-tracks.html")
        lf.tracks(env, LastFmProvider.TOP_MONTH_ID)
        assertEquals(0, lf.leftOut(LastFmProvider.TOP_MONTH_ID))
    }

    /** Three pages named, the second comes back with no row: the list stops there, short of two pages. */
    @Test fun aPageInTheMiddleWithNoRowsLeavesTheListShort() = runBlocking {
        LastFmWeb.enabled = true; user()
        val three = """<li class="pagination-page"><a href="?page=3">3</a></li></ul>"""
        text(page("loved-1.html").replace("</ul>", three), 200, "text/html; charset=utf-8")
        text(page("loved-2.html").replace(Regex("<tbody>.*</tbody>", RegexOption.DOT_MATCHES_ALL), "<tbody></tbody>").replace("</ul>", three), 200, "text/html; charset=utf-8")
        val ts = lf.tracks(env, MusicProvider.LIKED_ID)
        assertEquals(3, ts.size)
        // The row not read on the first page, and two pages of four rows as the first one showed.
        assertEquals(1 + 2 * 4, lf.leftOut(MusicProvider.LIKED_ID))
        assertTrue(env.logs.toString(), env.logs.any { it.contains("page 2 of 3 gave no row") })
    }

    /**
     * The review of 22/12: a Mirror from the loved tracks read on the public pages, one row not read.
     * The song of that row is on the target: it stays, and the run says the list came short.
     */
    @Test fun aMirrorFromALovedListWithARowNotReadRemovesNothing() = runBlocking {
        LastFmWeb.enabled = true; user()
        val target = com.xlollx.songport.sync.MemoryService("mdst")
        com.xlollx.songport.providers.Providers.testDoubles = listOf(lf, target)
        try {
            fun song(id: String, title: String, artist: String) = Track(id = id, title = title, artists = listOf(artist))
            target.lists["t"] = mutableListOf(
                song("d1", "Get Lucky", "Daft Punk"), song("d2", "Zitti e buoni", "Måneskin"), song("d3", "Rock & Roll \"Live\"", "Led Zeppelin"),
                song("d4", "Teardrop", "Massive Attack"), song("d5", "The one whose row was not read", "Someone"),
            )
            val job = com.xlollx.songport.model.SyncJob(
                id = "loved", name = "Loved", source = com.xlollx.songport.model.PlaylistRef("lastfm", MusicProvider.LIKED_ID, "Loved"),
                target = com.xlollx.songport.model.PlaylistRef("mdst", "t", "t"), mirrorRemovals = true,
            ).also { env.store.upsertJob(it) }
            html("loved-1.html"); html("loved-2.html")
            val r = com.xlollx.songport.sync.SyncEngine(env).run(job)
            assertEquals(r.error, true, r.ok)
            assertEquals(r.notes.toString(), true, "error_listed_short(Last.fm,4,5)" in r.notes)
            assertEquals(5, target.lists["t"]!!.size)
        } finally {
            com.xlollx.songport.providers.Providers.testDoubles = emptyList()
        }
    }

    @Test fun recentSkipsNowPlayingAndRepeats() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("recent.html")
        assertEquals(listOf("Get Lucky", "Teardrop"), lf.tracks(env, MusicProvider.RECENT_ID).map { it.title })
        assertEquals("/user/fixtureuser/library", next().pathOnly())
    }

    @Test fun topOfTheMonthAndTheWrapped() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("top-tracks.html")
        assertEquals(listOf("Teardrop", "Get Lucky"), lf.tracks(env, LastFmProvider.TOP_MONTH_ID).map { it.title })
        val r = next()
        assertEquals("/user/fixtureuser/library/tracks", r.pathOnly()); assertEquals("LAST_30_DAYS", r.query("date_preset"))
        html("top-tracks.html"); html("top-artists.html")
        val w = lf.listening(env, Listening.Period.YEAR)
        assertEquals(listOf(1234, 56), w.tracks.map { it.plays })
        assertEquals(listOf(Listening.ArtistPlays("Massive Attack", 2001), Listening.ArtistPlays("Daft Punk", 99)), w.artists)
        assertEquals("LAST_365_DAYS", next().query("date_preset"))
        assertEquals("/user/fixtureuser/library/artists", next().pathOnly())
    }

    /**
     * 16/12: the library page's rows were counted and none was read ("0 listed, 49 unreadable"): the
     * name cell's first link carried no name. A row is read by the track's own data attributes and
     * its link to the track, wherever they are; the name cell's text is the last resort.
     */
    @Test fun topTracksAreReadWhateverTheNameCellHolds() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("top-tracks-rows.html")
        val ts = lf.tracks(env, LastFmProvider.TOP_MONTH_ID)
        assertEquals(listOf("Teardrop", "Get Lucky (feat. Pharrell Williams & Nile Rodgers)", "Numb"), ts.map { it.title })
        assertEquals(listOf("Massive Attack", "Daft Punk", "Linkin Park"), ts.map { it.artists.single() })
        // The track's page is its id, as on the loved list: never the user's library address.
        assertEquals(
            listOf("https://www.last.fm/music/Massive+Attack/_/Teardrop", "https://www.last.fm/music/Daft+Punk/_/Get+Lucky+(feat.+Pharrell+Williams+%26+Nile+Rodgers)", "https://www.last.fm/music/Linkin+Park/_/Numb"),
            ts.map { it.id },
        )
        assertTrue(env.logs.toString(), env.logs.any { it.contains("web top tracks page 1: 3 rows found, 3 read") })
        html("top-tracks-rows.html"); html("top-artists.html")
        assertEquals(listOf(1234, 56, 7), lf.listening(env, Listening.Period.YEAR).tracks.map { it.plays })
    }

    /** Rows found and none read: said with the row's shape (its cells' classes, its attributes' names), never what they hold. */
    @Test fun rowsThatCannotBeReadAreSaidWithTheirShape() {
        val html = """<table class="chartlist"><tbody><tr class="chartlist-row" data-secret-thing="private"><td class="chartlist-name"><span class="name-x">?</span></td>""" +
            """<td class="chartlist-artist"><b>someone</b></td></tr></tbody></table>"""
        val p = LastFmWeb.parse(html, "fixtureuser")
        assertEquals(0, p.rows.size)
        assertEquals(1, p.unreadable)
        val shape = p.shape!!
        assertTrue(shape, shape.contains("chartlist-name") && shape.contains("data-secret-thing"))
        assertFalse(shape, shape.contains("private") || shape.contains("someone"))
    }

    @Test fun nothingLovedYetIsAnEmptyList() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("no-loved.html")
        assertEquals(emptyList<Track>(), lf.tracks(env, MusicProvider.LIKED_ID))
    }

    /** A browser check instead of the list (what the site answered a datacenter on 9/12/2026): a clear stop. */
    @Test fun aBrowserCheckIsAClearStop() = runBlocking {
        LastFmWeb.enabled = true; user()
        html("challenge.html")
        assertEquals("lastfm_web_unreadable", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        next(); noMoreRequests()
    }

    @Test fun aRateLimitOrRefusalStopsAtOnce() = runBlocking {
        LastFmWeb.enabled = true; user()
        text("", 429, "text/html", "Retry-After" to "1")
        assertEquals("lastfm_web_refused(429)", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        next(); noMoreRequests()
        html("loved-1.html"); text("", 403)
        assertEquals("lastfm_web_refused(403)", refused { lf.tracks(env, MusicProvider.LIKED_ID) }.message)
        next(); next(); noMoreRequests()
    }

    @Test fun thePageCapHolds() = runBlocking {
        LastFmWeb.enabled = true; user()
        // Every page says there are 999: only MAX_LOVED_PAGES are read (the loved list is read whole, up to 10,000).
        val many = page("loved-1.html").replace("?page=2", "?page=999")
        repeat(LastFmWeb.MAX_LOVED_PAGES) { text(many, 200) }
        assertEquals(3 * LastFmWeb.MAX_LOVED_PAGES, lf.tracks(env, MusicProvider.LIKED_ID).size)
        repeat(LastFmWeb.MAX_LOVED_PAGES) { next() }
        noMoreRequests()
    }

    @Test fun signingInWithTheNameOnlyChecksThePublicProfile() = runBlocking {
        LastFmWeb.enabled = true
        html("no-loved.html")
        lf.login(env, "", " fixtureuser ", "")
        assertEquals("fixtureuser", env.tokens.get("lastfm")!!.userName)
        assertCall(next(), "GET", "www.last.fm", "/user/fixtureuser")
        text("<html>Page not found</html>", 404)
        assertEquals("lastfm_web_no_user(nobody)", refused { lf.login(env, "", "nobody", "") }.message)
    }

    /** The key refused on the way: the reads go on from the public pages, the build's key is not asked again. */
    @Test fun aRefusedKeyFallsBackToThePages() = runBlocking {
        LastFmWeb.enabled = true; buildKey(); user()
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        html("recent.html")
        assertEquals(2, lf.tracks(env, MusicProvider.RECENT_ID).size)
        assertEquals("ws.audioscrobbler.com", next().host()); assertEquals("www.last.fm", next().host())
        html("recent.html")
        lf.tracks(env, MusicProvider.RECENT_ID)
        assertEquals("www.last.fm", next().host())
        noMoreRequests()
        assertTrue(lf.readsFromWeb(env))
    }

    /** Signing in by name when the key is refused: the profile is checked on the site instead. */
    @Test fun aRefusedKeyAtSignInUsesThePages() = runBlocking {
        LastFmWeb.enabled = true; buildKey()
        json("""{"error":10,"message":"Invalid API key"}""", 403)
        html("no-loved.html")
        lf.login(env, "", "fixtureuser", "")
        assertEquals("fixtureuser", env.tokens.get("lastfm")!!.userName)
    }

    /** Writes never go to the pages: without a working key they say what is needed, without a request. */
    @Test fun writesStayWithTheKey() = runBlocking {
        LastFmWeb.enabled = true
        env.tokens.set("lastfm", Tokens("fixtureuser", userName = "fixtureuser", extra = mapOf("sk" to "SK1")))
        assertEquals("lastfm_web_readonly", refused { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "b", listOf("c")))) }.message)
        assertEquals("lastfm_web_readonly", refused { lf.removeTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "b", listOf("c")))) }.message)
        assertEquals("lastfm_web_readonly", refused { lf.login(env, "", "fixtureuser", "hunter2") }.message)
        buildKey(); LastFmProvider.refusedBuildKey = "LFKEY"
        assertEquals("lastfm_key_needs_pro lastfm_key_needs_pro_web", refused { lf.addTracks(env, MusicProvider.LIKED_ID, listOf(Track("a", "b", listOf("c")))) }.message)
        noMoreRequests()
    }

    @Test fun parseCountsWhatItCannotRead() {
        val p = LastFmWeb.parse(page("loved-1.html"), "fixtureuser")
        assertEquals(3, p.rows.size); assertEquals(1, p.unreadable); assertEquals(2, p.lastPage)
        try { LastFmWeb.parse(page("challenge.html"), "fixtureuser"); fail() } catch (_: LastFmWeb.NotAList) { }
        assertEquals("LAST_180_DAYS", LastFmWeb.datePreset(Listening.lastFmPeriod(Listening.Period.HALF_YEAR)!!))
    }
}
