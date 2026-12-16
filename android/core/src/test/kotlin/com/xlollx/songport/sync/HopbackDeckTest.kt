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
        playsExact = exact,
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

    @Test fun theNeedlePicksAreTheTopThreeInAStableOrder() {
        val w = Wrapped.fromListening(report(), lastFm, Period.YEAR, 2026, madeAt = 1)
        val picks = HopbackDeck.needlePicks(w)
        assertEquals(setOf("Alpha", "Beta", "Gamma"), picks.map { it.name }.toSet())
        assertEquals(picks, HopbackDeck.needlePicks(w))
        assertTrue(picks.first().name != "Alpha")
    }
}
