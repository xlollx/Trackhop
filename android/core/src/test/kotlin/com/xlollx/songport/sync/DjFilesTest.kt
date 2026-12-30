package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * What DJ programs write besides XML: rekordbox's text export (playlists and histories), Serato's history and
 * crates, Traktor's .nml. The files are made here, laid out as the programs lay them out, with invented songs.
 */
class DjFilesTest {
    private fun read(name: String, bytes: ByteArray) = PlaylistFiles.readStream(name, PlaylistFiles.reader(bytes.inputStream()))
    private fun titles(name: String, bytes: ByteArray) = read(name, bytes).map { it.title }

    private fun incomplete(name: String, bytes: ByteArray) {
        try { read(name, bytes); fail("$name of ${bytes.size} bytes was read") } catch (e: ItunesLibrary.Incomplete) { assertFalse(e.apple) }
    }

    private fun refused(why: DjFiles.Why, name: String, bytes: ByteArray) {
        try { read(name, bytes); fail("$name was read") } catch (e: DjFiles.Refused) { assertEquals(why, e.why) }
    }

    // ---------------------------------------------------------------- rekordbox text

    private val head = "#\tArtwork\tTrack Title\tArtist\tAlbum\tGenre\tBPM\tRating\tTime\tKey\tDate Added"
    private fun utf16(vararg lines: String) = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + lines.joinToString("") { it + "\r\n" }.toByteArray(Charsets.UTF_16LE)

    @Test fun rekordboxTextIsReadWithItsQuotesAndItsOrder() {
        val t = read("HISTORY 2026-01-02.txt", utf16(
            head,
            "2\t\tBlue \"Lamp\" (12\" Mix)\tNora Vale\tNight, Rooms\tHouse\t124.00\t*****\t06:10\t5A\t2026-01-01",
            "1\t\tTide\tThe Örsted Trio, Mina\tSea\t\t120.00\t     \t04:56\t6A\t2026-01-01",
            "3\t\tTide\tThe Örsted Trio, Mina\tSea\t\t120.00\t     \t1:04:56\t6A\t2026-01-01",
        ))
        // Sorted on screen by something else: the numbers give the order played back.
        assertEquals(listOf("Tide", "Blue \"Lamp\" (12\" Mix)", "Tide"), t.map { it.title })
        assertEquals(listOf("The Örsted Trio", "Mina"), t[0].artists)
        assertEquals("Night, Rooms", t[1].album)
        assertEquals("House", t[1].genre)
        assertEquals(listOf(296_000L, 370_000L, 3_896_000L), t.map { it.durationMs })
    }

    @Test fun rekordboxColumnsAreToldByTheirNames() {
        val t = read("set.txt", utf16("#\tArtist\tYear\tTrack Title", "1\tNora Vale\t2019\tTide"))
        assertEquals("Tide" to 2019, t.single().title to t.single().year)
        // In another language there is no telling: never a playlist of wrong titles.
        refused(DjFiles.Why.REKORDBOX_COLUMNS, "set.txt", utf16("#\tCover\tTitel\tInterpret\tDauer", "1\t\tTide\tNora Vale\t04:00"))
    }

    @Test fun rekordboxTextCutShortIsRefused() {
        val whole = utf16(head, "1\t\tTide\tNora\tSea\t\t120\t\t04:56\t6A\t2026-01-01", "2\t\tLamp\tNora\tSea\t\t120\t\t04:56\t6A\t2026-01-01")
        assertEquals(2, read("a.txt", whole).size)
        incomplete("a.txt", whole.copyOf(whole.size - 60))
    }

    @Test fun otherTablesWithANumberColumnReadAsBefore() {
        val text = "#\tTitle\tArtist\tAlbum\n1\t\"Tide, again\"\tNora Vale\tSea\n"
        assertEquals(PlaylistFiles.Format.CSV, PlaylistFiles.detect("list.tsv", text))
        assertEquals(listOf("Tide, again"), PlaylistFiles.parse("list.tsv", text).map { it.title })
    }

    @Test fun rekordboxM3u8KeepsNamesLengthsAndPaths() {
        val t = PlaylistFiles.parse("set.m3u8", "#EXTM3U\r\n#EXTINF:353,Nora Vale - Tide (Long)\r\nD:\\Music\\Nora\\Tide.mp3\r\n")
        assertEquals(listOf("Nora Vale"), t[0].artists)
        assertEquals("Tide (Long)" to 353_000L, t[0].title to t[0].durationMs)
        assertTrue(t[0].path!!.endsWith("Tide.mp3"))
    }

    // ---------------------------------------------------------------- Serato history

    @Test fun seratoHistoryGivesTheSongsInTheOrderPlayed() {
        val csv = "\"name\",\"start time\",\"end time\",\"playtime\",\"deck\",\"notes\"\n" +
            "\"20.06.2026\",\"20.06.2026 23:40:00\",\"21.06.2026 02:35:38\",\"02:55:38\",\"\",\"\"\n" +
            "\"Nora Vale - Tide, again (Club Mix)\",\"23:40:36\",\"23:44:10\",\"00:03:34\",\"1\",\"\"\n" +
            "\"Mina, The Örsted Trio - Lamp\",\"23:44:01\",\"23:49:00\",\"00:04:59\",\"2\",\"crowd \"\"up\"\"\"\n" +
            "\"Untitled\",\"00:01:00\",\"00:02:00\",\"00:01:00\",\"1\",\"\"\n"
        val t = read("history.csv", csv.toByteArray())
        assertEquals(listOf("Tide, again (Club Mix)", "Lamp", "Untitled"), t.map { it.title })
        assertEquals(listOf(listOf("Nora Vale"), listOf("Mina", "The Örsted Trio"), emptyList()), t.map { it.artists })
        // How long a song was played is not its length.
        assertTrue(t.all { it.durationMs == 0L })
        incomplete("history.csv", csv.toByteArray().copyOf(csv.length - 12))
    }

    @Test fun seratoHistoryWithAnArtistColumnAndTheLastSongFirst() {
        val csv = "name,artist,start time,end time,playtime,deck\n" +
            "6/20/2026,,6/20/2026 5:40:00 PM,6/20/2026 7:35:38 PM,1:55:38,\n" +
            "Three,Nora Vale,6:10:31 PM,6:15:00 PM,0:04:29,1\n" +
            "Two - Dub,Mina,5:55:31 PM,6:10:00 PM,0:04:29,2\n" +
            "1999,Mina,5:40:31 PM,5:55:00 PM,0:04:29,1\n"
        val t = PlaylistFiles.parse("s.csv", csv)
        assertEquals(listOf("1999", "Two - Dub", "Three"), t.map { it.title })
        assertEquals(listOf("Mina"), t[1].artists)
    }

    @Test fun seratoTextIsReadOnlyWhenItsColumnsLineUp() {
        fun row(vararg c: String) = c[0].padEnd(30) + c[1].padEnd(22) + c[2].padEnd(12) + c[3]
        val ok = listOf(row("name", "start time", "playtime", "deck"), "", row("20.06.2026", "20.06.2026 23:40:00", "02:55:38", ""), row("Nora Vale - Tide", "23:40:36", "00:03:34", "1"), row("Mina - Lamp", "23:44:01", "00:04:59", "2"))
        assertEquals(listOf("Tide", "Lamp"), titles("history.txt", ok.joinToString("\r\n").toByteArray()))
        val long = ok + row("Nora Vale - A title longer than its column", "23:49:00", "00:01:00", "1")
        refused(DjFiles.Why.SERATO_COLUMNS, "history.txt", long.joinToString("\n").toByteArray())
        // The same table with tabs.
        assertEquals(listOf("Tide"), titles("history.txt", "name\tstart time\tplaytime\tdeck\nNora Vale - Tide\t23:40:36\t00:03:34\t1\n".toByteArray()))
    }

    // ---------------------------------------------------------------- Serato crates

    private fun record(name: String, body: ByteArray) = ByteArrayOutputStream().also { o -> DataOutputStream(o).run { writeBytes(name); writeInt(body.size); write(body) } }.toByteArray()
    private fun text(s: String) = s.toByteArray(Charsets.UTF_16BE)
    private fun crate(vararg paths: String) = record("vrsn", text("1.0/Serato ScratchLive Crate")) + record("osrt", record("tvcn", text("#")) + record("brev", byteArrayOf(0))) +
        record("ovct", record("tvcn", text("song")) + record("tvcw", text("0"))) + paths.map { record("otrk", record("ptrk", text(it))) }.fold(ByteArray(0)) { a, b -> a + b }

    @Test fun aCrateIsItsSongsInOrder() {
        val b = crate("Users/dj/Music/Nora Vale/Sea/01 Tide.mp3", "Users/dj/Music/Mina - Lampä.mp3", "#mix/Mina - Glass.mp3")
        val t = read("Friday.crate", b)
        assertEquals(listOf("Tide", "Lampä", "Glass"), t.map { it.title })
        assertEquals(listOf(listOf("Nora Vale"), listOf("Mina"), listOf("Mina")), t.map { it.artists })
        assertEquals("Users/dj/Music/Nora Vale/Sea/01 Tide.mp3", t[0].path)
        // Told by what is inside, whatever the name.
        assertEquals(3, read("Friday", b).size)
        assertEquals(0, read("Empty.crate", crate()).size)
    }

    @Test fun aCrateCutShortOrMadeUpIsRefused() {
        val b = crate("a/Nora - Tide.mp3", "a/Nora - Lamp.mp3")
        incomplete("a.crate", b.copyOf(b.size - 3))
        incomplete("a.crate", b.copyOf(b.size - record("otrk", record("ptrk", text("a/Nora - Lamp.mp3"))).size + 5))
        incomplete("a.crate", b.copyOf(20))
        refused(DjFiles.Why.NOT_CRATE, "a.crate", "Nora - Tide\n".toByteArray())
        refused(DjFiles.Why.NOT_CRATE, "a.crate", ByteArray(0))
        // A length nobody can mean never takes the memory it names.
        refused(DjFiles.Why.NOT_CRATE, "a.crate", record("vrsn", text("1.0/Serato ScratchLive Crate")) + "otrk".toByteArray() + byteArrayOf(0x7F, -1, -1, -1))
        refused(DjFiles.Why.NOT_CRATE, "a.crate", record("vrsn", text("1.0/Serato ScratchLive Crate")) + "otrk".toByteArray() + byteArrayOf(-1, -1, -1, -1))
        refused(DjFiles.Why.NOT_CRATE, "a.crate", record("vrsn", text("2.0/Serato Scratch LIVE Database")))
    }

    // ---------------------------------------------------------------- Traktor

    private fun entry(title: String, artist: String, dir: String, file: String, volume: String, more: String = "") =
        "<ENTRY MODIFIED_DATE=\"2026/1/1\" TITLE=\"$title\" ARTIST=\"$artist\"><LOCATION DIR=\"$dir\" FILE=\"$file\" VOLUME=\"$volume\" VOLUMEID=\"$volume\"></LOCATION>$more<TEMPO BPM=\"124.0\"></TEMPO><CUE_V2 NAME=\"n.n.\"></CUE_V2></ENTRY>"
    private val nml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\" ?>\n<NML VERSION=\"19\"><HEAD COMPANY=\"www.native-instruments.com\" PROGRAM=\"Traktor\"></HEAD><MUSICFOLDERS></MUSICFOLDERS>" +
        "<COLLECTION ENTRIES=\"3\">" +
        entry("Tide &amp; Foam", "Nora Vale", "/:Users/:dj/:Music/:", "tide.mp3", "Macintosh HD", "<ALBUM TRACK=\"1\" TITLE=\"Sea\"></ALBUM><INFO GENRE=\"House\" PLAYTIME=\"354\" PLAYCOUNT=\"3\" IMPORT_DATE=\"2026/1/9\" RELEASE_DATE=\"2018/1/1\"></INFO>") +
        entry("Lamp", "Mina, Vale", "/:Sets/:", "lamp.mp3", "USB") +
        entry("", "", "/:Music/:", "Mina - Glass.mp3", "C:") +
        "</COLLECTION><SETS ENTRIES=\"0\"></SETS><PLAYLISTS><NODE TYPE=\"FOLDER\" NAME=\"\$ROOT\"><SUBNODES COUNT=\"4\">" +
        list("HISTORY 2026", "Macintosh HD/:Users/:dj/:Music/:tide.mp3", "USB/:Sets/:lamp.mp3", "Macintosh HD/:Users/:dj/:Music/:tide.mp3", "D:/:New/:Mina - Rain.mp3", type = "PROTOCOL") +
        list("_LOOPS") +
        "<NODE TYPE=\"FOLDER\" NAME=\"Gigs\"><SUBNODES COUNT=\"1\">" + list("Friday", "C:/:Music/:Mina - Glass.mp3") + "</SUBNODES></NODE>" +
        "<NODE TYPE=\"SMARTLIST\" NAME=\"New\"><SMARTLIST UUID=\"0\"><SEARCH_EXPRESSION VERSION=\"1\" QUERY=\"x\"></SEARCH_EXPRESSION></SMARTLIST></NODE>" +
        "</SUBNODES></NODE></PLAYLISTS></NML>"
    private fun list(name: String, vararg keys: String, type: String = "LIST") = "<NODE TYPE=\"PLAYLIST\" NAME=\"$name\"><PLAYLIST ENTRIES=\"${keys.size}\" TYPE=\"$type\" UUID=\"0\">" +
        keys.joinToString("") { "<ENTRY><PRIMARYKEY TYPE=\"TRACK\" KEY=\"$it\"></PRIMARYKEY><EXTENDEDDATA DECK=\"0\" DURATION=\"12.5\" STARTTIME=\"75000\"></EXTENDEDDATA></ENTRY>" } + "</PLAYLIST></NODE>"

    @Test fun traktorGivesItsPlaylistsInOrder() {
        assertEquals(PlaylistFiles.Format.TRAKTOR_NML, PlaylistFiles.detect("collection.xml", nml))
        assertTrue(ItunesLibrary.looksLike(nml.take(4096)))
        val lib = ItunesLibrary.read(nml)
        assertEquals(listOf("HISTORY 2026", "Friday"), lib.playlists.filter { it.kind == ItunesLibrary.Kind.USER }.map { it.name })
        val set = lib.tracksOf(lib.playlists.first { it.name == "HISTORY 2026" })
        // The order played, a song played twice twice, one the collection lost read off its file.
        assertEquals(listOf("Tide & Foam", "Lamp", "Tide & Foam", "Rain"), set.map { it.title })
        assertEquals("Nora Vale" to "Sea", set[0].artistLine to set[0].album)
        assertEquals(354_000L to 2018, set[0].durationMs to set[0].year)
        assertEquals(listOf("/Users/dj/Music/tide.mp3", "/Volumes/USB/Sets/lamp.mp3", "/Users/dj/Music/tide.mp3", "D:/New/Mina - Rain.mp3"), set.map { it.path })
        val friday = lib.playlists.first { it.name == "Friday" }
        assertEquals("Gigs", friday.folder)
        assertEquals(listOf("Glass" to "Mina"), lib.tracksOf(friday).map { it.title to it.artistLine })
        assertFalse(lib.choices.any { it.name == "New" })
    }

    @Test fun oneTraktorPlaylistIsThatPlaylist() {
        val one = "<NML VERSION=\"19\"><COLLECTION ENTRIES=\"0\"></COLLECTION><PLAYLISTS><NODE TYPE=\"FOLDER\" NAME=\"\$ROOT\"><SUBNODES COUNT=\"1\">" + list("Set", "C:/:M/:Nora - Tide.mp3", "C:/:M/:Mina - Lamp.mp3") + "</SUBNODES></NODE></PLAYLISTS></NML>"
        assertEquals(listOf("Tide", "Lamp"), titles("set.nml", one.toByteArray()))
    }

    @Test fun traktorCutShortForeignOrHostileIsRefused() {
        for (cut in listOf(nml.indexOf("</COLLECTION>"), nml.indexOf("_LOOPS"), nml.length - 4)) incomplete("c.nml", nml.substring(0, cut).toByteArray())
        refused(DjFiles.Why.NOT_NML, "c.nml", "not a collection".toByteArray())
        refused(DjFiles.Why.NOT_NML, "c.nml", ("<NML><PLAYLISTS>" + "<NODE TYPE=\"FOLDER\" NAME=\"a\"><SUBNODES>".repeat(5_000)).toByteArray())
        // An entity of the file's own is never looked up: no file of the reader's gets in.
        val xxe = "<!DOCTYPE NML [<!ENTITY x SYSTEM \"file:///etc/hostname\">]>" + nml.substringAfter("?>").replace("Tide &amp; Foam", "Tide &x;")
        assertTrue(ItunesLibrary.read(xxe).let { l -> l.tracksOf(l.playlists[0]) }[0].title.startsWith("Tide"))
        assertTrue(ItunesLibrary.read(xxe).let { l -> l.tracksOf(l.playlists[0]) }[0].title.let { it == "Tide &x;" || it == "Tide" })
    }

    @Test fun traktorPathsOfEverySystem() {
        assertEquals("C:/Music/a.mp3", TraktorNml.path("C:", "/:Music/:", "a.mp3"))
        assertEquals("/a.mp3", TraktorNml.path("Macintosh HD", "/:", "a.mp3"))
        assertNull(TraktorNml.path("", "/:Music/:", "a.mp3"))
    }
}
