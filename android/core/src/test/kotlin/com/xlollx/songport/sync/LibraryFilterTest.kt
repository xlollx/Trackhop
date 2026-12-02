package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/** #92: playlists made from a library by filters (genre, year, rating, plays, date added, artist/composer, BPM). */
class LibraryFilterTest {

    private fun song(id: Int, name: String, artist: String, extra: String) =
        "<key>$id</key><dict><key>Track ID</key><integer>$id</integer><key>Name</key><string>$name</string><key>Artist</key><string>$artist</string>$extra</dict>"

    private val today = LocalDate.of(2026, 12, 2).toEpochDay().toInt()

    // 1 Blue: Dance 1998, 5 stars, 120 plays, added 2026-10-01, BPM 128
    // 2 Rhythm: Dance 1993, 80 (4 stars), 40 plays, added 2024-01-15, BPM 130, composer Bach-like
    // 3 Waltz: Classical 1990, no rating but album stars derived (hollow 4), 5 plays, added 2026-06-30
    // 4 Quiet: Ambient 2005, rating 40 (2 stars), 0 plays, no BPM
    // 5 Hollow: Dance 1999, album rated 5 stars by hand (the song itself has none), 7 plays
    private val xml = """<?xml version="1.0"?><plist version="1.0"><dict><key>Tracks</key><dict>""" +
        song(1, "Blue", "Eiffel 65", "<key>Genre</key><string>Dance</string><key>Year</key><integer>1998</integer><key>Rating</key><integer>100</integer><key>Play Count</key><integer>120</integer><key>Date Added</key><date>2026-10-01T09:00:00Z</date><key>BPM</key><integer>128</integer>") +
        song(2, "Rhythm", "Corona", "<key>Genre</key><string>dance</string><key>Year</key><integer>1993</integer><key>Rating</key><integer>80</integer><key>Play Count</key><integer>40</integer><key>Date Added</key><date>2024-01-15T09:00:00Z</date><key>BPM</key><integer>130</integer><key>Composer</key><string>J. S. Bach</string>") +
        song(3, "Waltz", "Orchestra", "<key>Genre</key><string>Classical</string><key>Year</key><integer>1990</integer><key>Rating</key><integer>80</integer><key>Rating Computed</key><true/><key>Play Count</key><integer>5</integer><key>Date Added</key><date>2026-06-30T09:00:00Z</date>") +
        song(4, "Quiet", "Brian", "<key>Genre</key><string>Ambient</string><key>Year</key><integer>2005</integer><key>Rating</key><integer>40</integer>") +
        song(5, "Hollow", "Corona", "<key>Genre</key><string>Dance</string><key>Year</key><integer>1999</integer><key>Album Rating</key><integer>100</integer><key>Play Count</key><integer>7</integer>") +
        """</dict><key>Playlists</key><array></array></dict></plist>"""

    private val lib = ItunesLibrary.read(xml)

    private fun names(f: LibraryFilter) = lib.filter(f, today).map { it.title }

    @Test fun theGenresAndYearsOfTheFileAreCountedWithoutCase() {
        assertEquals(listOf("Dance" to 3, "Ambient" to 1, "Classical" to 1), lib.genres())
        assertEquals(1990..2005, lib.years())
    }

    @Test fun genreMatchesWithoutCaseAndAnyOfSeveral() {
        assertEquals(listOf("Blue", "Rhythm", "Hollow"), names(LibraryFilter(genres = setOf("DANCE"))))
        assertEquals(listOf("Blue", "Rhythm", "Waltz"), names(LibraryFilter(genres = setOf("Classical", "Dance"), yearFrom = 1990, yearTo = 1998, minStars = 4)))
    }

    @Test fun yearRangeIsInclusiveAndOpenEnded() {
        assertEquals(listOf("Blue", "Rhythm", "Waltz", "Hollow"), names(LibraryFilter(yearFrom = 1990, yearTo = 1999)))
        assertEquals(listOf("Quiet"), names(LibraryFilter(yearFrom = 2000)))
        assertEquals(listOf("Rhythm", "Waltz"), names(LibraryFilter(yearTo = 1993)))
    }

    @Test fun ratingCountsTheAlbumDerivedStarsOfUnratedSongs() {
        // Waltz and Hollow have no stars of their own: their album's count.
        assertEquals(listOf("Blue", "Rhythm", "Waltz", "Hollow"), names(LibraryFilter(minStars = 4)))
        assertEquals(listOf("Blue", "Hollow"), names(LibraryFilter(minStars = 5)))
        assertEquals(5, lib.filter(LibraryFilter(minStars = 1), today).size)
    }

    @Test fun mostPlayedTakesTheNTopSongsNeverThePlayedZero() {
        assertEquals(listOf("Blue", "Rhythm"), names(LibraryFilter(mostPlayed = 2)))
        assertEquals(4, names(LibraryFilter(mostPlayed = 50)).size)
        assertEquals(listOf("Blue", "Rhythm", "Hollow"), names(LibraryFilter(minPlays = 7)))
    }

    @Test fun mostPlayedCountsAmongTheOtherFilters() {
        assertEquals(listOf("Rhythm"), names(LibraryFilter(genres = setOf("Dance"), yearTo = 1995, mostPlayed = 5)))
    }

    @Test fun addedInTheLastMonthsLeavesOutOlderAndUndated() {
        assertEquals(listOf("Blue"), names(LibraryFilter(addedMonths = 3)))
        assertEquals(listOf("Blue", "Waltz"), names(LibraryFilter(addedMonths = 12)))
    }

    @Test fun artistOrComposerContains() {
        assertEquals(listOf("Rhythm", "Hollow"), names(LibraryFilter(text = "coro")))
        assertEquals(listOf("Rhythm"), names(LibraryFilter(text = "bach")))
    }

    @Test fun bpmRange() {
        assertEquals(listOf("Blue", "Rhythm"), names(LibraryFilter(bpmFrom = 120, bpmTo = 130)))
        assertEquals(listOf("Rhythm"), names(LibraryFilter(bpmFrom = 129)))
        assertEquals(listOf("Blue"), names(LibraryFilter(bpmTo = 128)))
    }

    @Test fun filtersCombineAndAnEmptyOneTakesEverything() {
        assertEquals(listOf("Blue"), names(LibraryFilter(genres = setOf("Dance"), yearFrom = 1990, yearTo = 1999, minStars = 5, minPlays = 100)))
        assertTrue(LibraryFilter().isEmpty)
        assertEquals(5, names(LibraryFilter()).size)
        assertEquals(emptyList<String>(), names(LibraryFilter(genres = setOf("Jazz"))))
    }

    @Test fun theSongsComeOutAsTracksWithTheirRatings() {
        val t = lib.filter(LibraryFilter(minStars = 5, genres = setOf("Dance")), today)
        assertEquals(listOf("Blue", "Hollow"), t.map { it.title })
        assertEquals(5, t[0].rating)
        assertEquals(5, t[1].computedRating)
    }

    @Test fun thePreviewCountsAndGivesExamples() {
        val (n, ex) = lib.preview(LibraryFilter(genres = setOf("Dance")), examples = 2, today = today)
        assertEquals(3, n)
        assertEquals(listOf("Eiffel 65 – Blue", "Corona – Rhythm"), ex)
    }

    @Test fun theNameIsProposedFromTheFilter() {
        assertEquals("Dance · 1990s · 4★+", LibraryFilter(genres = setOf("Dance"), yearFrom = 1990, yearTo = 1999, minStars = 4).suggestedName())
        assertEquals("Top 100 played", LibraryFilter(mostPlayed = 100).suggestedName())
        assertEquals("", LibraryFilter().suggestedName())
    }

    @Test fun textValuesAreParsedAndBadOnesNamed() {
        val f = LibraryFilter.parse(genre = "Dance, House", year = "1990-1999", rating = "4+", mostPlayed = "100", addedMonths = "12", artist = " Bach ", bpm = "120-")
        assertEquals(LibraryFilter(setOf("Dance", "House"), 1990, 1999, 4, 100, 0, 12, "Bach", 120, 0), f)
        assertEquals(1990, LibraryFilter.parse(year = "1990").yearTo)
        for (bad in listOf({ LibraryFilter.parse(rating = "6") }, { LibraryFilter.parse(year = "1999-1990") }, { LibraryFilter.parse(mostPlayed = "x") })) {
            try { bad(); fail() } catch (e: IllegalArgumentException) { assertTrue(e.message!!.isNotEmpty()) }
        }
    }

    @Test fun aRekordboxCollectionIsFilteredToo() {
        val rb = """<?xml version="1.0"?><DJ_PLAYLISTS Version="1.0.0"><COLLECTION Entries="2">
            <TRACK TrackID="1" Name="Acid" Artist="DJ A" Genre="House" Year="2001" PlayCount="9" DateAdded="2026-11-20" AverageBpm="124.40" Composer="Zed" Location="file://localhost/m/a.mp3"/>
            <TRACK TrackID="2" Name="Slow" Artist="DJ B" Genre="Ambient" Year="1999" AverageBpm="70.00" Location="file://localhost/m/b.mp3"/>
            </COLLECTION><PLAYLISTS><NODE Type="0" Name="ROOT" Count="0"></NODE></PLAYLISTS></DJ_PLAYLISTS>"""
        val r = ItunesLibrary.read(rb)
        assertEquals(listOf("Acid"), r.filter(LibraryFilter(genres = setOf("house"), bpmFrom = 120, bpmTo = 128, addedMonths = 1, minPlays = 5, text = "zed"), today).map { it.title })
    }
}
