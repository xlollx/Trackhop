package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.FolderWatch.Why
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The watched folder (#267): what updates by itself, what waits for the person, and what never happens. */
class FolderWatchTest {
    private val env = ContractEnv().apply { store.updateSettings { it.copy(watchedFolder = "/lists") } }

    /** The folder: what each file holds and its date; null while the folder is away. */
    private var folder: LinkedHashMap<String, Pair<String, Long>>? = LinkedHashMap()
    private val opened = ArrayList<String>()
    private var onOpen: (String) -> Unit = {}
    private val source = object : FolderWatch.Source {
        override fun files() = (folder ?: throw java.io.IOException("away")).map { (n, f) -> FolderWatch.Entry(n, f.first.length.toLong(), f.second) }
        override fun open(name: String): java.io.InputStream { opened += name; val text = folder!!.getValue(name).first; onOpen(name); return text.byteInputStream() }
    }
    private var now = 1_000_000L

    private fun m3u(songs: Iterable<Int>) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Band $it - Song $it\nMusic/Band $it/Song $it.mp3\n" }
    private fun put(name: String, text: String) { folder!![name] = text to now }
    private fun look(after: Long = 60_000): FolderWatch.Result { now += after; return FolderWatch.look(env, source, now) }
    /** Seen once, then read. */
    private fun settle(): FolderWatch.Result { look(); return look() }
    private fun songs(id: String) = runBlocking { LocalFilesProvider.tracks(env, id) }.map { it.title.removePrefix("Song ").toInt() }
    private fun ids() = runBlocking { LocalFilesProvider.playlists(env) }.map { it.id }.sorted()
    private fun why(name: String) = FolderWatch.state(env).files[name]?.why

    @Test fun offUntilAFolderIsChosen() {
        env.store.updateSettings { it.copy(watchedFolder = "") }
        put("Road.m3u8", m3u(1..3))
        settle()
        assertEquals(emptyList<String>(), ids())
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun aNewFileBecomesAPlaylistAndAChangedOneUpdatesIt() {
        put("Road.m3u8", m3u(1..3))
        assertEquals(1, look().waiting)
        assertEquals(listOf("Road"), look().added)
        assertEquals(listOf(1, 2, 3), songs("Road"))
        now += 1; put("Road.m3u8", m3u(listOf(4, 3, 1)))
        val r = settle()
        assertEquals(listOf("Road"), r.updated)
        assertNull("nothing to answer, nothing to tell", r.notice)
        assertEquals(listOf(4, 3, 1), songs("Road"))
        assertEquals(listOf("Road"), ids())
        assertNotNull("one tap back", LocalFilesProvider.updatedAt(env, "Road"))
    }

    @Test fun anUnchangedFileIsNotReadAgain() {
        put("Road.m3u8", m3u(1..3)); settle(); opened.clear()
        repeat(3) { look() }
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun aFileBeingWrittenIsNotReadUntilItIsStill() {
        put("Road.m3u8", m3u(1..1)); look()
        repeat(4) { n -> now += 1; put("Road.m3u8", m3u(1..(n + 2))); assertEquals(1, look(2_000).waiting) }
        assertEquals("a look too soon after", 1, look(FolderWatch.QUIET_MS - 1).waiting)
        assertEquals(emptyList<String>(), opened)
        assertEquals(listOf("Road"), look(1).added)
        assertEquals(5, songs("Road").size)
    }

    @Test fun aFileWrittenWhileItIsReadWaits() {
        put("Road.m3u8", m3u(1..3)); settle()
        now += 1; put("Road.m3u8", m3u(1..4)); look()
        onOpen = { folder!!["Road.m3u8"] = m3u(1..5) to now + 7 }
        assertEquals(1, look().waiting)
        assertEquals(listOf(1, 2, 3), songs("Road"))
        onOpen = {}
        assertEquals(listOf("Road"), settle().updated)
        assertEquals(5, songs("Road").size)
    }

    @Test fun whatWouldAskChangesNothingAndIsToldOnce() {
        put("Road.m3u8", m3u(1..20)); settle()
        now += 1; put("Road.m3u8", m3u(101..120))
        val another = settle()
        assertEquals(Why.ANOTHER, why("Road.m3u8"))
        assertEquals((1..20).toList(), songs("Road"))
        assertEquals(NotifTarget.WatchedFile("Road.m3u8"), another.notice!!.target)
        now += 1; put("Road.m3u8", m3u(201..220))
        assertNull("the same question is not told again", settle().notice)
        now += 1; put("Road.m3u8", m3u(1..5))
        assertNotNull(settle().notice)
        assertEquals(Why.FEWER, why("Road.m3u8"))
        assertEquals(20, songs("Road").size)
        now += 1; put("Road.m3u8", m3u(1..21))
        assertEquals("a good file again needs no answer", listOf("Road"), settle().updated)
        assertNull(why("Road.m3u8"))
    }

    @Test fun anEmptyCutOrUnreadableFileChangesNothing() {
        put("Road.xspf", """<?xml version="1.0"?><playlist version="1" xmlns="http://xspf.org/ns/0/"><trackList>""" + (1..3).joinToString("") { "<track><title>Song $it</title><creator>Band $it</creator></track>" } + "</trackList></playlist>")
        assertEquals(listOf("Road"), settle().added)
        val whole = folder!!.getValue("Road.xspf").first
        for ((text, expected) in listOf("" to setOf(Why.EMPTY, Why.CUT_SHORT), whole.substringBefore("Band 3") to setOf(Why.CUT_SHORT, Why.UNREADABLE))) {
            now += 1; put("Road.xspf", text)
            settle()
            assertTrue("${why("Road.xspf")}", why("Road.xspf") in expected)
            assertEquals(listOf(1, 2, 3), songs("Road"))
        }
    }

    @Test fun aNameAlreadyTakenIsAskedAndNothingIsDoubled() {
        LocalFilesProvider.importFileAsPlaylist(env, "Road.m3u8", m3u(1..3))
        put("Road.m3u8", m3u(2..5))
        val r = settle()
        assertEquals(NotifTarget.WatchedFile("Road.m3u8"), r.notice!!.target)
        assertEquals(Why.TAKEN, why("Road.m3u8"))
        assertEquals(listOf(1, 2, 3), songs("Road"))
        assertEquals(listOf("Road"), ids())
        // Answered: from then on it follows the file.
        val q = FolderWatch.ask(env, source, "Road.m3u8")!!
        assertEquals("Road", q.playlistId); assertTrue(q.taken)
        LocalFilesProvider.update(env, LocalFilesProvider.planUpdate(env, "Road", q.name, q.read))
        FolderWatch.answered(env, q.name, q.mark, "Road")
        assertNull(look().notice)
        now += 1; put("Road.m3u8", m3u(2..6))
        assertEquals(listOf("Road"), settle().updated)
    }

    @Test fun aPlaylistJustLikeItsFileIsFollowedWithoutAsking() {
        LocalFilesProvider.importFileAsPlaylist(env, "Road.m3u8", m3u(1..3))
        put("Road.m3u8", m3u(1..3))
        assertNull(settle().notice)
        assertEquals("Road", FolderWatch.state(env).files.getValue("Road.m3u8").id)
    }

    @Test fun songsPutInThePlaylistSinceAreNotLostWithoutAsking() {
        put("Road.m3u8", m3u(1..3)); settle()
        runBlocking { LocalFilesProvider.addTracks(env, "Road", listOf(com.xlollx.songport.model.Track("x", "Song 9", listOf("Band 9")))) }
        now += 1; put("Road.m3u8", m3u(1..4))
        assertEquals(NotifTarget.WatchedFile("Road.m3u8"), settle().notice!!.target)
        assertEquals(Why.CHANGED_HERE, why("Road.m3u8"))
        assertEquals(listOf(1, 2, 3, 9), songs("Road"))
    }

    @Test fun aFileGoneIsToldOnceAndItsPlaylistStays() {
        put("Road.m3u8", m3u(1..3)); settle()
        val file = folder!!.remove("Road.m3u8")!!
        assertNull("it may be written anew", look().notice)
        val told = look(FolderWatch.AWAY_MS)
        assertEquals(NotifTarget.WatchedFile(null), told.notice!!.target)
        assertEquals(Why.GONE, why("Road.m3u8"))
        assertNull(look(FolderWatch.AWAY_MS).notice)
        assertEquals(listOf(1, 2, 3), songs("Road"))
        folder!!["Road.m3u8"] = file
        settle()
        assertNull("back as it was", why("Road.m3u8"))
        assertEquals(listOf("Road"), ids())
    }

    @Test fun aFolderAwayIsToldOnceAndIsNoFileGone() {
        put("Road.m3u8", m3u(1..3)); settle()
        val files = folder; folder = null
        assertNull(look().notice)
        assertNotNull(look(FolderWatch.AWAY_MS).notice)
        assertNull(look(FolderWatch.AWAY_MS).notice)
        assertNull(FolderWatch.look(env, null, now + 1).notice)
        folder = files
        assertNull(look().notice)
        assertNull(why("Road.m3u8"))
        assertEquals(0L, FolderWatch.state(env).lost)
    }

    @Test fun aPlaylistDeletedHereStaysDeleted() {
        put("Road.m3u8", m3u(1..3)); settle()
        LocalFilesProvider.delete(env, "Road")
        now += 1; put("Road.m3u8", m3u(1..4))
        assertNull(settle().notice)
        assertEquals(emptyList<String>(), ids())
        assertEquals(Why.DELETED, why("Road.m3u8"))
    }

    @Test fun aRenamedPlaylistGoesOnWithItsFile() {
        put("Road.m3u8", m3u(1..3)); settle()
        runBlocking { LocalFilesProvider.renamePlaylist(env, "Road", "Summer") }
        now += 1; put("Road.m3u8", m3u(1..4))
        assertEquals(listOf("Summer"), settle().updated)
        assertEquals(listOf("Summer"), ids())
    }

    @Test fun onlyPlaylistFilesAreRead() {
        put("song.mp3", "x"); put(".Road.m3u8", m3u(1..3)); put("~Road.csv", "x"); put("Road.m3u8.part", m3u(1..3)); put("trackhop-missing.csv", "title,artist\nA,B\n")
        put("Spotify - Road (2026-12-01 10.00).csv", "title,artist\nA,B\n")
        put("readme.txt", "How to use\nthis folder\nplease read\n")
        settle()
        assertEquals(listOf("readme.txt"), opened.distinct())
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun aFileTooBigIsLeftAlone() {
        val huge = object : FolderWatch.Source {
            override fun files() = listOf(FolderWatch.Entry("Road.csv", FolderWatch.MAX_BYTES + 1, 5))
            override fun open(name: String) = throw AssertionError("opened")
        }
        FolderWatch.look(env, huge, 1_000); FolderWatch.look(env, huge, 100_000)
        assertEquals(Why.TOO_BIG, why("Road.csv"))
    }

    @Test fun aFileWhoseSizeIsNotSaidIsStoppedOnTheWay() {
        val line = ("Title " + "x".repeat(4000) + ",Artist\n").toByteArray()
        val endless = object : FolderWatch.Source {
            override fun files() = listOf(FolderWatch.Entry("Road.csv", -1, 5))
            override fun open(name: String) = object : java.io.InputStream() {
                var n = 0L
                override fun read(): Int = if (n > FolderWatch.MAX_BYTES * 3) -1 else line[(n++ % line.size).toInt()].toInt()
            }
        }
        FolderWatch.look(env, endless, 1_000); FolderWatch.look(env, endless, 100_000)
        assertEquals(Why.TOO_BIG, why("Road.csv"))
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun aFolderTrackhopWritesInIsNotWatched() {
        env.store.updateSettings { it.copy(backupFolder = "/lists/") }
        put("Road.m3u8", m3u(1..3)); settle()
        assertEquals(emptyList<String>(), ids())
    }

    @Test fun anotherFolderStartsAnew() {
        put("Road.m3u8", m3u(1..3)); settle()
        env.store.updateSettings { it.copy(watchedFolder = "/other") }
        assertTrue(FolderWatch.state(env).files.isEmpty())
    }

    @Test fun aSettingsFileNeverBringsAFolderToAnotherDevice() {
        assertFalse(ConfigBackup.export(env, "test").contains("/lists"))
    }

    @Test fun aPlaylistThatCannotBeWrittenStopsNoOtherFile() {
        put("A.m3u8", m3u(1..3)); put("B.m3u8", m3u(4..6)); settle()
        // A folder where the new list is written first: the write fails, as on a full disk.
        val inTheWay = java.io.File(env.dataDir, "csv/.A.csv.tmp").apply { mkdirs() }
        now += 1; put("A.m3u8", m3u(1..4)); put("B.m3u8", m3u(4..7))
        assertEquals(listOf("B"), settle().updated)
        assertEquals(listOf(1, 2, 3), songs("A"))
        assertEquals(listOf(4, 5, 6, 7), songs("B"))
        assertTrue(inTheWay.delete())
        assertEquals("tried again", listOf("A"), look().updated)
        assertEquals(listOf(1, 2, 3, 4), songs("A"))
    }

    /** The ways an .m3u8 written on Windows or in Wine may look: with and without the byte mark, the lines #EXTINF, and the paths of a drive or beside the file. */
    @Test fun anM3u8OfAPlayerInWineIsReadInEveryShape() {
        val songs = listOf(1, 2, 3)
        for (mark in listOf("", "\uFEFF")) for (info in listOf(true, false)) for (root in listOf("Z:\\home\\me\\Music\\", "C:\\users\\me\\Music\\", "..\\Music\\")) {
            fun text(l: List<Int>) = mark + (if (info) "#EXTM3U\r\n" else "") + l.joinToString("") { (if (info) "#EXTINF:200,Band $it - Song $it\r\n" else "") + "${root}Band $it\\Album $it\\0$it Song $it.flac\r\n" }
            val name = "Mix ${mark.length} $info ${root.length}"
            put("$name.m3u8", text(songs)); settle()
            assertEquals(name, songs, songs(name))
            assertEquals(name, listOf("Band 1"), runBlocking { LocalFilesProvider.tracks(env, name) }.first().artists)
            // Written again as it was, as an automatic export does, then with a change.
            now += 1; put("$name.m3u8", text(songs)); assertEquals(emptyList<String>(), settle().updated)
            now += 1; put("$name.m3u8", text(songs + 4)); assertEquals(listOf(name), settle().updated)
            assertEquals(name, songs + 4, songs(name))
        }
    }

    @Test fun aFileTakenAwayAndWrittenAgainByAnExportIsNoNews() {
        put("Road.m3u8", m3u(1..3)); settle()
        folder!!.remove("Road.m3u8"); assertNull(look().notice)
        put("Road.m3u8", m3u(1..4)); val r = settle()
        assertEquals(listOf("Road"), r.updated); assertNull(r.notice); assertEquals(4, songs("Road").size)
    }

    @Test fun theCopiesASynchroniserMakesAreNoPlaylists() {
        put("Road.m3u8", m3u(1..3)); put("Road.sync-conflict-20260102-030405-ABCDEFG.m3u8", m3u(1..2)); put(".syncthing.Road.m3u8.tmp", "#EXTM3U"); put("~syncthing~Road.m3u8.tmp", "#EXTM3U")
        settle()
        assertEquals(listOf("Road"), ids())
    }

    /** A copy that stopped half way looks like a list whose last songs were taken off: only time tells. */
    @Test fun aListThatLostOnlyItsEndWaitsForASecondReading() {
        put("Road.m3u8", m3u(1..20)); settle()
        now += 1; put("Road.m3u8", m3u(1..17))
        val r = settle()
        assertEquals((1..20).toList(), songs("Road"))
        assertEquals(Why.SHORTER, why("Road.m3u8"))
        assertNull("nothing to answer", r.notice); assertEquals(0, r.waiting)
        opened.clear(); look(30_000)
        assertEquals("not read again before its time", emptyList<String>(), opened)
        assertEquals(listOf("Road"), look(FolderWatch.SHORTER_MS).updated)
        assertEquals((1..17).toList(), songs("Road")); assertNull(why("Road.m3u8"))
    }

    @Test fun aFileCutInTheMiddleOfALineTakesNothingAwayOnceItIsWhole() {
        val whole = m3u(1..20)
        put("Road.m3u8", whole); settle()
        now += 1; put("Road.m3u8", whole.substring(0, whole.indexOf("Song 18.mp3") + 4)); settle()
        assertEquals((1..20).toList(), songs("Road"))
        // Cut somewhere else: the time starts again.
        now += FolderWatch.SHORTER_MS; put("Road.m3u8", m3u(1..15)); look(); look(10_000)
        assertEquals((1..20).toList(), songs("Road")); assertEquals(Why.SHORTER, why("Road.m3u8"))
        now += FolderWatch.SHORTER_MS; put("Road.m3u8", m3u(1..21)); assertEquals(listOf("Road"), settle().updated)
        assertEquals((1..21).toList(), songs("Road")); assertNull(why("Road.m3u8"))
    }

    @Test fun aSongTakenFromTheMiddleOrAShortListWrittenAgainNeedsNoWaitOfItsOwn() {
        put("Road.m3u8", m3u(1..20)); settle()
        now += 1; put("Road.m3u8", m3u((1..20) - 7)); assertEquals(listOf("Road"), settle().updated)
        now += 1; put("Road.m3u8", m3u((1..18) - 7)); settle()
        assertEquals(19, songs("Road").size)
        // An automatic export writes the same list again: with another date it is still the second reading.
        now += FolderWatch.SHORTER_MS; put("Road.m3u8", m3u((1..18) - 7))
        assertEquals(listOf("Road"), settle().updated); assertEquals(17, songs("Road").size)
    }

    @Test fun aFolderOfTrackhopsOwnIsKnownByAnotherNameToo() {
        val top = java.nio.file.Files.createTempDirectory("songport-watch").toFile()
        try {
            val lists = java.io.File(top, "lists").apply { mkdirs() }
            val link = java.io.File(top, "link"); java.nio.file.Files.createSymbolicLink(link.toPath(), lists.toPath())
            env.store.updateSettings { it.copy(watchedFolder = link.path) }
            assertFalse(FolderWatch.isWatched(env.store.data.settings, top.path)); assertFalse(FolderWatch.isWatched(env.store.data.settings, ""))
            for (same in listOf(lists.path, link.path, lists.path + "/", lists.path + "/../lists")) assertTrue(same, FolderWatch.isWatched(env.store.data.settings, same))
            assertTrue(FolderWatch.isWatched(env.store.data.settings.copy(watchedFolder = "content://x/tree/a"), "content://x/tree/a"))
            // Chosen for the lists after it was watched, by whatever way: nothing is read, and the reason is said.
            env.store.updateSettings { it.copy(kodiFolder = lists.path) }
            put("Road.m3u8", m3u(1..3)); settle()
            assertEquals(emptyList<String>(), ids()); assertEquals(emptyList<String>(), opened)
            assertEquals(env.text("fwatch_own"), look(FolderWatch.AWAY_MS).notice!!.text)
        } finally { top.deleteRecursively() }
    }

    @Test fun aZipIsRefusedByItsFirstBytes() {
        val zip = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> z.putNextEntry(java.util.zip.ZipEntry("a")); repeat(40) { z.write(ByteArray(1 shl 16)) } } }.toByteArray()
        var taken = 0L
        val one = object : FolderWatch.Source {
            override fun files() = listOf(FolderWatch.Entry("Road.m3u", zip.size.toLong(), 5))
            override fun open(name: String) = object : java.io.FilterInputStream(zip.inputStream()) {
                override fun read(): Int = super.read().also { if (it >= 0) taken++ }
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) taken += it }
            }
        }
        FolderWatch.look(env, one, 1_000); FolderWatch.look(env, one, 100_000)
        assertEquals(Why.UNREADABLE, why("Road.m3u"))
        assertTrue("$taken bytes of ${zip.size}", taken <= 64)
    }
}
