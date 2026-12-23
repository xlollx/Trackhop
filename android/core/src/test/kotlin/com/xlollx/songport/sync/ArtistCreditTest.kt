package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.net.json
import com.xlollx.songport.providers.LocalFilesProvider.Export as E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An artist credit read from a playlist file is written back, and shown, as the file had it: "AC/DC" was
 * written "AC, DC", "Simon & Garfunkel" came back from a file that said "Drake & Future" as "Drake, Future".
 * The names in a credit are still split for matching, as before.
 */
class ArtistCreditTest {
    /** Credits as files write them, and the names the readers take from each (what matching compares). */
    private val credits = listOf(
        "AC/DC" to listOf("AC/DC"),
        "Simon & Garfunkel" to listOf("Simon & Garfunkel"),
        "Earth, Wind & Fire" to listOf("Earth, Wind & Fire"),
        "Tyler, The Creator" to listOf("Tyler, The Creator"),
        "Nick Cave & The Bad Seeds" to listOf("Nick Cave & The Bad Seeds"),
        "M/A/R/R/S" to listOf("M/A/R/R/S"),
        "Drake, Future" to listOf("Drake", "Future"),
        "Drake & Future" to listOf("Drake", "Future"),
        "Guè, ANNA, Sfera Ebbasta" to listOf("Guè", "ANNA", "Sfera Ebbasta"),
        "Daft Punk; Pharrell Williams" to listOf("Daft Punk", "Pharrell Williams"),
        "Elton John/Kiki Dee" to listOf("Elton John", "Kiki Dee"),
        "Queen / David Bowie" to listOf("Queen", "David Bowie"),
        "周杰伦/费玉清" to listOf("周杰伦", "费玉清"),
        "Simon & Garfunkel, Paul McCartney" to listOf("Simon & Garfunkel", "Paul McCartney"),
        "A feat. B" to listOf("A feat. B"),
        "Calvin Harris feat. Dua Lipa" to listOf("Calvin Harris feat. Dua Lipa"),
    )

    /** Trackhop's own CSV with a song for each credit. */
    private val csv = "title,artist,album,duration_ms,isrc\r\n" +
        credits.mapIndexed { i, (credit, _) -> "Song $i,${CsvCodec.quote(credit)},Album $i,${200_000 + i * 1000},\r\n" }.joinToString("")

    @Test fun anActStaysOneNameAndSeveralArtistsAreStillSeveral() {
        for ((credit, names) in credits) assertEquals(credit, names, CsvCodec.splitArtists(credit))
        // A "/" with no space around it is part of a name next to one or two characters, a separator otherwise.
        assertEquals(listOf("+/-"), CsvCodec.splitArtists("+/-"))
        assertEquals(listOf("AC/DC", "Ozzy Osbourne"), CsvCodec.splitArtists("AC/DC, Ozzy Osbourne"))
        assertEquals(listOf("Wham!", "George Michael"), CsvCodec.splitArtists("Wham!/George Michael"))
        assertEquals(listOf("Mahmood", "Blanco"), CsvCodec.splitArtists("Mahmood & Blanco"))
        // Guests in an artist field are split where matching looks for them, as before.
        assertEquals(listOf("a", "b"), Matcher.people(Track("", "Song", listOf("A feat. B"))))
        assertEquals(listOf("calvin harris", "dua lipa"), Matcher.people(Track("", "Song", listOf("Calvin Harris feat. Dua Lipa"))))
        assertEquals(listOf("gue", "anna", "sfera ebbasta"), Matcher.people(Track("", "Song", CsvCodec.splitArtists("Guè, ANNA, Sfera Ebbasta"))))
        // An act is one name wherever a name is split by separators alone.
        for (act in listOf("AC/DC", "Tyler, The Creator")) {
            assertTrue(act, Matcher.oneAct(act))
            assertNull(act, Matcher.primaryArtist(act))
            assertEquals(act, listOf(act), TitleParser.splitArtists(act))
            assertEquals(act, listOf(act), RadioTitles.track("$act - Some Song")!!.artists)
        }
    }

    @Test fun aFileIsReadWithItsCredits() {
        val read = CsvCodec.parse(csv)
        assertEquals(credits.map { it.second }, read.map { it.artists })
        assertEquals(credits.map { it.first }, read.map { it.artistLine })
        // Kept only where the names joined with ", " would read otherwise.
        assertNull(read[0].artistCredit)
        assertNull(read[6].artistCredit)
        assertEquals("Drake & Future", read[7].artistCredit)
        assertEquals("Drake & Future – Song 7", read[7].toString())
    }

    /** [text] read back as the format [f] it was written in (a text file whose first lines have a comma reads as a CSV by its name alone). */
    private fun readBack(f: E, text: String): List<Track> =
        if (f == E.TXT) PlaylistFiles.withLayout(PlaylistFiles.parseText(text), PlaylistFiles.NameLayout.AUTO) else PlaylistFiles.parse("mix.${f.extension}", text)

    @Test fun everyFormatWritesTheCreditBackAsTheFileHadIt() {
        val read = CsvCodec.parse(csv)
        for (f in E.entries.filter { it != E.OPML }) {
            val text = f.encode("Mix", read)
            val back = readBack(f, text)
            assertEquals(f.name, credits.map { it.first }, back.map { it.artistLine })
            // Written again from what it reads back as, the file is the same.
            assertEquals(f.name, text, f.encode("Mix", back))
            for (mangled in listOf("AC, DC", "M, A, R", "Simon, Garfunkel", "Earth, Wind, Fire", "Drake, Future - Song 7", "Elton John, Kiki Dee"))
                assertFalse("${f.name}: $mangled", text.contains(mangled))
        }
        // The names of a split credit come back split, wherever the format reads them so (JSPF's creator is one credit line).
        for (f in listOf(E.CSV, E.M3U, E.XSPF, E.WPL, E.TXT, E.SOUNDIIZ)) {
            assertEquals(f.name, credits.map { it.second }, readBack(f, f.encode("Mix", read)).map { it.artists })
        }
        assertEquals(credits.map { listOf(it.first) }, PlaylistFiles.parse("mix.jspf", E.JSPF.encode("Mix", read)).map { it.artists })

        val written = E.CSV.encode("Mix", read)
        assertEquals("A file in Trackhop's own columns comes back byte for byte", csv, written)
        assertTrue(written.contains("Song 0,AC/DC,Album 0"))
        assertTrue(written.contains("Song 2,\"Earth, Wind & Fire\",Album 2"))
        assertTrue(E.M3U.encode("Mix", read).contains("#EXTINF:200,AC/DC - Song 0\r\nAC/DC - Song 0\r\n"))
        assertTrue(E.M3U.encode("Mix", read).contains("#EXTINF:207,Drake & Future - Song 7\r\n"))
        assertTrue(E.XSPF.encode("Mix", read).contains("<creator>Simon &amp; Garfunkel</creator>"))
        assertTrue(E.JSPF.encode("Mix", read).contains("\"creator\": \"Tyler, The Creator\""))
        assertTrue(E.WPL.encode("Mix", read).contains("trackArtist=\"Earth, Wind &amp; Fire\""))
        assertTrue(E.TXT.encode("Mix", read).contains("Guè, ANNA, Sfera Ebbasta - Song 8\n"))
    }

    @Test fun namesFilesAndLibrariesKeepTheirCreditsToo() {
        val m3u = PlaylistFiles.parse("a.m3u", "#EXTM3U\n#EXTINF:292,AC/DC - Thunderstruck\nx.mp3\n#EXTINF:237,Drake & Future - Life Is Good\ny.mp3\n")
        assertEquals(listOf(listOf("AC/DC"), listOf("Drake", "Future")), m3u.map { it.artists })
        assertEquals(listOf("AC/DC", "Drake & Future"), m3u.map { it.artistLine })
        val pls = PlaylistFiles.parse("a.pls", "[playlist]\nFile1=x.mp3\nTitle1=Simon & Garfunkel - The Boxer\nLength1=308\nNumberOfEntries=1\n")
        assertEquals(listOf("Simon & Garfunkel"), pls.single().artists)
        val text = PlaylistFiles.parseText("Earth, Wind & Fire - September\nDaft Punk; Pharrell Williams - Get Lucky\n")
        assertEquals(listOf("Earth, Wind & Fire", "Daft Punk; Pharrell Williams"), text.map { it.artistLine })
        val path = PlaylistFiles.fromPath("Music/Drake/What a Time to Be Alive/03 Drake & Future - Diamonds Dancing.mp3")
        assertEquals(listOf("Drake & Future", "Diamonds Dancing", "What a Time to Be Alive"), listOf(path.artistLine, path.title, path.album))
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <plist version="1.0"><dict>
            <key>Tracks</key>
            <dict>
              <key>1</key>
              <dict><key>Track ID</key><integer>1</integer><key>Name</key><string>Highway to Hell</string><key>Artist</key><string>AC/DC</string></dict>
              <key>2</key>
              <dict><key>Track ID</key><integer>2</integer><key>Name</key><string>Life Is Good</string><key>Artist</key><string>Drake &amp; Future</string></dict>
            </dict>
            </dict></plist>
        """.trimIndent()
        val library = PlaylistFiles.parse("Library.xml", xml)
        assertEquals(listOf(listOf("AC/DC"), listOf("Drake", "Future")), library.map { it.artists })
        assertEquals(listOf("AC/DC", "Drake & Future"), library.map { it.artistLine })
        val pattern = NamePatterns.compileAll(listOf("{artist} - {title}"))
        assertEquals("Drake & Future", PlaylistFiles.parse("a.m3u", "Drake & Future - Life Is Good.mp3\n", PlaylistFiles.NameLayout.CUSTOM, pattern).single().artistLine)
    }

    @Test fun anotherListOfNamesIsWrittenAsItsNames() {
        val t = CsvCodec.parse("title,artist\nLife Is Good,Drake & Future\n").single()
        assertEquals("Drake & Future", t.artistLine)
        // Once the names are not the credit's, the credit is not written: the names are.
        assertEquals("Drake", t.copy(artists = listOf("Drake")).artistLine)
        assertEquals("Drake, Future, Lil Baby", t.copy(artists = listOf("Drake", "Future", "Lil Baby")).artistLine)
        assertEquals("Future, Drake", t.copy(artists = listOf("Future", "Drake")).artistLine)
        assertEquals("DRAKE, Future", t.copy(artists = listOf("DRAKE", "Future")).artistLine)
        // A track that is not from a file is as it always was.
        assertEquals("Drake, Future", Track("1", "Life Is Good", listOf("Drake", "Future")).artistLine)
        assertEquals("Drake, Future – Life Is Good", Track("1", "Life Is Good", listOf("Drake", "Future")).toString())
    }

    @Test fun theCreditChangesNeitherTheIdNorTheMatch() {
        val read = CsvCodec.parse("title,artist\nLife Is Good,Drake & Future\nLife Is Good,\"Drake, Future\"\n")
        assertEquals(read[0].id, read[1].id)
        assertEquals(read[0].id, CsvCodec.withStableId(Track("", "Life Is Good", listOf("Drake", "Future"))).id)
        val spotify = Track("s", "Life Is Good", listOf("Future", "Drake"), durationMs = 237_000)
        for (t in read) assertTrue(Matcher.score(t.copy(durationMs = 237_000), spotify) >= Matcher.REVIEW_THRESHOLD)
        // An act read whole from a file is the service's one artist, no longer two names that each half match.
        for (act in listOf("AC/DC", "Tyler, The Creator")) {
            val file = CsvCodec.parse("title,artist\nSong,${CsvCodec.quote(act)}\n").single()
            assertEquals(act, 1.0, Matcher.artistScore(file.artists, listOf(act)), 0.0)
            assertEquals(act, file.id, CsvCodec.withStableId(Track("", "Song", listOf(act))).id)
        }
        val guests = CsvCodec.parse("title,artist\nOne Kiss,Calvin Harris feat. Dua Lipa\n").single()
        assertTrue(Matcher.score(guests, Track("s", "One Kiss", listOf("Calvin Harris", "Dua Lipa"))) >= Matcher.REVIEW_THRESHOLD)
    }

    @Test fun theCreditIsSavedOnlyWhereThereIsOne() {
        val (credited, plain) = CsvCodec.parse("title,artist\nLife Is Good,Drake & Future\nThunderstruck,AC/DC\n")
        val text = json.encodeToString(Track.serializer(), credited)
        assertTrue(text, text.contains("\"artistCredit\":\"Drake & Future\""))
        assertEquals(credited, json.decodeFromString(Track.serializer(), text))
        assertEquals("Drake & Future", json.decodeFromString(Track.serializer(), text).artistLine)
        assertFalse(json.encodeToString(Track.serializer(), plain).contains("artistCredit"))
        // A track saved before the credit existed reads as it did.
        assertNull(json.decodeFromString(Track.serializer(), """{"id":"1","title":"T","artists":["A","B"]}""").artistCredit)
    }
}
