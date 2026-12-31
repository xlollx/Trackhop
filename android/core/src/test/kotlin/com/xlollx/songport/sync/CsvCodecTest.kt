package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CsvCodecTest {
    @Test fun roundTrip() {
        val tracks = listOf(
            Track("1", "Hello, World", listOf("A", "B"), "Album \"X\"", 200_000, "ISRC1"),
            Track("2", "Multi\nline", listOf("C"), "", 0, null),
        )
        val parsed = CsvCodec.parse(CsvCodec.encode(tracks))
        assertEquals(2, parsed.size)
        assertEquals("Hello, World", parsed[0].title)
        assertEquals(listOf("A", "B"), parsed[0].artists)
        assertEquals("Album \"X\"", parsed[0].album)
        assertEquals(200_000L, parsed[0].durationMs)
        assertEquals("ISRC1", parsed[0].isrc)
        assertEquals("Multi\nline", parsed[1].title)
        assertEquals(0L, parsed[1].durationMs)
    }

    @Test fun exportifyHeaders() {
        val csv = "Track URI,Track Name,Album Name,Artist Name(s),Release Date,Duration (ms),ISRC\n" +
            "spotify:track:1,Get Lucky,Random Access Memories,\"Daft Punk, Pharrell Williams\",2013,369626,GBTDF1300003\n"
        val p = CsvCodec.parse(csv)
        assertEquals(1, p.size)
        assertEquals("Get Lucky", p[0].title)
        assertEquals(listOf("Daft Punk", "Pharrell Williams"), p[0].artists)
        assertEquals(369_626L, p[0].durationMs)
        assertEquals("GBTDF1300003", p[0].isrc)
    }

    @Test fun semicolonAndMmSs() {
        val csv = "Titolo;Artista;Durata\nVolare;Domenico Modugno;3:31\n"
        val p = CsvCodec.parse(csv)
        assertEquals("Volare", p[0].title)
        assertEquals(211_000L, p[0].durationMs)
    }

    @Test fun stableIds() {
        val a = CsvCodec.withStableId(Track("", "Song (Remastered)", listOf("Band")))
        val b = CsvCodec.withStableId(Track("zzz", "song", listOf("The Band")))
        val c = CsvCodec.withStableId(Track("", "Other", listOf("Band")))
        assertEquals(a.id, b.id)
        assertNotEquals(a.id, c.id)
    }

    @Test fun safeNames() {
        assertEquals("My_ Playlist", CsvCodec.safeName("My/ Playlist"))
        assertEquals("playlist", CsvCodec.safeName("   "))
    }

    @Test fun shortTracksKeepTheirMilliseconds() {
        // An 8-second interlude in our own file is 8000 ms, not 8000 seconds (it then matched nothing).
        val parsed = CsvCodec.parse(CsvCodec.encode(listOf(Track("1", "Intro", listOf("A"), "", 8_000))))
        assertEquals(8_000L, parsed[0].durationMs)
        assertEquals(4_500L, CsvCodec.parse("Track Name,Artist Name(s),Duration (ms)\nIntro,A,4500\n")[0].durationMs)
        // Without a unit in the header the old guess stays: small numbers are seconds.
        assertEquals(240_000L, CsvCodec.parse("title,artist,duration\nX,A,240\n")[0].durationMs)
    }

    @Test fun withoutRatingsTheFileIsAsBefore() {
        val tracks = listOf(Track("1", "Volare", listOf("Domenico Modugno"), "Nel blu", 200_000, "ITA1"))
        assertEquals("title,artist,album,duration_ms,isrc\r\nVolare,Domenico Modugno,Nel blu,200000,ITA1\r\n", CsvCodec.encode(tracks))
    }

    @Test fun ratingsTravelInTheirOwnColumns() {
        val tracks = listOf(
            Track("1", "Volare", listOf("Domenico Modugno"), "Nel blu", 200_000, rating = 4, albumRating = 5),
            Track("2", "Azzurro", listOf("Paolo Conte"), durationMs = 180_000),
            Track("3", "Caruso", listOf("Lucio Dalla"), albumRating = 3),
        )
        val text = CsvCodec.encode(tracks)
        assertEquals("title,artist,album,duration_ms,isrc,rating,album_rating", text.lineSequence().first())
        val back = CsvCodec.parse(text)
        assertEquals(listOf(4, 0, 0), back.map { it.rating })
        assertEquals(listOf(5, 0, 3), back.map { it.albumRating })
        // The same song with or without stars keeps its id: matches saved before still hold.
        assertEquals(CsvCodec.parse(CsvCodec.encode(tracks.map { it.copy(rating = 0, albumRating = 0) })).map { it.id }, back.map { it.id })
    }

    @Test fun ratingsWithPodcastColumnsToo() {
        val tracks = listOf(Track("1", "Show", listOf("Pub"), feedUrl = "https://f.example/rss", rating = 2))
        val text = CsvCodec.encode(tracks)
        assertEquals("title,artist,album,duration_ms,isrc,feed_url,itunes_id,rating,album_rating", text.lineSequence().first())
        assertEquals(2, CsvCodec.parse(text).single().rating)
    }

    @Test fun yearGenreAndComposerTravelInTheirOwnColumns() {
        val tracks = listOf(
            Track("1", "Aria", listOf("Glenn Gould"), "Goldberg Variations", year = 1981, genre = "Classical", composer = "J.S. Bach, arr."),
            Track("2", "Azzurro", listOf("Paolo Conte")),
        )
        val text = CsvCodec.encode(tracks)
        assertEquals("title,artist,album,duration_ms,isrc,year,genre,composer", text.lineSequence().first())
        val back = CsvCodec.parse(text)
        assertEquals(listOf(1981, 0), back.map { it.year })
        assertEquals(listOf("Classical", ""), back.map { it.genre })
        assertEquals(listOf("J.S. Bach, arr.", ""), back.map { it.composer })
        // Only the columns a track has: a genre alone adds only its own.
        assertEquals("title,artist,album,duration_ms,isrc,genre", CsvCodec.encode(listOf(Track("1", "X", genre = "Pop"))).lineSequence().first())
        // With the other optional columns too, in any order.
        val all = CsvCodec.parse("title,artist,album,duration_ms,isrc,rating,album_rating,path,composer,genre\r\nAria,Glenn Gould,,,,4,,/m/a.flac,Bach,Classical\r\n").single()
        assertEquals(listOf("4", "/m/a.flac", "Bach", "Classical"), listOf(all.rating.toString(), all.path, all.composer, all.genre))
    }

    @Test fun anOldFileWithoutTheNewColumnsReadsAsBefore() {
        val old = CsvCodec.parse("title,artist,album,duration_ms,isrc,rating,album_rating\r\nVolare,Domenico Modugno,Nel blu,200000,ITA1,4,\r\n").single()
        assertEquals(listOf("Volare", "Nel blu", "4"), listOf(old.title, old.album, old.rating.toString()))
        assertEquals(Triple(0, "", ""), Triple(old.year, old.genre, old.composer))
        // A file from elsewhere with such columns is read as it always was.
        val other = CsvCodec.parse("Title,Artist,Genre,Composer,Year\nVolare,Domenico Modugno,Pop,Migliacci,1958\n").single()
        assertEquals(Triple(0, "", ""), Triple(other.year, other.genre, other.composer))
    }

    @Test fun aRatingColumnInAnotherFileIsNotRead() {
        val csv = "Title,Artist,Rating,Album Rating\nVolare,Domenico Modugno,5,4\n"
        val p = CsvCodec.parse(csv).single()
        assertEquals(0, p.rating)
        assertEquals(0, p.albumRating)
        assertEquals("Volare", p.title)
    }

    /**
     * The id a song from a file has, written out: a sync finds by it the songs ignored, the matches
     * chosen by hand and the choices of the review. A change here (how artists are split, how titles and
     * names are folded) gives every sync from a file new ids, and those songs come back to be fixed: it
     * needs a step that carries the old ids over, or a good reason.
     */
    @Test fun theIdsOfSongsFromFilesDoNotChange() {
        fun id(artist: String, title: String) = CsvCodec.parse("title,artist\n\"$title\",\"$artist\"\n").single().id
        val got = listOf(
            "AC/DC" to "Thunderstruck", "Simon & Garfunkel" to "The Boxer", "A, B" to "Song", "B, A" to "Song", "Daft Punk feat. Pharrell Williams" to "Get Lucky",
            "Tyler, The Creator" to "EARFQUAKE", "K/DA" to "POP/STARS", "The Beatles" to "Yesterday (Remastered 2011)", "Beyoncé" to "Café Noir", "米津玄師" to "Lemon",
        ).map { (a, t) -> "$a|$t|${id(a, t)}" }
        val m3u = PlaylistFiles.parseM3u("#EXTM3U\n#EXTINF:200,The Beatles - Yesterday (Remastered 2011)\nmusic/1.mp3\n").single().id
        val written = """
            AC/DC|Thunderstruck|9d0ce323f6613aa9
            Simon & Garfunkel|The Boxer|1e84bf36c4508475
            A, B|Song|4dcb9895e1844727
            B, A|Song|4dcb9895e1844727
            Daft Punk feat. Pharrell Williams|Get Lucky|c61199551e1daa09
            Tyler, The Creator|EARFQUAKE|cdce235e4000eacf
            K/DA|POP/STARS|adfff17730387678
            The Beatles|Yesterday (Remastered 2011)|812db4cd6cf66c4a
            Beyoncé|Café Noir|cf2682d861bea85b
            米津玄師|Lemon|056c2959caef096a
            m3u|812db4cd6cf66c4a
        """.trimIndent()
        assertEquals(written, (got + "m3u|$m3u").joinToString("\n"))
    }

    /** An export says which song it is on its service, when it was added and by whom; brought back, it says it still. */
    @Test fun `an export carries the exact ids, the dates and who added`() {
        val at = java.time.Instant.parse("2024-03-01T10:00:00Z").toEpochMilli()
        val read = listOf(Track("a:1", "One", listOf("A"), addedAt = at, addedBy = "friend"), Track("b2", "Two", listOf("B")))
        val out = CsvCodec.encode(read, from = "spotify")
        assertEquals("title,artist,album,duration_ms,isrc,service,track_id,added_at,added_by", out.lineSequence().first())
        val back = CsvCodec.parse(out)
        assertEquals(listOf("spotify:a:1", "spotify:b2"), back.map { it.idOn })
        assertEquals(listOf(at, 0L), back.map { it.addedAt })
        assertEquals(listOf("friend", ""), back.map { it.addedBy })
        // Kept as a File playlist and exported again: the same text.
        assertEquals(out, CsvCodec.encode(back))
        // What Trackhop keeps by itself (backups) is written as before, and a stranger's columns of that name say nothing.
        assertEquals("title,artist,album,duration_ms,isrc", CsvCodec.encode(read).lineSequence().first())
        assertEquals(null, CsvCodec.parse("title,artist,service,track_id\nOne,A,spotify,x\n").single().idOn)
    }
}
