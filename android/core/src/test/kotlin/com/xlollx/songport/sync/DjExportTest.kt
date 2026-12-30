package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.zip.ZipInputStream

/** A playlist written for rekordbox, Serato and Traktor out of the person's own files, never with a path made up. */
class DjExportTest {
    private val env = ContractEnv()
    private fun song(title: String, artist: String, path: String? = null, ms: Long = 200_000) = Track("", title, listOf(artist), durationMs = ms, path = path).let(CsvCodec::withStableId)
    private fun look(tracks: List<Track>, from: MemoryService? = null, server: MemoryService? = null, here: List<Track> = emptyList()) = runBlocking { DjExport.look(env, "Friday", from, tracks, listOfNotNull(server), here) }
    private class Shelf(id: String, private val songs: List<Track>) : MemoryService(id) {
        var asked = 0
        var down = false
        override suspend fun search(ctx: Env, track: Track): List<Track> { asked++; if (down) throw java.io.IOException("down"); return songs.filter { it.title.startsWith(track.title.substringBefore(' ')) } }
    }

    // ---------------------------------------------------------------- where the files are

    @Test fun onlyWholePathsOfADiskCount() {
        fun c(s: String?) = DjExport.clean(s)
        assertEquals("C:/Music/a b.mp3", c("c:\\Music\\a b.mp3"))
        assertEquals("C:/Music/ü%.mp3", c("file://localhost/C:/Music/%C3%BC%25.mp3"))
        assertEquals("/Users/dj/a  b.mp3", c("file:///Users/dj/a%20%20b.mp3"))
        assertEquals("/Music/AC\\DC.mp3", c("/Music/AC\\DC.mp3"))
        assertEquals("Artist/a.mp3", c("./Artist/a.mp3"))
        for (no in listOf(null, "", "https://x.example/a.mp3", "spotify:track:1", "\\\\nas\\music\\a.mp3", "//nas/a.mp3", "file://nas/a.mp3", "/Music/../../etc/a.mp3", "a/..", "C:", "/Music/", "/a\u0000.mp3", "/a\nb.mp3", "/" + "x".repeat(5000))) assertNull("$no", c(no))
        assertTrue(DjExport.isWhole("C:/a.mp3") && DjExport.isWhole("/a.mp3"))
        assertFalse(DjExport.isWhole("a/b.mp3"))
    }

    @Test fun theFileComesFromTheSongFromFileAndFromTheServerInThisOrder() {
        LocalFilesProvider.importFileAsPlaylist(env, "Library.m3u8", "#EXTM3U\n#EXTINF:200,Mina - Lamp\nC:\\Music\\Mina\\lamp.mp3\n#EXTINF:200,Nora Vale - Tide (Club Remix)\nC:\\Music\\Nora\\tide remix.mp3\n")
        val server = Shelf("jellyfin", listOf(song("Glass", "Mina", "/srv/music/glass.flac"), song("Rain", "Mina"), song("Lamp", "Mina", "/srv/music/lamp.flac")))
        val playlist = listOf(song("Own", "Nora Vale", "D:/x/own.wav"), song("Lamp", "Mina"), song("Glass", "Mina"), song("Rain", "Mina"), song("Tide", "Nora Vale"))
        val f = runBlocking { DjExport.look(env, "Friday", null, playlist, listOf(server)) }
        // Rain is on the server but it does not say where; only a remix of Tide is here, and a remix is another song.
        assertEquals(listOf("D:/x/own.wav", "C:/Music/Mina/lamp.mp3", "/srv/music/glass.flac", null, null), f.songs.map { it.path })
        assertEquals(3, f.withFile)
        // The server is asked only for what is not here.
        assertEquals(3, server.asked)
    }

    @Test fun aPathTheServerMadeUpIsNoPath() {
        // Navidrome without "Report real path": "AlbumArtist/Album/01 - Title.mp3", made of the tags.
        val made = listOf(song("Tide", "Nora Vale", "Nora Vale/Sea/01 - Tide.mp3"))
        assertNull(look(made, from = Shelf("subsonic", emptyList())).songs[0].path)
        assertNull(look(made.map { it.copy(idOn = "subsonic:1") }).songs[0].path)
        assertNull(look(listOf(song("Tide", "Nora Vale")), server = Shelf("subsonic", made)).songs[0].path)
        // The real one is whole.
        assertEquals("/music/Nora/01.mp3", look(listOf(song("Tide", "Nora Vale", "/music/Nora/01.mp3")), from = Shelf("subsonic", emptyList())).songs[0].path)
        // From a list of paths, a part of one is told apart: in only when the person says where it starts.
        look(made).let { f -> assertEquals(0 to 1, f.withFile to f.inPart) }
    }

    @Test fun aServerThatIsDownIsNoReasonToCallSongsMissing() {
        val s = Shelf("plex", emptyList()).apply { down = true }
        try { look(listOf(song("Tide", "Nora Vale")), server = s); fail("made without the server") } catch (e: java.io.IOException) { assertEquals(2, s.asked) }
    }

    @Test fun theSameFolderOnTheDjsComputer() {
        val f = look(listOf(song("A", "x", "/music/x/a.mp3"), song("B", "x", "/music/y/z/b.mp3")))
        assertEquals("/music", f.commonFolder())
        assertEquals("C:/M/x/a.mp3", DjExport.Folders("/music/", "c:\\M\\").apply("/music/x/a.mp3"))
        assertEquals("/other/a.mp3", DjExport.Folders("/music", "C:/M").apply("/other/a.mp3"))
        assertEquals("/musicals/a.mp3", DjExport.Folders("/music", "C:/M").apply("/musicals/a.mp3"))
        assertEquals("/Volumes/USB/x/a.mp3", DjExport.Folders("D:/Set", "/Volumes/USB").apply("d:/set/x/a.mp3"))
        assertEquals("/Users/dj/a.mp3", DjExport.Folders("", "/").apply("Users/dj/a.mp3"))
        assertEquals("E:/Users/dj/a.mp3", DjExport.Folders("", "E:\\").apply("Users/dj/a.mp3"))
        assertNull(DjExport.Folders("", "").apply("Users/dj/a.mp3"))
        for (no in listOf("Music", "~/Music", "\\\\nas\\m", "/a/../b")) try { DjExport.Folders("/music", no); fail(no) } catch (e: IllegalArgumentException) { assertEquals(DjExport.Folders.NOT_A_FOLDER, e.message) }
    }

    // ---------------------------------------------------------------- the files, read back by our own readers

    private val songs = listOf(
        song("Tide & \"Foam\" <Mix>", "Nora Vale", "C:/Music/Nora  Vale/100% tide ü&.mp3").copy(album = "Sea", year = 2019, genre = "House"),
        song("Not here", "Mina"),
        song("Lamp", "Mina", "C:/Music/lamp.mp3"),
        song("Tide & \"Foam\" <Mix>", "Nora Vale", "C:/Music/Nora  Vale/100% tide ü&.mp3").copy(album = "Sea", year = 2019, genre = "House"),
    )
    private fun made(format: DjExport.Format, tracks: List<Track> = songs, folders: DjExport.Folders = DjExport.Folders("", ""), disk: String = "") = DjExport.make(look(tracks), format, folders, disk)
    private fun back(m: DjExport.Made, i: Int = 0) = PlaylistFiles.readStream(m.files[i].first, PlaylistFiles.reader(m.files[i].second.inputStream()))

    @Test fun rekordboxXmlIsWhole() {
        val m = made(DjExport.Format.REKORDBOX)
        assertEquals("Friday.xml", m.files.single().first)
        assertEquals(3 to listOf("Not here"), m.inside to m.without.map { it.title })
        val xml = String(m.files[0].second)
        assertTrue(xml, xml.contains("<COLLECTION Entries=\"2\">") && xml.contains("Location=\"file://localhost/C:/Music/Nora%20%20Vale/100%25%20tide%20%C3%BC%26.mp3\"") && xml.contains("Entries=\"3\""))
        // Not a word on tempo or key.
        assertFalse(Regex("AverageBpm|Tonality|TEMPO").containsMatchIn(xml))
        back(m).let { t -> assertEquals(listOf(songs[0].title, "Lamp", songs[0].title), t.map { it.title }); assertEquals(200_000L to 2019, t[0].durationMs to t[0].year); assertEquals(songs[0].path, DjExport.clean(t[0].path)) }
        // Java's own XML reader takes it too.
        assertEquals("DJ_PLAYLISTS", javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(m.files[0].second.inputStream()).documentElement.tagName)
    }

    @Test fun traktorNmlIsWhole() {
        val m = made(DjExport.Format.TRAKTOR)
        val xml = String(m.files.single().second)
        assertTrue(xml, xml.contains("DIR=\"/:Music/:Nora  Vale/:\" FILE=\"100% tide ü&amp;.mp3\" VOLUME=\"C:\"></LOCATION>") && xml.contains("KEY=\"C:/:Music/:lamp.mp3\"") && !xml.contains("VOLUMEID"))
        assertEquals(songs.filter { it.path != null }.map { it.title to it.path }, back(m).map { it.title to it.path })
        assertEquals("NML", javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(m.files[0].second.inputStream()).documentElement.tagName)
        val mac = listOf(song("A", "x", "/Users/dj/a.mp3"), song("B", "x", "/Volumes/USB/b.mp3"))
        val t = String(made(DjExport.Format.TRAKTOR, mac).files[0].second)
        assertTrue(t, t.contains("KEY=\"Macintosh HD/:Users/:dj/:a.mp3\"") && t.contains("DIR=\"/:\" FILE=\"b.mp3\" VOLUME=\"USB\" VOLUMEID=\"USB\""))
        assertEquals(mac.map { it.path }, back(made(DjExport.Format.TRAKTOR, mac)).map { it.path })
        assertTrue(String(made(DjExport.Format.TRAKTOR, mac, disk = "Nora's").files[0].second).contains("KEY=\"Nora's/:Users"))
    }

    @Test fun seratoHasACrateForEachDisk() {
        val m = made(DjExport.Format.SERATO)
        assertEquals("Friday.crate", m.files.single().first)
        // A crate holds a file once.
        assertEquals(listOf("Music/Nora  Vale/100% tide ü&.mp3", "Music/lamp.mp3"), back(m).map { it.path })
        val two = made(DjExport.Format.SERATO, listOf(song("A", "x", "/Users/dj/a.mp3"), song("B", "x", "/Volumes/USB/Set/b.mp3")))
        assertEquals(listOf("Computer/Friday.crate", "USB/Friday.crate"), two.files.map { it.first })
        assertEquals(listOf("Set/b.mp3"), back(two, 1).map { it.path })
        // Two percent signs would put it inside another crate.
        val f = runBlocking { DjExport.look(env, "100%% Fun/../x", null, songs, here = emptyList()) }
        assertEquals("100% Fun_.._x.crate", DjExport.make(f, DjExport.Format.SERATO).files[0].first)
    }

    @Test fun theZipHasTheListOfWhatIsMissing() {
        val names = LinkedHashMap<String, String>()
        ZipInputStream(made(DjExport.Format.TRAKTOR).zip("Songs without a file").inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; names[e.name] = String(z.readBytes()) } }
        assertEquals(listOf("Friday.nml", "Songs without a file.txt"), names.keys.toList())
        assertEquals("Mina - Not here\n", names["Songs without a file.txt"])
    }

    @Test fun withNoFileAtAllNothingIsMade() {
        try { made(DjExport.Format.SERATO, listOf(song("A", "x"), song("B", "x", "https://x.example/b.mp3"))); fail() } catch (e: DjExport.Nothing) { assertEquals(2, e.songs) }
    }
}
