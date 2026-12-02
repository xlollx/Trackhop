package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #103: a library's song found on the personal server that holds its file, by the file's path,
 * even when the file has no tags ("[Unknown Artist]" on Navidrome). And "x" for an artist or an
 * album is an empty field, not a name.
 */
class PathMatchTest {
    private val itunes = "file:///Users/me/Music/iTunes/iTunes%20Media/Music/Unknown%20Artist/Unknown%20Album/%5BBYT2mp3.info%5D%20-%20Never%20Grow%20Up%20(256kbps).mp3"
    private val source = Track(id = "s1", title = "Never Grow Up", artists = listOf("Taylor Swift"), album = "Speak Now", durationMs = 290_000, path = itunes)
    /** How Navidrome lists the untagged file: named after it, under its "unknown" artist and album. */
    private fun untagged(path: String) = Track(
        id = "n1", title = "[BYT2mp3.info] - Never Grow Up (256kbps)", artists = listOf("[Unknown Artist]"), album = "[Unknown Album]",
        durationMs = 291_000, path = path,
    )

    @Test fun theEndOfAPathIsComparedDecodedAndFolded() {
        assertEquals(listOf("unknown artist", "unknown album", "[byt2mp3.info] - never grow up (256kbps).mp3"), PathMatch.tail(itunes))
        // The real path (Report real path on), the one Navidrome makes from the tags, Jellyfin's and a Windows one.
        assertTrue(PathMatch.same(itunes, "Unknown Artist/Unknown Album/[BYT2mp3.info] - Never Grow Up (256kbps).mp3"))
        assertTrue(PathMatch.same(itunes, "[Unknown Artist]/[Unknown Album]/[BYT2mp3.info] - Never Grow Up (256kbps).mp3"))
        assertTrue(PathMatch.same(itunes, "/data/music/unknown artist/UNKNOWN ALBUM/[BYT2mp3.info] - Never Grow Up (256kbps).mp3"))
        assertTrue(PathMatch.same(itunes, """D:\Music\Unknown Artist\Unknown Album\[BYT2mp3.info] - Never Grow Up (256kbps).mp3"""))
        assertTrue(PathMatch.same("file://localhost/C:/Music/A/B/c.mp3", "/srv/music/A/B/c.mp3"))
        // A Mac writes "é" decomposed, a Linux server most often composed.
        assertTrue(PathMatch.same("file:///M/Beyonce%CC%81/Album/x.mp3", "/m/Beyonc\u00e9/Album/x.mp3"))
    }

    @Test fun aFileOfTheSameNameElsewhereIsAnotherFile() {
        assertFalse(PathMatch.same("/a/Artist A/Album/01 Intro.mp3", "/b/Artist B/Album/01 Intro.mp3"))
        assertFalse(PathMatch.same("/a/Artist/Album One/01 Intro.mp3", "/a/Artist/Album Two/01 Intro.mp3"))
        // A bare file name says too little.
        assertFalse(PathMatch.same("01 Intro.mp3", "/music/Artist/Album/01 Intro.mp3"))
        assertFalse(PathMatch.same(null, "/music/Artist/Album/01 Intro.mp3"))
        // A shorter path is compared as far as it goes.
        assertTrue(PathMatch.same("Album/Midnight City.mp3", "/music/Artist/Album/Midnight City.mp3"))
        // A file name with a literal "%20" on the server is not decoded.
        assertFalse(PathMatch.same("/x/Album/a b.mp3", "/y/Album/a%20b.mp3"))
    }

    /** A name every disc has, with one folder above it: any album's file of that name, not the song. */
    @Test fun aGenericNameNeedsTheWholeTail() {
        assertFalse(PathMatch.same("CD1/01.mp3", "/music/Someone/CD1/01.mp3"))
        assertFalse(PathMatch.same("Greatest Hits/01 Intro.mp3", "/music/Other Artist/Greatest Hits/01 Intro.mp3"))
        val src = Track(id = "s", title = "Intro", artists = listOf("A"), path = "Greatest Hits/01 Intro.mp3")
        val other = Track(id = "d", title = "Something Else", artists = listOf("B"), path = "/music/B/Greatest Hits/01 Intro.mp3")
        assertTrue(Matcher.score(src, other) < 1.0)
        // With its two folders it is the very file.
        assertTrue(PathMatch.same("/x/A/Greatest Hits/01 Intro.mp3", "/music/A/Greatest Hits/01 Intro.mp3"))
    }

    @Test fun playlistEntriesThatNameAFile() {
        assertEquals("/music/A/B/c.mp3", PathMatch.local(" /music/A/B/c.mp3 "))
        assertEquals("file:///music/c.mp3", PathMatch.local("file:///music/c.mp3"))
        assertNull(PathMatch.local("http://radio.example/stream"))
        assertNull(PathMatch.local("Artist - Title"))
        assertEquals("[BYT2mp3.info] - Never Grow Up (256kbps)", PathMatch.stem(itunes))
        assertEquals("c", PathMatch.stem("""C:\m\c.flac"""))
    }

    @Test fun theSameFileIsTheSongWhateverItsTags() {
        val c = untagged("[Unknown Artist]/[Unknown Album]/[BYT2mp3.info] - Never Grow Up (256kbps).mp3")
        assertEquals(1.0, Matcher.score(source, c, Matcher.SERVER_POLICY), 0.0)
        assertTrue("without the paths it is a song to check", Matcher.score(source.copy(path = null), c, Matcher.SERVER_POLICY) < Matcher.REVIEW_THRESHOLD)
        assertTrue(Matcher.score(source, untagged("/music/Other/Unknown Album/[BYT2mp3.info] - Never Grow Up (256kbps).mp3"), Matcher.SERVER_POLICY) < 1.0)
        // Already in the target: found by its file.
        assertEquals("n1", Matcher.TrackIndex(listOf(c)).best(source)?.id)
    }

    @Test fun anXArtistOrAlbumIsEmpty() {
        val song = Track(id = "a", title = "Never Grow Up", artists = listOf("Taylor Swift"), album = "Speak Now", durationMs = 290_000)
        val noArtist = song.copy(artists = emptyList())
        for (x in listOf("x", "X", " x ")) {
            assertEquals(Matcher.score(noArtist, song), Matcher.score(song.copy(artists = listOf(x)), song), 1e-9)
            assertEquals(Matcher.score(song.copy(album = ""), song.copy(album = "Fearless")), Matcher.score(song.copy(album = x), song.copy(album = "Fearless")), 1e-9)
        }
        assertTrue(Matcher.score(song.copy(artists = listOf("x")), song) > Matcher.score(song.copy(artists = listOf("Xtc")), song))
        // The band X is X on both sides.
        val band = Track(id = "b", title = "Los Angeles", artists = listOf("X"), album = "Los Angeles", durationMs = 140_000)
        assertEquals(1.0, Matcher.score(band, band.copy(id = "c")), 1e-9)
        assertTrue(Matcher.placeholder(" X ") && !Matcher.placeholder("XX") && !Matcher.placeholder("×"))
    }

    @Test fun subsonicListsTheFilesPath() {
        val t = SubsonicProvider().toTrack(parseJson("""{"id":"s1","title":"Battery","path":"Metallica/Master of Puppets/01 - Battery.mp3"}"""))!!
        assertEquals("Metallica/Master of Puppets/01 - Battery.mp3", t.path)
        assertNull(SubsonicProvider().toTrack(parseJson("""{"id":"s1","title":"Battery"}"""))!!.path)
    }

    @Test fun libraryFilesKeepTheirPathsThroughTheCsv() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict><key>Tracks</key><dict>
<key>1</key><dict><key>Track ID</key><integer>1</integer><key>Name</key><string>Never Grow Up</string><key>Artist</key><string>x</string>
<key>Track Type</key><string>File</string><key>Location</key><string>$itunes</string></dict>
</dict><key>Playlists</key><array></array></dict></plist>"""
        val read = ItunesLibrary.read(xml).asOneList().single()
        assertEquals(itunes, read.path)
        val again = CsvCodec.parse(CsvCodec.encode(listOf(read))).single()
        assertEquals(itunes, again.path)
        assertEquals(read.id, again.id)
        // A file without paths is written as before.
        assertFalse("path" in CsvCodec.encode(listOf(read.copy(path = null))).lineSequence().first())
        // M3U entries that name a file keep it; a stream address is no file.
        val m3u = PlaylistFiles.parseM3u("#EXTM3U\n#EXTINF:200,Artist - Song\n/music/Artist/Album/01 Song.mp3\nhttp://radio.example/live\n")
        assertEquals(listOf("/music/Artist/Album/01 Song.mp3", null), m3u.map { it.path })
    }

    /** The real case: a title search does not find the untagged file, its file name does; it is no song to check. */
    @Test fun aSyncFindsTheUntaggedFileByItsName() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc")
        val dst = object : MemoryService("subsonic") {
            override val matchesByPath: Boolean get() = true
            val asked = ArrayList<String>()
            override suspend fun search(ctx: Env, track: Track): List<Track> { asked += track.title; return super.search(ctx, track) }
        }
        Providers.testDoubles = listOf(src, dst)
        try {
            src.lists["p"] = mutableListOf(source)
            dst.catalogue += untagged("[Unknown Artist]/[Unknown Album]/[BYT2mp3.info] - Never Grow Up (256kbps).mp3")
            dst.lists["t"] = mutableListOf()
            val job = SyncJob(id = "lib", name = "Library", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("subsonic", "t", "t"))
                .also { env.store.upsertJob(it) }
            val plan = SyncEngine(env).plan(job, createTarget = false, interactive = true)
            assertEquals(listOf("n1"), plan.toAdd.map { it.id })
            assertEquals(emptyList<Any>(), plan.uncertain)
            assertEquals("the file's name right after the first search", "[BYT2mp3.info] - Never Grow Up (256kbps)", dst.asked[1])
        } finally {
            Providers.testDoubles = emptyList()
        }
    }

    // ------------------------------------------------------------------ the file's name alone

    /** The e2e library's untagged file, as an M3U of paths without #EXTINF lines lists it: no length. */
    private val m3uSource = PlaylistFiles.parseM3u("#EXTM3U\n/home/me/music/Untagged/Nameless Album/01 Hit The Lights.mp3\n").single()
    /** How Navidrome lists that file (CI run 46871981770): a path made up of its placeholders, the file's own name. */
    private fun navidrome(id: String = "n1", name: String = "01 Hit The Lights.mp3", durationMs: Long = 6_000) = Track(
        id = id, title = name.substringBeforeLast('.'), artists = listOf("[Unknown Artist]"), album = "[Unknown Album]",
        durationMs = durationMs, path = "[Unknown Artist]/[Unknown Album]/$name",
    )
    private fun best(src: Track, vararg cands: Track) = Matcher.bestScored(src, cands.toList(), 0.0, Matcher.SERVER_POLICY)

    @Test fun navidromesMadeUpPathIsKnownByItsPlaceholders() {
        assertTrue(PathMatch.synthetic("[Unknown Artist]/[Unknown Album]/01 Hit The Lights.mp3"))
        assertTrue(PathMatch.synthetic("Metallica/[Unknown Album]/Battery.mp3"))
        assertFalse(PathMatch.synthetic("/music/Untagged/Nameless Album/01 Hit The Lights.mp3"))
        assertFalse(PathMatch.synthetic("Unknown Artist/Unknown Album/x.mp3"))
        // A file named so is no folder.
        assertFalse(PathMatch.synthetic("/music/A/[Unknown Album]"))
        assertFalse(PathMatch.synthetic(null))
    }

    @Test fun genericFileNames() {
        for (n in listOf("01 Track.mp3", "track01.mp3", "Audio Track 1.mp3", "Track 07.flac", "01.mp3", "1-02.m4a", "Piste 3.flac",
            "Traccia 12.mp3", "CD1 Track 3.wav", "02 Intro.mp3", "Untitled.mp3", "[01] track.mp3")) {
            assertTrue(n, PathMatch.generic(PathMatch.tail("/m/$n").last()))
        }
        for (n in listOf("01 Hit The Lights.mp3", "[BYT2mp3.info] - Never Grow Up (256kbps).mp3", "Track of My Tears.mp3", "Intro (Reprise) Medley.mp3")) {
            assertFalse(n, PathMatch.generic(PathMatch.tail("/m/$n").last()))
        }
    }

    @Test fun anUntaggedFileOnNavidromeIsFoundByItsNameAndLength() {
        assertEquals(0L, m3uSource.durationMs)
        assertTrue("its tags alone do not find it", Matcher.score(m3uSource, navidrome(), Matcher.SERVER_POLICY) < Matcher.SERVER_POLICY.acceptThreshold)
        // A tagged song of that title is not it either: the file is.
        val tagged = Track(id = "m1", title = "Hit The Lights", artists = listOf("Metallica"), album = "Kill 'Em All", durationMs = 257_000, path = "Metallica/Kill 'Em All/01 - Hit The Lights.mp3")
        val found = best(m3uSource, tagged, navidrome())!!
        assertEquals("n1", found.track.id)
        assertEquals(Matcher.FILE_NAME_SCORE, found.score, 0.0)
        assertTrue(found.score >= MatchPolicy(strictness = 2).reviewThreshold && found.score < 1.0)
        // Lengths known on both sides: within 2 s.
        val timed = m3uSource.copy(durationMs = 7_000)
        assertEquals(Matcher.FILE_NAME_SCORE, best(timed, navidrome())!!.score, 0.0)
        assertEquals(Matcher.FILE_NAME_SCORE, best(timed.copy(durationMs = 4_000), navidrome())!!.score, 0.0)
        // Already in the target: found there too.
        assertEquals("n1", Matcher.TrackIndex(listOf(tagged, navidrome())).best(m3uSource)?.id)
    }

    @Test fun lengthsFiveSecondsApartAreAnotherFile() {
        val far = m3uSource.copy(durationMs = 11_000)
        assertTrue(best(far, navidrome())!!.score < Matcher.FILE_NAME_SCORE)
        assertTrue(best(far, navidrome())!!.score < Matcher.SERVER_POLICY.acceptThreshold)
        assertNull(Matcher.TrackIndex(listOf(navidrome())).best(far))
    }

    @Test fun twoFilesOfTheNameAreNoMatchByIt() {
        val other = Track(id = "j2", title = "01 Hit The Lights", artists = emptyList(), album = "", durationMs = 6_000, path = "/music/Covers/Live/01 Hit The Lights.mp3")
        assertTrue(best(m3uSource, navidrome(), other)!!.score < Matcher.FILE_NAME_SCORE)
        assertTrue(best(m3uSource, navidrome(), navidrome(id = "n2"))!!.score < Matcher.FILE_NAME_SCORE)
        assertNull(Matcher.TrackIndex(listOf(navidrome(), other)).best(m3uSource))
        // The same song listed twice is one file.
        assertEquals(Matcher.FILE_NAME_SCORE, best(m3uSource, navidrome(), navidrome())!!.score, 0.0)
    }

    @Test fun aGenericNameIsNeverEnough() {
        for (n in listOf("01 Track.mp3", "track01.mp3", "Audio Track 1.mp3")) {
            val src = PlaylistFiles.parseM3u("#EXTM3U\n/home/me/music/Untagged/Nameless Album/$n\n").single()
            assertTrue(n, (best(src, navidrome(name = n))?.score ?: 0.0) < Matcher.FILE_NAME_SCORE)
            assertTrue(n, (best(src.copy(durationMs = 6_000), navidrome(name = n))?.score ?: 0.0) < Matcher.FILE_NAME_SCORE)
        }
    }

    @Test fun anotherExtensionIsAnotherFile() {
        assertTrue(best(m3uSource, navidrome(name = "01 Hit The Lights.flac"))!!.score < Matcher.FILE_NAME_SCORE)
    }

    @Test fun realPathsInOtherFoldersNeedTheLengths() {
        val moved = Track(id = "j1", title = "01 Hit The Lights", artists = emptyList(), album = "", durationMs = 6_000, path = "/music/Old Stuff/Misc/01 Hit The Lights.mp3")
        // No length on the source: the folders say another file, the name alone does not overrule them.
        assertTrue(best(m3uSource, moved)!!.score < Matcher.FILE_NAME_SCORE)
        assertEquals(Matcher.FILE_NAME_SCORE, best(m3uSource.copy(durationMs = 5_000), moved)!!.score, 0.0)
        assertTrue(best(m3uSource.copy(durationMs = 1_000), moved)!!.score < Matcher.FILE_NAME_SCORE)
    }

    @Test fun theRealPathStillCountsInFull() {
        // Jellyfin lists the real path: the whole tail agrees.
        val jellyfin = Track(id = "j1", title = "01 Hit The Lights", artists = emptyList(), album = "", durationMs = 6_000, path = "/music/Untagged/Nameless Album/01 Hit The Lights.mp3")
        assertEquals(1.0, best(m3uSource, jellyfin)!!.score, 0.0)
        assertEquals(1.0, best(m3uSource, jellyfin, navidrome(id = "n2"))!!.score, 0.0)
        // raykai's iTunes file against Navidrome's "[Unknown Artist]/[Unknown Album]/…": its folders are the placeholders' names.
        val c = untagged("[Unknown Artist]/[Unknown Album]/[BYT2mp3.info] - Never Grow Up (256kbps).mp3")
        assertEquals(1.0, best(source, c)!!.score, 0.0)
        assertEquals(1.0, best(source, c, untagged("/music/Other/x/[BYT2mp3.info] - Never Grow Up (256kbps).mp3").copy(id = "n2"))!!.score, 0.0)
    }

    /** The e2e's case through a sync: the file name's search finds it, and it is no song to check. */
    @Test fun aSyncFindsTheUntaggedFileOnNavidromeByItsName() = runBlocking {
        val env = ContractEnv()
        val src = MemoryService("msrc")
        val dst = object : MemoryService("subsonic") {
            override val matchesByPath: Boolean get() = true
        }
        Providers.testDoubles = listOf(src, dst)
        try {
            src.lists["p"] = mutableListOf(m3uSource)
            dst.catalogue += navidrome()
            dst.lists["t"] = mutableListOf()
            val job = SyncJob(id = "m3u", name = "Paths", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("subsonic", "t", "t"))
                .also { env.store.upsertJob(it) }
            val plan = SyncEngine(env).plan(job, createTarget = false, interactive = true)
            assertEquals(listOf("n1"), plan.toAdd.map { it.id })
            assertEquals(emptyList<Any>(), plan.uncertain)
        } finally {
            Providers.testDoubles = emptyList()
        }
    }

    @Test fun serverPolicyStillScoresWithoutPaths() {
        // Nothing changes for songs without a path.
        val a = Track(id = "a", title = "In the End", artists = listOf("Linkin Park"), durationMs = 216_000)
        assertEquals(Matcher.score(a, a.copy(id = "b"), MatchPolicy()), Matcher.score(a.copy(path = "/x/y/z.mp3"), a.copy(id = "b"), MatchPolicy()), 0.0)
    }
}
