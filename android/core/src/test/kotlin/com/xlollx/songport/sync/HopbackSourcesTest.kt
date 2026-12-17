package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A Hopback of several libraries: the same song read twice (in two playlists, or on two services, one of which tells
 * no ISRC) counts once, and the playlists picked on each service are what is read.
 */
class HopbackSourcesTest {
    private fun t(id: String, title: String, artist: String, isrc: String? = null, year: Int = 0, ms: Long = 200_000, added: Long = 0) =
        Track(id = id, title = title, artists = artist.split(", "), durationMs = ms, isrc = isrc, year = year, addedAt = added)

    // ------------------------------------------------------------ the same song, once

    @Test fun theSameIsrcIsOneSong() {
        val s = Wrapped.compute(listOf(t("sp1", "Hello", "Adele", "GBBKS1500214"), t("dz1", "Hello (Album Version)", "Adele", "gbbks1500214")), 2026)
        assertEquals(1, s.trackCount)
        assertEquals(1, s.topArtists.single().tracks)
        assertEquals(200_000L, s.durationMs)
    }

    /** YouTube Music tells no ISRC: its copy of a Spotify song is the same song by its title and first artist. */
    @Test fun aSongWithoutIsrcMatchesByTitleAndFirstArtistAcrossServices() {
        val spotify = listOf(t("sp1", "Bohemian Rhapsody", "Queen", "GBUM71029604", year = 1975, ms = 354_000), t("sp2", "Under Pressure", "Queen, David Bowie", "GBUM71029605", year = 1981))
        val ytm = listOf(t("yt1", "bohemian rhapsody", "QUEEN", ms = 355_000), t("yt2", "Under Pressure", "Queen"), t("yt3", "Heroes", "David Bowie"))
        val s = Wrapped.compute(spotify + ytm, 2026)
        assertEquals(3, s.trackCount)
        // Queen: two songs, not four; David Bowie: two (a guest on one, his own other).
        assertEquals(2, s.topArtists.first { it.name == "Queen" }.tracks)
        assertEquals(2, s.topArtists.first { it.name == "David Bowie" }.tracks)
        assertEquals(2, s.artistCount)
        // Each length counted once: the first copy's.
        assertEquals(354_000L + 200_000L + 200_000L, s.durationMs)
    }

    /** ISRC and name chain: a copy matching one by ISRC and another by name joins them both. */
    @Test fun matchesChainIntoOneSong() {
        val songs = Wrapped.songs(listOf(
            t("a", "Song", "Band", "USAAA0000001"),
            t("b", "Song", "Band"),
            t("c", "Song - 2011 Remaster", "Band", "USAAA0000001"),
            t("d", "Other", "Band", "USAAA0000002"),
        ), 2026)
        assertEquals(listOf("a", "d"), songs.map { it.id })
    }

    @Test fun mergedCopiesTakeTheEarliestRealYearAndTheLatestAddition() {
        val copies = listOf(
            t("sp", "Song", "Band", year = 2011, added = 100),
            t("yt", "Song", "Band", year = 0, added = 900),
            t("dz", "Song", "Band", year = 1979, added = 500),
            // A year that cannot be (a service's placeholder) is not the earliest.
            t("xx", "Song", "Band", year = 1800, added = 200),
        )
        val merged = Wrapped.songs(copies, 2026).single()
        assertEquals("sp", merged.id)
        assertEquals(1979, merged.year)
        assertEquals(900L, merged.addedAt)
        val others = (1..5).map { t("o$it", "Other $it", "Band $it", year = 2020, added = 50) }
        val s = Wrapped.compute(copies + others, 2026)
        assertEquals(6, s.trackCount)
        assertEquals("Song", s.oldest?.title)
        assertEquals(1979, s.oldest?.year)
        assertEquals("Song", s.newest?.title)
        assertEquals(900L, s.newest?.addedAt)
        assertEquals(listOf(2020, 1970), s.decades.map { it.decade })
        // Five of six songs from 2020: the median year is 2020, the copies of Song counted once.
        assertEquals(2020, s.medianYear)
    }

    @Test fun theSameSongInTwoPlaylistsOfOneServiceIsOne() {
        val s = Wrapped.compute(listOf(t("1", "Song", "Band"), t("1", "Song", "Band"), t("2", "Song", "Band")), 2026)
        assertEquals(1, s.trackCount)
    }

    @Test fun coverCandidatesAreTheFirstCopyOfEachSong() {
        val tracks = listOf(t("sp", "Song", "Band", "USAAA0000001"), t("yt", "song", "band"))
        assertEquals(listOf("sp"), Wrapped.coverCandidates(tracks).map { it.id })
    }
}
