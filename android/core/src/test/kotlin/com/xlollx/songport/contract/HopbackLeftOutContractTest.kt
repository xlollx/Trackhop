package com.xlollx.songport.contract

import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.HopbackLeftOut
import com.xlollx.songport.sync.HopbackLeftOut.Entry
import com.xlollx.songport.sync.HopbackMonth
import com.xlollx.songport.sync.HopbackMonth.How
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Listening.ArtistPlays
import com.xlollx.songport.sync.Listening.Period
import com.xlollx.songport.sync.Listening.Play
import com.xlollx.songport.sync.ListeningExport
import com.xlollx.songport.sync.OneSong
import com.xlollx.songport.sync.Wrapped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** One song is one row of the figures, what the user leaves out is in none of them, and each Hopback says what its figures cover. */
class HopbackLeftOutContractTest : ContractTest() {
    private fun song(id: String, title: String, artist: String, album: String = "", ms: Long = 0, year: Int = 0, isrc: String? = null) =
        Track(id, title, listOf(artist), album = album, durationMs = ms, year = year, isrc = isrc)
    private fun rows(r: Listening.Report) = OneSong.of(r).tracks.map { "${it.track.id} ${it.plays}" }

    // ------------------------------------------------------------------ one song, one row

    @Test fun theReleasesOfASongAreOneRowWithTheirPlaysAddedUp() {
        val r = Listening.fromCounts(listOf(
            Play(song("other", "Other", "B"), 12), Play(song("album", "Song", "A", "The Album", 200_000, 2004), 10),
            Play(song("single", "Song", "A", "Song", 201_000, 2003), 7), Play(song("deluxe", "Song (Remastered 2020)", "A", "The Album (Deluxe)", 200_500), 1),
        ))
        assertEquals(listOf("album 18", "other 12"), rows(r))
        val one = OneSong.of(r)
        assertEquals("the year it came out", 2003, one.tracks[0].track.year)
        assertEquals(2, one.totalTracks)
        assertEquals("no play is lost or made up", r.totalPlays, one.totalPlays)
        // The Hopback made of it says the same.
        val w = Wrapped.fromListening(r, Wrapped.Service("plex", "Plex"), Period.ALL, 2026, 1_000)
        assertEquals(listOf("Song" to 18, "Other" to 12), w.topTracks.map { it.title to it.plays })
        assertEquals(2, w.trackCount)
    }

    @Test fun aLiveARemixAndAnAcousticOneKeepTheirRow() {
        val r = Listening.fromCounts(listOf(
            Play(song("a", "Song", "A", "Record"), 9), Play(song("b", "Song (Live)", "A"), 8), Play(song("c", "Song - Remix", "A"), 7), Play(song("d", "Song (Acoustic)", "A"), 6),
            // Only its album says it.
            Play(song("e", "Song", "A", "Live at the Hall"), 5), Play(song("f", "Song", "Another Band"), 4),
            // The same title with a length of its own: another recording.
            Play(song("g", "Long", "A", ms = 180_000), 3), Play(song("h", "Long", "A", ms = 420_000), 2),
        ))
        assertEquals(listOf("a 9", "b 8", "c 7", "d 6", "e 5", "f 4", "g 3", "h 2"), rows(r))
    }

    @Test fun aRankingKeepsTheBestPlaceAndNeverGetsANumber() {
        val r = Listening.Report(
            listOf("x" to "First", "single" to "Song", "y" to "Third", "album" to "Song").map { (id, t) -> Play(song(id, t, "A"), 0) }, listOf(ArtistPlays("A", 0)), totalTracks = 4,
        )
        assertEquals(listOf("x 0", "single 0", "y 0"), rows(r))
        val w = Wrapped.fromListening(r, Wrapped.Service("spotify", "Spotify"), Period.YEAR, 2026, 1_000)
        assertEquals(0, w.plays); assertTrue(w.topTracks.all { it.plays == 0 })
    }

    @Test fun theLifetimeStatsAddThemUpTheSameWay() {
        val b = ListeningExport.Builder(ZoneOffset.UTC)
        fun plays(n: Int, title: String, album: String) = repeat(n) { b.add(ListeningExport.Play(1_700_000_000_000 + it, 60_000, title, "A", album, source = ListeningExport.Source.SPOTIFY)) }
        plays(3, "Song", "Song"); plays(2, "Song", "The Album"); plays(4, "Song (Live)", "Live"); plays(1, "Song - Acoustic", "The Album")
        val s = b.build()
        assertEquals(listOf("Song" to 5, "Song (Live)" to 4, "Song - Acoustic" to 1), s.topTracks.map { it.title to it.plays })
        assertEquals(3, s.tracks)
    }

    // ------------------------------------------------------------------ left out

    private val heard = Listening.Report(
        listOf(Play(song("n", "White Noise", "Sleep Sounds", year = 2020), 50), Play(song("k", "Bus Wheels", "Kids Band", year = 2015), 30), Play(song("a", "Song", "A", year = 1990), 20), Play(song("k2", "Rain", "Kids Band"), 5)),
        listOf(ArtistPlays("Sleep Sounds", 60), ArtistPlays("Kids Band", 40), ArtistPlays("A", 20)),
        totalTracks = 4, totalArtists = 3, totalPlays = 200, before = setOf("a"), playsExact = true, countsExact = true, playsBefore = 150, topBefore = "Sleep Sounds",
    )
    private fun made(id: Long = 1_000, r: Listening.Report = heard): Wrapped.Saved {
        val w = Wrapped.fromListening(HopbackLeftOut.report(r, HopbackLeftOut.rule(env)), Wrapped.Service("lastfm", "Last.fm"), Period.MONTH, 2026, id)
        env.store.update { it.copy(wrapped = Wrapped.remember(it.wrapped, w)) }
        HopbackMonth.keep(env, w, r)
        return w
    }
    private fun kept(id: String) = env.store.data.wrapped.single { it.id == id }

    @Test fun anArtistLeftOutTakesItsPlaysAlongAndComesBackAsItWas() {
        val w = made()
        assertTrue(HopbackLeftOut.leaveOut(env, Entry("sleep sounds")))
        assertFalse("already out", HopbackLeftOut.leaveOut(env, Entry("Sleep Sounds")))
        val now = kept(w.id)
        assertEquals(listOf("Kids Band" to 40, "A" to 20), now.topArtists.map { it.name to it.plays })
        assertEquals(listOf("Bus Wheels", "Song", "Rain"), now.topTracks.map { it.title })
        assertEquals(140, now.plays); assertEquals(3, now.trackCount); assertEquals(2, now.artistCount)
        assertNull("the month before has them in", HopbackMonth.change(now))
        assertEquals(listOf("Bus Wheels", "Rain", "Song").sorted(), HopbackMonth.songs(env, w.id).map { it.title }.sorted())
        // A new one is made the same.
        assertEquals(now.copy(id = "", madeAt = 0), made(2_000).copy(id = "", madeAt = 0))
        assertTrue(HopbackLeftOut.putBack(env, HopbackLeftOut.list(env).single().id))
        assertEquals(w, kept(w.id))
        assertEquals(4, HopbackMonth.songs(env, w.id).size)
    }

    @Test fun aSongLeftOutLeavesItsArtistTheOthers() {
        val w = made()
        HopbackLeftOut.leaveOut(env, Entry("Kids Band", "Bus Wheels (Remastered)"))
        val now = kept(w.id)
        assertEquals(listOf("Sleep Sounds" to 60, "A" to 20, "Kids Band" to 10), now.topArtists.map { it.name to it.plays })
        assertEquals(170, now.plays); assertEquals(3, now.artistCount)
        // A live take is another song.
        assertFalse(HopbackLeftOut.rule(env).song("Kids Band", "Bus Wheels (Live)"))
        // An artist is the whole name, never a part of it.
        assertFalse(HopbackLeftOut.Rule(listOf(Entry("Earth"))).artist("Earth, Wind & Fire"))
    }

    @Test fun aHopbackWithNothingKeptLosesTheRowsAndGetsThemBack() {
        val tracks = listOf(song("1", "One", "Kids Band", year = 2010), song("2", "Two", "A", year = 1980))
        val w = Wrapped.save(Wrapped.compute(tracks, 2026), listOf(Wrapped.Service("deezer", "Deezer")), 2026, 5_000)
        env.store.update { it.copy(wrapped = listOf(w)) }
        HopbackLeftOut.leaveOut(env, Entry("Kids Band"))
        assertEquals(listOf("A"), kept(w.id).topArtists.map { it.name }); assertNull(kept(w.id).newest)
        HopbackLeftOut.putBack(env, HopbackLeftOut.list(env).single().id)
        assertEquals(w, kept(w.id))
    }

    @Test fun theChristmasSongsAreLeftOutAsAWholeAndComeBack() {
        val r = Listening.fromCounts(listOf(Play(song("x", "White Christmas", "A"), 9), Play(song("s", "Song", "A"), 5), Play(song("y", "Bells", "B", album = "A Christmas Album"), 4)))
        val w = made(r = r)
        assertTrue(HopbackLeftOut.offersChristmas(env, w.topTracks.map { it.title }))
        assertFalse("none there: not offered", HopbackLeftOut.offersChristmas(env, listOf("Song")))
        assertTrue(HopbackLeftOut.leaveOut(env, Entry("", group = HopbackLeftOut.CHRISTMAS)))
        assertFalse("already out", HopbackLeftOut.leaveOut(env, Entry("", group = HopbackLeftOut.CHRISTMAS)))
        assertFalse(HopbackLeftOut.offersChristmas(env, w.topTracks.map { it.title }))
        assertEquals(listOf("Song" to 5), kept(w.id).topTracks.map { it.title to it.plays })
        assertFalse("a group there is not", HopbackLeftOut.leaveOut(env, Entry("", group = "summer")))
        HopbackLeftOut.putBack(env, HopbackLeftOut.list(env).single().id)
        assertEquals(w, kept(w.id))
    }

    @Test fun theLifetimeListsFollowAndTheirSumsStay() {
        val s = ListeningExport.Stats(
            sources = listOf("Spotify"), from = 0, to = 0, plays = 9, ms = 9, timed = false, artists = 2, tracks = 2, clock = emptyList(), years = emptyList(), topArtists = listOf(ListeningExport.Top("Kids Band", 5, 5), ListeningExport.Top("A", 4, 4)),
            topTracks = listOf(ListeningExport.TopTrack("Rain", "Kids Band", "", null, 5, 5), ListeningExport.TopTrack("Song", "A", "", null, 4, 4)),
        )
        val now = HopbackLeftOut.stats(s, HopbackLeftOut.Rule(listOf(Entry("Kids Band"))))
        assertEquals(listOf("A"), now.topArtists.map { it.name }); assertEquals(listOf("Song"), now.topTracks.map { it.title })
        assertEquals(9, now.plays)
    }

    @Test fun theListTravelsWithTheBackup() {
        HopbackLeftOut.leaveOut(env, Entry("Kids Band")); HopbackLeftOut.leaveOut(env, Entry("A", "Song"))
        val file = ConfigBackup.read(ConfigBackup.export(env, "test")).settings.hopbackLeftOut
        assertEquals(listOf("Kids Band" to "", "A" to "Song"), file.map { it.artist to it.title })
    }

    // ------------------------------------------------------------------ what the figures cover

    private fun cover(service: Listening.Source, p: Period, plays: Int, day: String = "2026-12-30", since: String = ""): HopbackMonth.Cover {
        val at = LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val r = Listening.Report(listOf(Play(song("a", "Song", "A"), plays)), listOf(ArtistPlays("A", plays)), since = since)
        return HopbackMonth.cover(Wrapped.fromListening(r, Wrapped.Service(service.serviceId, "X"), p, 2026, at), ZoneOffset.UTC)!!
    }
    private fun days(c: HopbackMonth.Cover) = "${c.from}..${c.to}" + if (c.about) "~" else ""

    @Test fun theDaysAreThoseTheServiceCounts() {
        assertEquals("2026-11-30..2026-12-30", days(cover(Listening.Source.LASTFM, Period.MONTH, 3)))
        assertEquals("the last calendar month", "2026-11-01..2026-11-30", days(cover(Listening.Source.LISTENBRAINZ, Period.MONTH, 3)))
        assertEquals("2026-01-01..2026-06-30", days(cover(Listening.Source.LISTENBRAINZ, Period.HALF_YEAR, 3)))
        assertEquals("2025-07-01..2025-12-31", days(cover(Listening.Source.LISTENBRAINZ, Period.HALF_YEAR, 3, "2026-03-31")))
        assertEquals("2026-01-01..2026-12-30", days(cover(Listening.Source.LISTENBRAINZ, Period.YEAR, 3)))
        assertEquals("2026-12-01..2026-12-30", days(cover(Listening.Source.PLEX, Period.MONTH, 3, since = "2026-12-01")))
        assertEquals("null..2026-12-30", days(cover(Listening.Source.PLEX, Period.ALL, 3)))
        assertEquals("null..null", days(cover(Listening.Source.TIDAL, Period.MONTH, 3)))
        assertEquals("2026-11-30..2026-12-30~", days(cover(Listening.Source.SPOTIFY, Period.MONTH, 0)))
    }

    @Test fun countedARankingOrTheLastSongs() {
        assertEquals(How.COUNTED, cover(Listening.Source.LASTFM, Period.MONTH, 3).how)
        assertEquals(How.RANKED, cover(Listening.Source.SPOTIFY, Period.MONTH, 0).how)
        assertEquals(How.LATEST, cover(Listening.Source.YTM, Period.RECENT, 0).how)
        assertNull("one of playlists says what it read", HopbackMonth.cover(Wrapped.save(Wrapped.compute(emptyList(), 2026), emptyList(), 2026, 1)))
    }
}
