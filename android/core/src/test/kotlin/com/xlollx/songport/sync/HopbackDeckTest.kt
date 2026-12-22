package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.HopbackDeck.Card
import com.xlollx.songport.sync.HopbackDeck.Speed
import com.xlollx.songport.sync.Listening.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Hopback's cards: the data they need (artist covers, discoveries, exact plays), which cards a Hopback has and their variants. */
class HopbackDeckTest {
    private val lastFm = Wrapped.Service("lastfm", "Last.fm", 0xFFD51007)

    private fun play(title: String, artist: String, year: Int, plays: Int, cover: String? = null) =
        Listening.Play(Track(title, title, listOf(artist), year = year), plays, cover)

    private fun report(exact: Boolean = true) = Listening.Report(
        listOf(
            play("One", "Alpha", 2015, 30, "https://c/alpha"), play("Two", "Beta", 2012, 20, "https://c/beta"),
            play("Three", "Alpha", 1999, 10, "https://c/alpha2"), play("Four", "Gamma", 2001, 5),
            play("Five", "Delta", 1987, 4, "https://c/delta"), play("Six", "Eps", 2020, 3, "https://c/eps"),
        ),
        listOf(
            Listening.ArtistPlays("Alpha", 40), Listening.ArtistPlays("Beta", 20), Listening.ArtistPlays("Gamma", 5),
            Listening.ArtistPlays("Delta", 4), Listening.ArtistPlays("Eps", 3), Listening.ArtistPlays("Zeta", 2),
        ),
        totalTracks = 60, totalArtists = 25, totalPlays = 800,
        before = setOf(Matcher.normalizeArtist("Alpha"), Matcher.normalizeArtist("Gamma")),
        playsExact = exact, countsExact = exact,
    )

    // ------------------------------------------------------------ the data

    @Test fun anOldSavedHopbackStillLoadsWithTheNewFieldsDefaulted() {
        // A Hopback of listening as it was kept before the cards: no artist covers, one discovery, no exact plays.
        val old = """{"id":"k1","madeAt":1765000000000,"year":2026,"trackCount":321,"age":31,"bornIn":1995,
            "topArtists":[{"name":"Mina","tracks":0,"plays":412},{"name":"Lucio","tracks":0,"plays":300}],
            "decades":[{"decade":2010,"tracks":40,"percent":38}],"artistCount":120,"durationMs":0,
            "oldest":{"title":"Old","artist":"Mina","year":1961},"services":[{"serviceId":"lastfm","name":"Last.fm","color":4291104775}],
            "covers":["https://c/1"],"period":"year","plays":8214,"topTracks":[{"title":"Song","artist":"Mina","year":1999,"plays":58,"cover":"https://c/s"}],
            "discovery":"Glass Atlas","someFutureField":1}"""
        val w = com.xlollx.songport.net.json.decodeFromString(Wrapped.Saved.serializer(), old)
        assertNull(w.topArtists.first().cover)
        assertTrue(w.discoveries.isEmpty())
        assertEquals(listOf("Glass Atlas"), w.allDiscoveries)
        assertFalse(w.playsExact)
        // Its plays are not known to be every play: no share line, no plays a day.
        assertNull(HopbackDeck.oneIn(w, w.topArtists.first()))
        assertNull(HopbackDeck.perDay(w))
        assertEquals(HopbackDeck.SideB.DISCOVERIES, HopbackDeck.sideB(w))
        // And a new one goes through the store's JSON and back.
        val again = com.xlollx.songport.net.json.decodeFromString(Wrapped.Saved.serializer(),
            com.xlollx.songport.net.json.encodeToString(Wrapped.Saved.serializer(), w.copy(discoveries = listOf("A", "B"), playsExact = true)))
        assertEquals(listOf("A", "B"), again.discoveries)
        assertTrue(again.playsExact)
    }

    @Test fun listeningKeepsDiscoveriesArtistCoversAndExactPlays() {
        val w = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)
        // Alpha and Gamma were heard the year before: the discoveries are the next ones, most played first, at most three.
        assertEquals(listOf("Beta", "Delta", "Eps"), w.discoveries)
        assertEquals("Beta", w.discovery)
        // Each top artist takes the cover of their song played most; Gamma's song has none.
        assertEquals(listOf("https://c/alpha", "https://c/beta", null, "https://c/delta", "https://c/eps"), w.topArtists.map { it.cover })
        assertTrue(w.playsExact)
        assertEquals(20, HopbackDeck.oneIn(w, w.topArtists.first()))
        assertEquals(2, HopbackDeck.perDay(w))
    }

    @Test fun discoveriesNeedThePeriodBefore() {
        assertTrue(Listening.discoveries(report().copy(before = null)).isEmpty())
        assertTrue(Listening.discoveries(report().copy(before = emptySet())).isEmpty())
        assertEquals(listOf("Beta"), Listening.discoveries(report(), 1))
    }

    @Test fun summedPlaysTellNoShare() {
        // A personal server: the plays are its top songs' added up, not every play.
        val counted = Listening.fromCounts(report().tracks)
        assertFalse(counted.playsExact)
        val w = Wrapped.fromListening(counted, Wrapped.Service("subsonic", "Navidrome"), Period.ALL, 2026, madeAt = 1)
        assertFalse(w.playsExact)
        assertNull(HopbackDeck.oneIn(w, w.topArtists.first()))
        // Nor does a report whose total is exact but zero, nor one whose artist outnumbers the total.
        assertFalse(Wrapped.fromListening(report().copy(totalPlays = 0), lastFm, Period.YEAR, 2026, 1).playsExact)
        val odd = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, 1)
        assertNull(HopbackDeck.oneIn(odd, Wrapped.Artist("X", 0, 9_999)))
        // An "all time" period has no days: no plays a day.
        assertNull(HopbackDeck.perDay(odd.copy(period = Period.ALL.key)))
    }

    @Test fun anotherServicesArtistsDropTheDiscoveriesAndTheShare() {
        val w = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)
        val t = Wrapped.withArtists(w, listOf(Listening.ArtistPlays("alpha", 99), Listening.ArtistPlays("Omega", 7)), Wrapped.Service("tidal", "TIDAL"))
        assertNull(t.discovery)
        assertTrue(t.discoveries.isEmpty())
        assertFalse(t.playsExact)
        // The cover found for Alpha among the other service's songs stays with it.
        assertEquals(listOf("https://c/alpha", null), t.topArtists.map { it.cover })
    }

    @Test fun libraryArtistsTakeTheCoversOfTheirSongs() {
        val tracks = (1..6).map { Track("a$it", "A$it", listOf("Alpha"), year = 2000 + it) } + (1..3).map { Track("b$it", "B$it", listOf("Beta", "Alpha"), year = 1990 + it) }
        val s = Wrapped.compute(tracks, 2026)
        val w = Wrapped.save(s, listOf(Wrapped.Service("apple", "Apple Music")), 2026, 1, covers = listOf("https://c/b", "https://c/a"),
            songCovers = listOf(listOf("Beta", "Alpha") to "https://c/b", listOf("Alpha") to "https://c/a", listOf("Nobody") to " "))
        // Alpha's first cover found is on a song shared with Beta.
        assertEquals(listOf("Alpha" to "https://c/b", "Beta" to "https://c/b"), w.topArtists.map { it.name to it.cover })
        assertEquals(listOf(Wrapped.Artist("Mina", 3, cover = "keep")), Wrapped.artistCovers(listOf(Wrapped.Artist("Mina", 3, cover = "keep")), listOf(listOf("Mina") to "x")))
    }

    // ------------------------------------------------------------ the rules

    @Test fun recordSpeedFollowsTheAge() {
        assertEquals(Speed.RPM_78, HopbackDeck.speed(12))
        assertEquals(Speed.RPM_78, HopbackDeck.speed(HopbackDeck.SPEED_AGES.first))
        assertEquals(Speed.RPM_45, HopbackDeck.speed(HopbackDeck.SPEED_AGES.first + 1))
        assertEquals(Speed.RPM_45, HopbackDeck.speed(HopbackDeck.SPEED_AGES.second))
        assertEquals(Speed.RPM_33, HopbackDeck.speed(HopbackDeck.SPEED_AGES.second + 1))
        assertEquals(Speed.RPM_33, HopbackDeck.speed(90))
        assertEquals(listOf("33⅓", "45", "78"), Speed.entries.map { it.label })
    }

    @Test fun aListeningHopbackHasEveryCard() {
        val w = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)
        assertEquals(
            listOf(Card.REWIND, Card.NEEDLE, Card.ROTATION, Card.TOP_SONGS, Card.COUNTER, Card.GROOVES, Card.SPEED, Card.SIDES, Card.LABEL),
            HopbackDeck.cards(w),
        )
        assertFalse(HopbackDeck.speedTellsDecade(w))
        assertEquals(HopbackDeck.SideB.DISCOVERIES, HopbackDeck.sideB(w))
        assertEquals("One", HopbackDeck.topSongOf(w, w.topArtists.first())?.title)
        assertNull(HopbackDeck.topSongOf(w, Wrapped.Artist("Nobody", 0)))
    }

    @Test fun aLibraryHopbackTellsArtistsBySongsAndItsEnds() {
        val tracks = (1..4).map { Track("a$it", "A$it", listOf("Alpha"), year = 2000 + it, addedAt = it.toLong()) } +
            (1..3).map { Track("b$it", "B$it", listOf("Beta"), year = 1980 + it) } + Track("g", "G", listOf("Gamma"), year = 1970)
        val w = Wrapped.save(Wrapped.compute(tracks, 2026), listOf(Wrapped.Service("apple", "Apple Music")), 2026, 1)
        val cards = HopbackDeck.cards(w)
        assertTrue(Card.TOP_ARTISTS in cards)
        assertFalse(Card.TOP_SONGS in cards)
        assertTrue(HopbackDeck.artistsBySongs(w))
        assertEquals(HopbackDeck.SideB.SONGS, HopbackDeck.sideB(w))
    }

    @Test fun missingDataLeavesCardsOutOrChangesThem() {
        val bare = Wrapped.Saved(id = "b", madeAt = 1, year = 2026, trackCount = 0)
        assertEquals(listOf(Card.REWIND, Card.LABEL), HopbackDeck.cards(bare))
        assertEquals(HopbackDeck.SideB.NONE, HopbackDeck.sideB(bare))
        // No age but decades: the speed card tells the top decade.
        val noAge = bare.copy(trackCount = 3, decades = listOf(Wrapped.Decade(1990, 3, 100)), topArtists = listOf(Wrapped.Artist("A", 2), Wrapped.Artist("B", 1)))
        val cards = HopbackDeck.cards(noAge)
        assertTrue(Card.SPEED in cards)
        assertTrue(HopbackDeck.speedTellsDecade(noAge))
        // Two artists: no guessing among three, but the list.
        assertFalse(Card.NEEDLE in cards)
        assertTrue(Card.TOP_ARTISTS in cards)
        // A listening Hopback without discoveries: side B tells the oldest song played.
        val listened = noAge.copy(period = "month", oldest = Wrapped.Song("Old", "A", 1961))
        assertEquals(HopbackDeck.SideB.SONGS, HopbackDeck.sideB(listened))
        assertEquals(HopbackDeck.SideB.NONE, HopbackDeck.sideB(listened.copy(oldest = null, newest = Wrapped.Song("N", "A"))))
        assertEquals(0, HopbackDeck.otherDecades(noAge))
        assertEquals(30, HopbackDeck.otherDecades(noAge.copy(decades = listOf(Wrapped.Decade(1990, 3, 50), Wrapped.Decade(2000, 1, 20)))))
    }

    @Test fun theDecadesBarIsInTheOrderOfTimeWithTheSmallOnesTogether() {
        val d = { decade: Int, p: Int -> Wrapped.Decade(decade, 1, p) }
        val base = Wrapped.Saved(id = "d", madeAt = 1, year = 2026, trackCount = 10)
        fun bar(vararg ds: Wrapped.Decade) = HopbackDeck.decadeBar(base.copy(decades = ds.toList()))
        // As Wrapped keeps them (by share): 43 / 39 / 17 / 1. The 1 % goes into the others, at the left; ranks by share.
        val yt = bar(d(2020, 43), d(2010, 39), d(2000, 17), d(1990, 1))
        assertEquals(listOf(0, 2000, 2010, 2020), yt.map { it.decade })
        assertEquals(listOf(1, 17, 39, 43), yt.map { it.percent })
        assertEquals(listOf(-1, 2, 1, 0), yt.map { it.rank })
        assertTrue(yt.first().other)
        assertEquals(100, HopbackDeck.decadeTotal(yt))
        // Two decades, nothing else: no others block.
        assertEquals(listOf(2010 to 44, 2020 to 56), bar(d(2020, 56), d(2010, 44)).map { it.decade to it.percent })
        // One decade only.
        assertEquals(listOf(HopbackDeck.DecadeBlock(1990, 100, 0)), bar(d(1990, 100)))
        // Rounded shares adding up to 101: no others, and the widths are of 101.
        val over = bar(d(2000, 34), d(1990, 34), d(1980, 33))
        assertEquals(3, over.size)
        assertEquals(101, HopbackDeck.decadeTotal(over))
        // A top decade that is not the newest keeps the gold (rank 0) where it is in time.
        val old = bar(d(1990, 50), d(2010, 30), d(2000, 20))
        assertEquals(listOf(1990 to 0, 2000 to 2, 2010 to 1), old.map { it.decade to it.rank })
        // Decades past the ones kept are the others too; a top decade under the fold still has its block.
        assertEquals(listOf(0 to 70, 1970 to 30), bar(d(1970, 30)).map { it.decade to it.percent })
        assertEquals(listOf(0 to 98, 1960 to 2), bar(d(1960, 2)).map { it.decade to it.percent })
        assertTrue(HopbackDeck.decadeBar(base).isEmpty())
        // This decade, or one gone by; a sentence says the 90s, the 2000s whole.
        assertTrue(HopbackDeck.decadeIsNow(base.copy(decades = listOf(d(2020, 60)))))
        assertFalse(HopbackDeck.decadeIsNow(base.copy(year = 2019, decades = listOf(d(2020, 60)))))
        assertEquals(listOf(1910, 20, 90, 2000, 2010), listOf(1910, 1920, 1990, 2000, 2010).map(HopbackDeck::decadeShort))
    }

    @Test fun theNeedlePicksAreTheTopThreeInAStableOrder() {
        val w = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)
        val picks = HopbackDeck.needlePicks(w)
        assertEquals(setOf("Alpha", "Beta", "Gamma"), picks.map { it.name }.toSet())
        assertEquals(picks, HopbackDeck.needlePicks(w))
        assertTrue(picks.first().name != "Alpha")
    }

    // ------------------------------------------------------------ counts that are counts

    @Test fun aServersPlaysCutShortTellNoTotals() {
        val nd = Wrapped.Service("subsonic", "Navidrome")
        val whole = Wrapped.fromListening(Listening.fromCounts(Listening.Counted(report().tracks, all = true)), nd, Period.ALL, 2026, madeAt = 1)
        assertTrue(HopbackDeck.countsReal(whole))
        assertTrue(Card.COUNTER in HopbackDeck.cards(whole))
        val cut = Wrapped.fromListening(Listening.fromCounts(Listening.Counted(report().tracks, all = false)), nd, Period.ALL, 2026, madeAt = 1)
        // The songs and artists stay, the plays, songs and artists are not told as all of them.
        assertEquals(whole.topTracks, cut.topTracks)
        assertEquals(whole.topArtists, cut.topArtists)
        assertEquals(whole.decades, cut.decades)
        assertEquals(0, cut.plays)
        assertFalse(HopbackDeck.countsReal(cut))
        assertFalse(Card.COUNTER in HopbackDeck.cards(cut))
    }

    @Test fun onlyAnAllTimeHopbackIsOfAllTime() {
        val w = Wrapped.Saved(id = "a", madeAt = 1, year = 2026, trackCount = 5, period = "all")
        assertTrue(HopbackDeck.allTime(w))
        for (p in listOf("", "year", "half_year", "month", "recent")) assertFalse(p, HopbackDeck.allTime(w.copy(period = p)))
    }

    @Test fun aRankingsLengthIsNoCount() {
        // Spotify: its top 50 songs and artists, no totals: no "50 songs", no counter.
        val spotify = Listening.Report(report().tracks, report().artists)
        val w = Wrapped.fromListening(spotify, Wrapped.Service("spotify", "Spotify"), Period.YEAR, 2026, madeAt = 1)
        assertEquals(6, w.trackCount)
        assertFalse(HopbackDeck.countsReal(w))
        assertFalse(Card.COUNTER in HopbackDeck.cards(w))
        assertEquals(8, HopbackDeck.cards(w).size)
        // Last.fm's API totals are counts; so are a server's own and the recent plays read.
        assertTrue(HopbackDeck.countsReal(Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)))
        assertTrue(Listening.fromCounts(report().tracks).countsExact)
        assertTrue(Listening.fromHistory(report().tracks.map { it.track }).countsExact)
        // A library's songs and artists are always counted; a Hopback kept before the flag: real where the plays were.
        assertTrue(HopbackDeck.countsReal(Wrapped.Saved(id = "l", madeAt = 1, year = 2026, trackCount = 50)))
        val old = Wrapped.Saved(id = "o", madeAt = 1, year = 2026, trackCount = 50, artistCount = 50, period = "year")
        assertFalse(HopbackDeck.countsReal(old))
        assertTrue(HopbackDeck.countsReal(old.copy(plays = 900, playsExact = true)))
        // Plays alone still make the counter.
        assertTrue(Card.COUNTER in HopbackDeck.cards(old.copy(plays = 900)))
    }

    // ------------------------------------------------------------ video titles

    @Test fun videoTitlesAreMadePlain() {
        val known = listOf("My Chemical Romance", "Bring Me The Horizon")
        assertEquals("Sing" to "My Chemical Romance", HopbackDeck.cleanSong("My Chemical Romance - \"Sing\" (Official Video)", "My Chemical Romance Music", known))
        assertEquals("Drown" to "Bring Me The Horizon", HopbackDeck.cleanSong("Drown [Official Audio]", "Bring Me The Horizon - Topic"))
        assertEquals("Sing" to "My Chemical Romance", HopbackDeck.cleanSong("My Chemical Romance - \"Sing\" [Official Audio].", "My Chemical Romance", known))
        assertEquals("Teenagers" to "My Chemical Romance", HopbackDeck.cleanSong("Teenagers (Lyric Video)", "MyChemicalRomanceVEVO", known))
        assertEquals("Can You Feel My Heart" to "Bring Me The Horizon", HopbackDeck.cleanSong("Can You Feel My Heart (Visualizer)", "Bring Me The Horizon Official", known))
        // What is not a video's tag or a repeated name stays: a live take, a title with a dash, a name ending in Music.
        assertEquals("Helena (Live)" to "My Chemical Romance", HopbackDeck.cleanSong("Helena (Live)", "My Chemical Romance"))
        assertEquals("Love - Hate" to "Band", HopbackDeck.cleanSong("Love - Hate", "Band"))
        assertEquals("Song" to "Pop Music", HopbackDeck.cleanSong("Song", "Pop Music", known))
        assertEquals("\"Heroes\" (Remastered)" to "David Bowie", HopbackDeck.cleanSong("\"Heroes\" (Remastered)", "David Bowie"))
        // Never emptied.
        assertEquals("(Official Video)" to "X", HopbackDeck.cleanSong("(Official Video)", "X"))
    }

    @Test fun aTidyHopbackFindsTheNumberOnesSong() {
        val w = Wrapped.Saved(
            id = "y", madeAt = 1, year = 2026, trackCount = 3, period = "recent",
            topArtists = listOf(Wrapped.Artist("Bring Me The Horizon - Topic", 3), Wrapped.Artist("My Chemical Romance", 2)),
            topTracks = listOf(Wrapped.Song("My Chemical Romance - \"Sing\" (Official Video)", "My Chemical Romance Music"), Wrapped.Song("Drown", "Bring Me The Horizon - Topic")),
        )
        val t = HopbackDeck.tidy(w)
        assertEquals("Bring Me The Horizon", t.topArtists.first().name)
        assertEquals("Drown", HopbackDeck.topSongOf(t, t.topArtists.first())?.title)
        assertEquals(Wrapped.Song("Sing", "My Chemical Romance"), t.topTracks.first())
    }

    @Test fun theCassetteNeedsThreeTopSongsAndHoldsFive() {
        fun with(n: Int) = Wrapped.Saved(id = "t", madeAt = 1, year = 2026, trackCount = n, topTracks = (1..n).map { Wrapped.Song("S$it", "A$it") })
        assertEquals(3, HopbackDeck.TAPE_MIN)
        assertEquals(listOf(false, false, false, true, true, true), listOf(0, 1, 2, 3, 5, 9).map { HopbackDeck.offersTape(with(it)) })
        assertEquals(listOf("S1", "S2", "S3", "S4", "S5"), HopbackDeck.tapeSongs(with(9)).map { it.title })
        assertEquals(3, HopbackDeck.tapeSongs(with(3)).size)
    }
}
