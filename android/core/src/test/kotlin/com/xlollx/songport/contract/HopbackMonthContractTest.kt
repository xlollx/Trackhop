package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.platform.BuildDefaults
import com.xlollx.songport.providers.LastFmProvider
import com.xlollx.songport.providers.LastFmWeb
import com.xlollx.songport.providers.ListenBrainzProvider
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Listening.Period
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A month next to the one before: only where the service counts every play of both, never worked out from a ranking; and the songs kept of a Hopback. */
class HopbackMonthContractTest : ContractTest() {
    private val service = Wrapped.Service("x", "X")
    private fun saved(r: Listening.Report, p: Period, at: Long = 1_000) = Wrapped.fromListening(r, service, p, 2026, at)

    @Before fun start() { LastFmWeb.enabled = false; LastFmProvider.refusedBuildKey = null; BuildDefaults.values = mapOf("LASTFM_API_KEY" to "LFKEY") }
    @After fun stop() { LastFmProvider.refusedBuildKey = null }

    private fun lastFm(before: String?, period: Period): Listening.Report = runBlocking {
        env.tokens.set("lastfm", Tokens("rj", userName = "rj"))
        json("""{"toptracks":{"track":[{"name":"One","playcount":"9","artist":{"name":"A"}},{"name":"Two","playcount":"4","artist":{"name":"B"}}],"@attr":{"total":"210"}}}""")
        json("""{"topartists":{"artist":[{"name":"A","playcount":"9"}],"@attr":{"total":"80"}}}""")
        json("""{"recenttracks":{"track":[],"@attr":{"total":"1234"}}}""")
        json("""{"weeklyartistchart":{"artist":[{"name":"C","playcount":"3"},{"name":"D","playcount":"30"}]}}""")
        if (period == Period.MONTH) json(before ?: """{"error":6,"message":"No such thing"}""")
        LastFmProvider().listening(env, period)
    }

    @Test fun lastFmCountsTheMonthBeforeTheSameWay() {
        val r = lastFm("""{"recenttracks":{"track":[],"@attr":{"total":"1100"}}}""", Period.MONTH)
        val asked = (1..5).map { next() }
        assertEquals(listOf("user.gettoptracks", "user.gettopartists", "user.getrecenttracks", "user.getweeklyartistchart", "user.getrecenttracks"), asked.map { it.query("method") })
        val month = 30 * 86_400L
        assertEquals("the month before ends where the month starts", asked[2].query("from"), asked[4].query("to"))
        assertEquals(month, asked[4].query("to")!!.toLong() - asked[4].query("from")!!.toLong())
        assertEquals(HopbackMonth.Change(1234, 1100, "D"), HopbackMonth.change(saved(r, Period.MONTH)))
        assertEquals(134, HopbackMonth.change(saved(r, Period.MONTH))!!.more)
    }

    @Test fun nothingIsSaidOfAMonthBeforeThatWasNotToldOrIsEmpty() {
        assertNull(HopbackMonth.change(saved(lastFm("""{"recenttracks":{"track":[],"@attr":{"total":"0"}}}""", Period.MONTH), Period.MONTH)))
        val refused = saved(lastFm(null, Period.MONTH), Period.MONTH)
        assertEquals("the Hopback stands without", 1234, refused.plays)
        assertNull(HopbackMonth.change(refused))
    }

    @Test fun onlyAMonthIsComparedAndNothingMoreIsAskedForAYear() {
        val r = lastFm(null, Period.YEAR)
        repeat(4) { next() }
        noMoreRequests()
        assertNull(HopbackMonth.change(saved(r, Period.YEAR)))
    }

    private fun day(date: String, n: Int) = """{"from_ts":${java.time.LocalDate.parse(date).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()},"listen_count":$n,"time_range":"x","to_ts":0}"""
    private fun listenBrainz(activity: String, code: Int = 200): Listening.Report = runBlocking {
        env.tokens.set("listenbrainz", Tokens("rj", userName = "rj"))
        json("""{"payload":{"recordings":[{"track_name":"One","artist_name":"A","listen_count":7}],"total_recording_count":1}}""")
        json("""{"payload":{"artists":[{"artist_name":"A","listen_count":7}],"total_artist_count":1}}""")
        json(activity, code)
        ListenBrainzProvider().listening(env, Period.MONTH)
    }

    @Test fun listenBrainzTellsTheDaysOfBothMonths() {
        // Its "month": the days of the previous calendar month and of the one before it, across a year's end too.
        val r = listenBrainz("""{"payload":{"listening_activity":[${day("2026-12-01", 3)},${day("2026-12-31", 4)},${day("2027-01-01", 10)},${day("2027-01-31", 1)}]}}""")
        next(); next()
        val asked = next()
        assertEquals("/1/stats/user/rj/listening-activity", asked.path!!.substringBefore('?'))
        assertEquals("month", asked.query("range"))
        assertEquals(HopbackMonth.Change(11, 7, null), HopbackMonth.change(saved(r, Period.MONTH)))
    }

    @Test fun listenBrainzWithoutTheOtherMonthSaysNothing() {
        assertNull(HopbackMonth.change(saved(listenBrainz("""{"payload":{"listening_activity":[${day("2026-11-03", 3)},${day("2027-01-01", 10)}]}}"""), Period.MONTH)))
        val none = saved(listenBrainz("""{"error":"not found"}""", 404), Period.MONTH)
        assertEquals(1, none.topTracks.size)
        assertNull(HopbackMonth.change(none))
        assertNull(Listening.listenBrainzMonths(com.xlollx.songport.net.parseJson("""{"payload":{"listening_activity":[]}}""")))
    }

    /** A service that ranks without counting (Spotify), or a server's all-time counts, has no month to compare. */
    @Test fun aRankingIsNeverCompared() {
        val r = Listening.fromCounts(listOf(Listening.Play(com.xlollx.songport.model.Track("a", "One", listOf("A")), 5)))
        assertNull(HopbackMonth.change(saved(r.copy(totalPlays = 5), Period.MONTH)))
        assertNull(HopbackMonth.change(saved(r.copy(totalPlays = 5, playsBefore = 3), Period.MONTH)))
    }

    // ------------------------------------------------------------------ the songs

    private fun report(n: Int) = Listening.fromCounts((1..n).map {
        Listening.Play(com.xlollx.songport.model.Track("id$it", "Song $it", listOf("Band $it"), album = "Record", isrc = "ISRC$it", durationMs = 1_000L * it), 1_000 - it)
    })
    private fun remember(w: Wrapped.Saved) = env.store.update { it.copy(wrapped = Wrapped.remember(it.wrapped, w)) }

    @Test fun theSongsAreKeptInTheirOrderAndGoWithTheirHopback() {
        val r = report(80)
        val one = saved(r, Period.MONTH, 1_000); remember(one); HopbackMonth.keep(env, one, r)
        val two = saved(report(3), Period.YEAR, 2_000); remember(two); HopbackMonth.keep(env, two, report(3))
        val songs = HopbackMonth.songs(env, one.id)
        assertEquals(HopbackMonth.SONGS, songs.size)
        assertEquals(listOf("Song 1", "Song 2"), songs.take(2).map { it.title })
        assertEquals("Band 1|Record|ISRC1|1000", songs[0].let { "${it.artists.single()}|${it.album}|${it.isrc}|${it.durationMs}" })
        assertEquals(songs.size, songs.map { it.id }.distinct().size)
        assertEquals(3, HopbackMonth.songs(env, two.id).size)
        env.store.update { d -> d.copy(wrapped = d.wrapped.filterNot { it.id == one.id }) }
        HopbackMonth.prune(env)
        assertTrue(HopbackMonth.songs(env, one.id).isEmpty())
        assertEquals(3, HopbackMonth.songs(env, two.id).size)
    }

    @Test fun anOlderHopbackSaysItsSongsWereNotKept() {
        val w = saved(report(3), Period.MONTH)
        assertTrue(HopbackMonth.tooOld(w, emptyList()))
        // One of a library has none to keep, and neither has one of artists alone.
        assertFalse(HopbackMonth.tooOld(w.copy(period = ""), emptyList()))
        assertFalse(HopbackMonth.tooOld(w.copy(topTracks = emptyList()), emptyList()))
    }
}
