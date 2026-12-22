package com.xlollx.songport.ui

import com.xlollx.songport.data.Settings
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.HopbackLibrary
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.sync.Wrapped.LibraryPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Make a new Hopback from": one listening source or several libraries, never both; what is kept; the lines that say it. */
class HopbackSourcesTest {
    // ------------------------------------------------------------ the choice

    @Test fun aListeningSourceAndTheLibrariesNeverMix() {
        val libs = HopbackSelection().toggle("spotify").toggle("ytmusic")
        assertEquals(listOf("spotify", "ytmusic"), libs.libraries.map { it.connector })
        assertNull(libs.source)
        val heard = libs.listen(Listening.Source.LASTFM)
        assertEquals(Listening.Source.LASTFM, heard.source)
        assertTrue(heard.libraries.isEmpty())
        // Ticking a library clears the listening source.
        val back = heard.toggle("spotify")
        assertNull(back.source)
        assertEquals(listOf(LibraryPick("spotify")), back.libraries)
        // Unticking the last one leaves nothing: "Make Hopback" stays grey.
        assertTrue(back.toggle("spotify").isEmpty)
        assertFalse(back.isEmpty)
    }

    @Test fun aFilterReplacesWhatWasPickedOnItsService() {
        val sel = HopbackSelection().toggle("spotify").toggle("ytmusic")
        val filtered = sel.with(LibraryPick("spotify", all = false, playlists = listOf("a", "b")))
        assertEquals(listOf(LibraryPick("spotify", false, listOf("a", "b")), LibraryPick("ytmusic")), filtered.libraries)
        // A filter on a service not ticked ticks it, and clears a listening source.
        assertEquals(listOf("tidal"), HopbackSelection(Listening.Source.LASTFM).with(LibraryPick("tidal", liked = false)).libraries.map { it.connector })
    }

    @Test fun theChoiceIsKeptInTheSettings() {
        val st = Settings()
        val libs = HopbackSelection(libraries = listOf(LibraryPick("spotify", false, listOf("a")), LibraryPick("ytmusic")))
        val kept = libs.saved(st, Listening.Period.YEAR)
        assertEquals(WRAPPED_FROM_LIBRARIES, kept.wrappedSource)
        assertEquals(libs.libraries, kept.hopbackLibraries)
        assertEquals(libs, hopbackSelection(kept, listOf(Listening.Source.LASTFM), listOf("spotify", "ytmusic")))
        // A listening source keeps its period, and the libraries picked last for next time.
        val heard = HopbackSelection(Listening.Source.LASTFM).saved(kept, Listening.Period.YEAR)
        assertEquals("lastfm", heard.wrappedSource)
        assertEquals(Listening.Period.YEAR.key, heard.wrappedPeriod)
        assertEquals(libs.libraries, heard.hopbackLibraries)
        assertEquals(HopbackSelection(Listening.Source.LASTFM), hopbackSelection(heard, listOf(Listening.Source.LASTFM), listOf("spotify")))
    }

    @Test fun whatWasKeptIsReadAmongWhatIsConnectedNow() {
        val picks = listOf(LibraryPick("spotify", false, listOf("a")), LibraryPick("gone"))
        // A service no longer connected drops out; none left: the best listening source.
        assertEquals(listOf(LibraryPick("spotify", false, listOf("a"))), hopbackSelection(WRAPPED_FROM_LIBRARIES, picks, emptySet(), emptyList(), listOf("spotify")).libraries)
        assertEquals(Listening.Source.LASTFM, hopbackSelection(WRAPPED_FROM_LIBRARIES, picks, emptySet(), listOf(Listening.Source.LASTFM), listOf("ytmusic")).source)
        // The choices of older versions: one service's library, the playlists of every service not left out.
        assertEquals(listOf(LibraryPick("kkbox")), hopbackSelection("library:kkbox", emptyList(), emptySet(), listOf(Listening.Source.LASTFM), listOf("kkbox", "ytmusic")).libraries)
        assertEquals(listOf(LibraryPick("spotify")), hopbackSelection(WRAPPED_FROM_PLAYLISTS, emptyList(), setOf("ytmusic"), listOf(Listening.Source.LASTFM), listOf("spotify", "ytmusic")).libraries)
        // Nothing chosen: the best listening source, else every library.
        assertEquals(Listening.Source.LASTFM, hopbackSelection("", emptyList(), emptySet(), listOf(Listening.Source.LASTFM), listOf("spotify")).source)
        assertEquals(listOf("spotify", "ytmusic"), hopbackSelection("", emptyList(), emptySet(), emptyList(), listOf("spotify", "ytmusic")).libraries.map { it.connector })
    }

    // ------------------------------------------------------------ the lines

    private val words = HopbackWords(
        wholeLibrary = { "From your playlists and liked songs on $it" },
        playlists = { if (it == 1) "1 playlist" else "$it playlists" },
        playlistsNoLiked = { "$it playlists, without liked songs" },
        noLiked = "without liked songs",
        likedOnly = "liked songs only",
        two = { a, b -> "$a + $b" },
        more = { a, n -> "$a + $n other services" },
        labelOne = { "From $it" },
        labelTwo = { a, b -> "From $a and $b" },
        labelMore = { a, n -> "From $a and $n other services" },
        labelDetail = { a, d -> "$a ($d)" },
    )
    private val spotify4 = Wrapped.Library("Spotify", 4)
    private val ytm = Wrapped.Library("YouTube Music")

    /** Variant A, as the approved table says it. */
    @Test fun theFirstCardNamesTheServicesAndWhereTheyWereFiltered() {
        assertEquals("From your playlists and liked songs on Spotify", words.fromLine(listOf(Wrapped.Library("Spotify"))))
        assertEquals("Spotify · 4 playlists", words.fromLine(listOf(spotify4)))
        assertEquals("Spotify + YouTube Music", words.fromLine(listOf(Wrapped.Library("Spotify"), ytm)))
        assertEquals("Spotify · 4 playlists + YouTube Music", words.fromLine(listOf(spotify4, ytm)))
        assertEquals("Spotify + 2 other services", words.fromLine(listOf(Wrapped.Library("Spotify"), ytm, Wrapped.Library("TIDAL"))))
        assertEquals("Spotify · 4 playlists, without liked songs", words.fromLine(listOf(spotify4.copy(liked = false))))
        // The cases the table leaves open: every playlist without the liked songs, the liked songs alone.
        assertEquals("Spotify · without liked songs", words.fromLine(listOf(Wrapped.Library("Spotify", liked = false))))
        assertEquals("Spotify · liked songs only", words.fromLine(listOf(Wrapped.Library("Spotify", 0))))
        assertNull(words.fromLine(emptyList()))
    }

    @Test fun theLabelFootSaysItInBrackets() {
        assertEquals("From Spotify (4 playlists) and YouTube Music", words.labelLine(listOf(spotify4, ytm)))
        assertEquals("From Spotify", words.labelLine(listOf(Wrapped.Library("Spotify"))))
        assertEquals("From Spotify (4 playlists, without liked songs)", words.labelLine(listOf(spotify4.copy(liked = false))))
        assertEquals("From Spotify (4 playlists) and 2 other services", words.labelLine(listOf(spotify4, ytm, Wrapped.Library("TIDAL"))))
        assertNull(words.labelLine(emptyList()))
    }

    @Test fun aSavedHopbackSaysWhatItWasMadeFrom() {
        val w = Wrapped.Saved(
            id = "x", madeAt = 1, year = 2026, trackCount = 10,
            services = listOf(Wrapped.Service("spotify", "Spotify"), Wrapped.Service("ytm", "YouTube Music")), libraries = listOf(spotify4),
        )
        assertEquals("Spotify · 4 playlists + YouTube Music", words.fromLine(Wrapped.parts(w)))
        // A Hopback made before the choice was kept: every service whole.
        assertEquals("Spotify + YouTube Music", words.fromLine(Wrapped.parts(w.copy(libraries = emptyList()))))
        assertEquals("Spotify · 2 playlists", words.fromLine(selectionParts(HopbackSelection(libraries = listOf(LibraryPick("sp", false, listOf("a", "b")))), mapOf("sp" to "Spotify"))))
    }

    @Test fun aTickedLibrarySaysWhatItReads() {
        val shelf = HopbackLibrary.Shelf(Playlist(MusicProvider.LIKED_ID, "Liked"), (1..23).map { Playlist("p$it", "P$it") })
        fun v(p: LibraryPick, s: HopbackLibrary.Shelf?) = playlistsValue(
            p, s, all = "all", allN = { "all ($it)" }, some = { n, of -> "$n of $of" }, none = "none", withLiked = { "$it + liked songs" }, likedOnly = "liked songs only",
        )
        assertEquals("all (23) + liked songs", v(LibraryPick("sp"), shelf))
        assertEquals("all + liked songs", v(LibraryPick("sp"), null))
        assertEquals("4 of 23 + liked songs", v(LibraryPick("sp", false, listOf("p1", "p2", "p3", "p4")), shelf))
        assertEquals("4 of 23", v(LibraryPick("sp", false, listOf("p1", "p2", "p3", "p4"), liked = false), shelf))
        assertEquals("liked songs only", v(LibraryPick("sp", false), shelf))
        // A service without liked songs says nothing of them.
        assertEquals("all (23)", v(LibraryPick("sp"), shelf.copy(liked = null)))
    }
}
