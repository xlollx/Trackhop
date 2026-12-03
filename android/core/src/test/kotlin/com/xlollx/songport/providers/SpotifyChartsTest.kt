package com.xlollx.songport.providers

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Spotify's own charts in the Charts source, with answers shaped like a capture of charts.spotify.com (made-up values). */
class SpotifyChartsTest {
    private val overview = """{"countryFilters":[{"code":"GLOBAL","readableName":"Global"},{"code":"IT","readableName":"Italy"},{"code":"DE","readableName":"Germany"}],
      "sections":[
        {"title":"Top songs","charts":[
          {"chartMetadata":{"uri":"spotify:chart:1","alias":"regional-it-daily","entityType":"TRACK","readableTitle":"Top Songs - Italy (Daily)","dimensions":{"country":"it","chartType":"regional","recurrence":"DAILY"}},"firstEntry":{}},
          {"chartMetadata":{"uri":"spotify:chart:2","alias":"regional-it-weekly","entityType":"TRACK","readableTitle":"Top Songs - Italy (Weekly)","dimensions":{"country":"it","chartType":"regional","recurrence":"WEEKLY"}}}]},
        {"title":"Viral","charts":[{"chartMetadata":{"alias":"viral-it-daily","entityType":"TRACK","readableTitle":"Viral 50 - Italy","dimensions":{"recurrence":"DAILY"}}}]},
        {"title":"Cities","charts":[{"chartMetadata":{"alias":"citytoptrack-milano-weekly","entityType":"TRACK","readableTitle":"Top Songs - Milano","dimensions":{"city":"Milano","recurrence":"WEEKLY"}}}]},
        {"title":"Albums","charts":[{"chartMetadata":{"alias":"album-global-weekly","entityType":"ALBUM","readableTitle":"Top Albums - Global (Weekly)"}},
          {"chartMetadata":{"alias":"regional-it-daily","entityType":"TRACK","readableTitle":"duplicate"}},{"chartMetadata":{"alias":"Bad Alias!","entityType":"TRACK"}}]}],
      "highlights":[]}"""

    private val chart = """{"countryFilters":[],"displayChart":{"date":"2030-05-02","chartMetadata":{"uri":"spotify:chart:1","alias":"regional-it-daily","entityType":"TRACK","readableTitle":"Top Songs - Italy (Daily)",
        "dimensions":{"latestDate":"2030-05-02","earliestDate":"2020-01-01","country":"it","chartType":"regional","recurrence":"DAILY","genre":"","city":""}},"description":"x"},
      "entries":[
        {"chartEntryData":{"currentRank":1,"previousRank":2,"peakRank":1,"appearancesOnChart":9,"entryStatus":"MOVED_UP"},"missingRequiredFields":false,
         "trackMetadata":{"trackName":"Paper Lanterns","trackUri":"spotify:track:4aBcD1","displayImageUri":"https://i.example/a.jpg","artists":[{"name":"Neon Harbour","spotifyUri":"spotify:artist:a1"},{"name":"Ölfa","spotifyUri":"spotify:artist:a2"}],"producers":[],"labels":[{"name":"L"}],"songWriters":[],"releaseDate":"2029-11-03T00:00:00Z"}},
        {"chartEntryData":{"currentRank":2},"missingRequiredFields":true,"trackMetadata":{"trackName":"Half Data","trackUri":"spotify:track:zzz9","artists":[]}},
        {"chartEntryData":{"currentRank":3},"missingRequiredFields":false,"trackMetadata":{"trackName":"Low Tide","trackUri":"spotify:track:9xYz","artists":[{"name":"Ölfa"}],"releaseDate":"2030-01-01T00:00:00Z"}},
        {"chartEntryData":{"currentRank":4},"missingRequiredFields":false,"trackMetadata":{"trackName":"Not a track","trackUri":"spotify:episode:e1","artists":[]}},
        {"chartEntryData":{"currentRank":5},"missingRequiredFields":false,"trackMetadata":{"trackName":"Low Tide","trackUri":"spotify:track:9xYz","artists":[]}}],
      "highlights":[],"chartNavigationFilters":[]}"""

    /** A fake charts.spotify.com: what it answers, and what was asked of it. */
    private class Fake(var onboarded: Boolean, var connected: Boolean = true) : SpotifyCharts.Reader {
        val asked = ArrayList<String>()
        var accepted = 0
        var overviewBody = ""; var chartBody = ""
        override fun available(ctx: Env) = connected
        override suspend fun overview(ctx: Env, country: String): String { asked += "overview/$country"; return overviewBody }
        override suspend fun chart(ctx: Env, alias: String): String { asked += "chart/$alias"; return chartBody }
        override suspend fun onboarded(ctx: Env): Boolean { asked += "onboarded"; return onboarded }
        override suspend fun accept(ctx: Env) { accepted++; asked += "accept"; onboarded = true }
    }

    private lateinit var env: ContractEnv
    private lateinit var fake: Fake
    private val countryBefore = ChartsProvider.country

    @Before fun setUp() {
        env = ContractEnv(); fake = Fake(onboarded = true).also { it.overviewBody = overview; it.chartBody = chart }
        SpotifyCharts.reader = fake; SpotifyCharts.forget(); ChartsProvider.forgetLists()
        ChartsProvider.country = { "it" }
    }

    @After fun tearDown() { SpotifyCharts.reader = null; SpotifyCharts.forget(); ChartsProvider.country = countryBefore; ChartsProvider.forgetLists() }

    @Test fun theOverviewGivesTheCountriesAndTheSongChartsOnce() {
        val o = SpotifyCharts.parseOverview(overview)
        assertEquals(listOf("GLOBAL" to "Global", "IT" to "Italy", "DE" to "Germany"), o.countries)
        // Daily and weekly top songs, viral, a city; the album chart, the duplicate and the odd alias are out.
        assertEquals(listOf("regional-it-daily", "regional-it-weekly", "viral-it-daily", "citytoptrack-milano-weekly"), o.charts.map { it.alias })
        assertEquals("WEEKLY", o.charts[3].recurrence)
        assertEquals("Milano", o.charts[3].city)
        assertEquals("Viral", o.charts[2].section)
    }

    @Test fun entriesAreSpotifyTracksByTheirUri() {
        val e = SpotifyCharts.parseChart(chart)
        assertEquals("Top Songs - Italy (Daily)", e.title)
        assertEquals("DAILY", e.recurrence)
        // The half-filled entry, the episode and the repeated song are left out; the order is the chart's.
        assertEquals(listOf("4aBcD1", "9xYz"), e.tracks.map { it.id })
        assertEquals(listOf("spotify:track:4aBcD1", "spotify:track:9xYz"), e.tracks.map { it.uri })
        assertEquals(listOf("Neon Harbour", "Ölfa"), e.tracks[0].artists)
        assertEquals("Paper Lanterns", e.tracks[0].title)
        assertEquals(2029, e.tracks[0].year)
    }

    @Test fun aChartRenewsDailyOrWeekly() {
        assertEquals(Schedule.WEEKLY, SpotifyCharts.scheduleFor("spchart:regional-it-weekly"))
        assertEquals(Schedule.DAILY, SpotifyCharts.scheduleFor("spchart:viral-it-daily"))
        assertEquals(Schedule.WEEKLY, SpotifyCharts.schedule("weekly"))
        assertEquals(Schedule.DAILY, SpotifyCharts.schedule(null, "regional-it-daily"))
        assertNull(SpotifyCharts.scheduleFor("apple:it"))
        assertNull(SpotifyCharts.scheduleFor(null))
    }

    @Test fun nothingIsListedUntilThePersonTurnsItOnAndAnAccountIsThere() = runBlocking {
        assertTrue(ChartsProvider.playlists(env).none { it.id.startsWith(SpotifyCharts.PREFIX) })
        SpotifyCharts.setEnabled(env, true)
        fake.connected = false
        assertTrue(ChartsProvider.playlists(env).none { it.id.startsWith(SpotifyCharts.PREFIX) })
        assertTrue(fake.asked.isEmpty())
    }

    @Test fun onceOnTheChartsOfTheCountryAndTheWorldAreListed() = runBlocking {
        SpotifyCharts.acceptTerms(env)
        val lists = ChartsProvider.playlists(env).filter { it.id.startsWith(SpotifyCharts.PREFIX) }
        assertEquals(listOf("spchart:regional-it-daily", "spchart:regional-it-weekly", "spchart:viral-it-daily", "spchart:citytoptrack-milano-weekly"), lists.map { it.id })
        assertEquals("charts_spotify_name(Top Songs - Italy (Daily))", lists[0].name)
        assertEquals("charts_spotify_name(Viral 50 - Italy)", lists[2].name)
        // The user's country (it, which the site has) and the world's, nothing more.
        assertEquals(setOf("overview/GLOBAL", "overview/IT"), fake.asked.toSet())
        assertTrue(ChartsProvider.canRead(env, "spchart:viral-it-daily"))
    }

    @Test fun theCountryIsTheOneChosenOtherwiseTheUsersOtherwiseTheWorld() = runBlocking {
        SpotifyCharts.acceptTerms(env)
        assertEquals("IT", SpotifyCharts.chosenCountry(env, "it"))
        // A country the site has no charts for: the world's.
        assertEquals("GLOBAL", SpotifyCharts.chosenCountry(env, "xx"))
        SpotifyCharts.setCountry(env, "de")
        assertEquals("DE", SpotifyCharts.chosenCountry(env, "it"))
        assertEquals(3, SpotifyCharts.countries(env).size)
    }

    @Test fun anAccountThatUsedTheSiteReadsTheChartWithoutAnyTerms() = runBlocking {
        SpotifyCharts.setEnabled(env, true)
        val t = ChartsProvider.tracks(env, "spchart:regional-it-daily")
        assertEquals(listOf("4aBcD1", "9xYz"), t.map { it.id })
        assertEquals(listOf("onboarded", "chart/regional-it-daily"), fake.asked)
        assertEquals(0, fake.accepted)
    }

    @Test fun theFirstVisitIsOnlyDoneAfterTheTermsWereAccepted() = runBlocking {
        fake.onboarded = false
        // Switched on without the terms (never done by the UI): the chart is not read, nothing is sent to the site.
        SpotifyCharts.setEnabled(env, true)
        try { ChartsProvider.tracks(env, "spchart:regional-it-daily"); fail() } catch (e: ProviderException) { assertEquals(SpotifyCharts.TERMS_NEEDED, e.code) }
        assertEquals(0, fake.accepted)
        assertTrue(fake.asked.none { it.startsWith("chart/") })
        // Declined: off, and the charts are not offered.
        SpotifyCharts.setEnabled(env, false)
        try { ChartsProvider.tracks(env, "spchart:regional-it-daily"); fail() } catch (e: ProviderException) { assertEquals(SpotifyCharts.TERMS_NEEDED, e.code) }
        assertFalse(SpotifyCharts.offered(env))
        // Agreed: the POST is sent once, then the chart is read; the next read does not send it again.
        SpotifyCharts.acceptTerms(env)
        assertEquals(2, ChartsProvider.tracks(env, "spchart:regional-it-daily").size)
        ChartsProvider.tracks(env, "spchart:regional-it-daily")
        assertEquals(1, fake.accepted)
    }

    @Test fun aChartIdIsOnlyAnAlias() = runBlocking {
        SpotifyCharts.acceptTerms(env)
        try { ChartsProvider.tracks(env, "spchart:../auth/v0/x"); fail() } catch (e: IllegalArgumentException) { }
        assertTrue(fake.asked.none { it.startsWith("chart/") })
    }

    @Test fun googlePlayHasNoReaderAndTheFullBuildHasOne() {
        val made = Fake(true)
        assertNull(SpotifyCharts.readerFor(builtIn = false) { made })
        assertEquals(made, SpotifyCharts.readerFor(builtIn = true) { made })
        // Without a reader the Charts source lists and reads none of them.
        SpotifyCharts.reader = null
        assertFalse(ChartsProvider.canRead(env, "spchart:regional-it-daily"))
        assertFalse(SpotifyCharts.offered(env))
        assertTrue(runBlocking { ChartsProvider.playlists(env) }.none { it.id.startsWith(SpotifyCharts.PREFIX) })
    }
}
