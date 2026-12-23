package com.xlollx.songport.sync

import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.MusicProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // ------------------------------------------------------------ what is read

    private val liked = Playlist(MusicProvider.LIKED_ID, "Liked songs")
    private val shelf = HopbackLibrary.Shelf(liked, (1..70).map { Playlist("p$it", "List $it", trackCount = 10) })

    @Test fun everyPlaylistIsAFlagAndTheLikedSongsComeFirst() {
        val all = HopbackLibrary.toRead(shelf, Wrapped.LibraryPick("spotify"))
        assertEquals(HopbackLibrary.MAX_PLAYLISTS, all.size)
        assertEquals(MusicProvider.LIKED_ID, all.first().id)
        // A playlist made later joins by itself: the flag, not a list of ids.
        val later = shelf.copy(playlists = listOf(Playlist("new", "New")) + shelf.playlists)
        assertEquals("new", HopbackLibrary.toRead(later, Wrapped.LibraryPick("spotify"))[1].id)
        assertEquals(shelf.playlists.take(60).map { it.id }, HopbackLibrary.toRead(shelf, Wrapped.LibraryPick("spotify", liked = false)).map { it.id })
        // No choice kept: the whole library, as before.
        assertEquals(all, HopbackLibrary.toRead(shelf, null))
    }

    @Test fun aFilterReadsThePlaylistsPickedOnly() {
        val pick = Wrapped.LibraryPick("spotify", all = false, playlists = listOf("p3", "p70", "gone"))
        assertEquals(listOf(MusicProvider.LIKED_ID, "p3", "p70"), HopbackLibrary.toRead(shelf, pick).map { it.id })
        assertEquals(listOf("p3", "p70"), HopbackLibrary.toRead(shelf, pick.copy(liked = false)).map { it.id })
        // The limit applies to the selection: p70 is read although it is past the 60th playlist.
        assertTrue("p70" in HopbackLibrary.toRead(shelf, pick).map { it.id })
        // Only the liked songs.
        assertEquals(listOf(MusicProvider.LIKED_ID), HopbackLibrary.toRead(shelf, Wrapped.LibraryPick("x", all = false)).map { it.id })
        assertFalse(Wrapped.LibraryPick("x", all = false, liked = false).reads)
    }

    @Test fun whatIsKeptSaysHowManyPlaylistsAndTheLikedSongs() {
        assertEquals(Wrapped.Library("Spotify"), HopbackLibrary.kept("Spotify", shelf, Wrapped.LibraryPick("spotify")))
        assertEquals(Wrapped.Library("Spotify", 2, false), HopbackLibrary.kept("Spotify", shelf, Wrapped.LibraryPick("spotify", false, listOf("p1", "p2", "gone"), false)))
        // No liked songs on the service: none left out.
        assertTrue(HopbackLibrary.kept("KKBOX", shelf.copy(liked = null), Wrapped.LibraryPick("kkbox", liked = false)).whole)
    }

    @Test fun upToAddsTheCountsTold() {
        val pick = Wrapped.LibraryPick("spotify", all = false, playlists = listOf("p1", "p2"))
        assertEquals(HopbackLibrary.Total(20, plusLiked = true), HopbackLibrary.upTo(shelf, pick))
        assertEquals(HopbackLibrary.Total(120, plusLiked = false), HopbackLibrary.upTo(shelf.copy(liked = liked.copy(trackCount = 100)), pick))
        assertNull(HopbackLibrary.upTo(shelf.copy(playlists = listOf(Playlist("p1", "No count"))), pick))
    }

    // ------------------------------------------------------------ what it was made from

    private fun saved(services: List<String>, libraries: List<Wrapped.Library> = emptyList(), period: String = "") = Wrapped.Saved(
        id = "x", madeAt = 1, year = 2026, trackCount = 10, services = services.map { Wrapped.Service(it.lowercase(), it) }, libraries = libraries, period = period,
    )

    @Test fun partsFollowTheServicesAndCountAServiceWithoutAChoiceWhole() {
        val w = saved(listOf("Spotify", "YouTube Music"), listOf(Wrapped.Library("Spotify", 4)))
        assertEquals(listOf(Wrapped.Library("Spotify", 4), Wrapped.Library("YouTube Music")), Wrapped.parts(w))
        // TIDAL's artists put first (withArtists) reorder the services, not the parts' names.
        assertEquals(listOf(Wrapped.Library("TIDAL"), Wrapped.Library("Spotify", 4)), Wrapped.parts(w.copy(services = listOf(Wrapped.Service("tidal", "TIDAL")) + w.services.take(1))))
        assertTrue(Wrapped.parts(saved(listOf("Last.fm"), period = "year")).isEmpty())
        // Two accounts of one service: one part.
        assertEquals(listOf(Wrapped.Library("Spotify", 5, true)), Wrapped.parts(saved(listOf("Spotify"), listOf(Wrapped.Library("Spotify", 2, false), Wrapped.Library("Spotify", 3)))))
    }

    @Test fun aHopbackKeepsTheLibrariesOnlyWhenOneWasFiltered() {
        val s = Wrapped.compute(listOf(t("1", "Song", "Band")), 2026)
        val svc = listOf(Wrapped.Service("spotify", "Spotify"))
        assertTrue(Wrapped.save(s, svc, 2026, 1, libraries = listOf(Wrapped.Library("Spotify"))).libraries.isEmpty())
        assertEquals(listOf(Wrapped.Library("Spotify", 4)), Wrapped.save(s, svc, 2026, 1, libraries = listOf(Wrapped.Library("Spotify", 4))).libraries)
        // Kept through the store's JSON.
        val w = Wrapped.save(s, svc, 2026, 1, libraries = listOf(Wrapped.Library("Spotify", 4, false)))
        val back = com.xlollx.songport.net.json.decodeFromString(Wrapped.Saved.serializer(), com.xlollx.songport.net.json.encodeToString(Wrapped.Saved.serializer(), w))
        assertEquals(w, back)
    }

    // ------------------------------------------------------------ the libraries offered

    private fun svc(id: String, family: String = id) = object : MusicProvider by com.xlollx.songport.providers.LocalFilesProvider {
        override val id = id
        override val serviceId = id.substringBefore('@')
        override val displayName = family
        override val familyName = family
        override val category get() = com.xlollx.songport.providers.ServiceCatalog.info(serviceId).category
    }

    /** Spotify's library is offered next to its listening; one route of a service stands for its others, two accounts are two. */
    @Test fun everyMusicServiceOffersItsLibraryOnceARoute() {
        val spotify = svc("spotify", "Spotify"); val web = svc("spotifyweb", "Spotify (web)"); val second = svc("spotify@2", "Spotify")
        val ytm = svc("ytmusic", "YouTube Music")
        assertEquals(listOf("spotify", "spotify@2", "ytmusic"), Listening.libraryServices(listOf(spotify, web, second, ytm)).map { it.id })
    }

    /** A list that cannot be read is counted, not passed over in silence; none read at all is the failure, not an empty library. */
    @Test fun listsThatCannotBeReadAreCounted() = kotlinx.coroutines.runBlocking {
        val lists = (1..5).map { Playlist("p$it", "P$it") }
        val song = Track("s", "Song", listOf("Band"))
        val steps = ArrayList<Pair<Int, Int>>()
        val some = HopbackLibrary.read(lists, { d, t -> steps += d to t }) { if (it.id in listOf("p2", "p4")) throw java.io.IOException("timeout ${it.id}") else listOf(song) }
        assertEquals(2, some.unread)
        assertEquals(3, some.orThrow().tracks.size)
        assertEquals((0..5).map { it to 5 }, steps)
        val none = HopbackLibrary.read(lists) { throw java.io.IOException("timeout ${it.id}") }
        assertEquals(5, none.unread)
        assertEquals("timeout p1", runCatching { none.orThrow() }.exceptionOrNull()?.message)
        // Every list read and all of them empty: an empty library, as before.
        assertEquals(0, HopbackLibrary.read(lists) { emptyList() }.orThrow().tracks.size)
        // Leaving is not a failure of a list.
        assertTrue(runCatching { HopbackLibrary.read(lists) { throw kotlinx.coroutines.CancellationException("left") } }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
    }
}
