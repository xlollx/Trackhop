package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.sql.DriverManager
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Backups of other music apps, made here with SQLite itself and invented songs: their playlists, picked as a library's. */
class AppBackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n = 0

    private fun db(vararg sql: String): ByteArray {
        val f = File(tmp.root, "t${n++}.db")
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c -> c.createStatement().use { st -> sql.forEach { st.execute(it) } } }
        return f.readBytes()
    }
    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun read(b: ByteArray): ItunesLibrary { assertTrue(AppBackup.isOne { b.inputStream() }); return AppBackup.read({ b.inputStream() }, "Liked") }
    private fun shown(l: ItunesLibrary) = l.choices.map { p -> p.name to l.tracksOf(p).map { "${it.artistLine} - ${it.title}" } }
    private fun why(b: ByteArray) = (runCatching { AppBackup.read({ b.inputStream() }, "Liked") }.exceptionOrNull() as? AppBackup.Unreadable)?.reason

    /** InnerTune's tables; [more]: what the apps made from it added to a song later, in databases that had songs already. */
    private fun tune(vararg more: String) = db(
        "CREATE TABLE `song` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `duration` INTEGER NOT NULL, `thumbnailUrl` TEXT, `albumId` TEXT, `albumName` TEXT, `liked` INTEGER NOT NULL, `totalPlayTime` INTEGER NOT NULL, `inLibrary` INTEGER, PRIMARY KEY(`id`))",
        "CREATE TABLE `artist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `thumbnailUrl` TEXT, `lastUpdateTime` INTEGER NOT NULL, `bookmarkedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE TABLE `playlist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `browseId` TEXT, PRIMARY KEY(`id`))",
        "CREATE TABLE `song_artist_map` (`songId` TEXT NOT NULL, `artistId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `artistId`), FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE `playlist_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` TEXT NOT NULL, `songId` TEXT NOT NULL, `position` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE TABLE `search_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `query` TEXT NOT NULL)",
        "INSERT INTO search_history (query) VALUES ('nobody should see this')",
        "INSERT INTO song VALUES ('aaaaaaaaaa1','Slow Ferry',187,NULL,'x','Harbour',0,0,NULL),('aaaaaaaaaa2','Tall Grass',201,NULL,NULL,NULL,1,0,NULL),('aaaaaaaaaa3','Second Snow',-1,NULL,NULL,NULL,1,0,1700000000000),('aaaaaaaaaa4','Only heard once',100,NULL,NULL,NULL,0,99,NULL),('LAlocal001','Kitchen Demo',60,NULL,NULL,NULL,0,0,1700000000000)",
        "INSERT INTO artist VALUES ('a1','Harbour Lights Club',NULL,0,NULL),('a2','Paper Owls',NULL,0,NULL),('a3','Mira Tolle',NULL,0,NULL)",
        "INSERT INTO song_artist_map VALUES ('aaaaaaaaaa1','a1',0),('aaaaaaaaaa2','a3',1),('aaaaaaaaaa2','a2',0),('aaaaaaaaaa3','a3',0)",
        "INSERT INTO playlist VALUES ('LP1','Road trip',NULL),('LP2','Empty',NULL),('LP3','Evening',NULL)",
        "INSERT INTO playlist_song_map (playlistId,songId,position) VALUES ('LP1','aaaaaaaaaa2',1),('LP1','aaaaaaaaaa1',0),('LP3','aaaaaaaaaa1',0),('LP1','aaaaaaaaaa1',2),('LP1','gone','3')",
        *more,
    )

    @Test fun innerTuneAndItsFamily() {
        val b = zip("settings.preferences_pb" to ByteArray(300), "song.db" to tune())
        val l = read(b)
        assertEquals(
            listOf(
                "Liked" to listOf("Paper Owls, Mira Tolle - Tall Grass", "Mira Tolle - Second Snow"),
                "Road trip" to listOf("Harbour Lights Club - Slow Ferry", "Paper Owls, Mira Tolle - Tall Grass", "Harbour Lights Club - Slow Ferry"),
                "Evening" to listOf("Harbour Lights Club - Slow Ferry"),
            ), shown(l),
        )
        val t = l.tracksOf(l.choices[1])[0]
        assertEquals(187_000L, t.durationMs); assertEquals("Harbour", t.album)
        assertEquals(listOf("Slow Ferry", "Tall Grass", "Second Snow", "Kitchen Demo"), l.asOneList().map { it.title })
        assertEquals("a file of the phone has no video", setOf("aaaaaaaaaa1", "aaaaaaaaaa2", "aaaaaaaaaa3"), l.videos.values.toSet())
        assertTrue(l.worthPicking)
    }

    @Test fun columnsOfLaterVersions() {
        val l = read(zip("song.db" to tune(
            "ALTER TABLE song ADD COLUMN `likedDate` INTEGER DEFAULT NULL", "ALTER TABLE song ADD COLUMN `isEpisode` INTEGER NOT NULL DEFAULT 0",
            "UPDATE song SET likedDate=5 WHERE id='aaaaaaaaaa2'", "UPDATE song SET likedDate=9 WHERE id='aaaaaaaaaa3'", "UPDATE song SET isEpisode=1 WHERE id='LAlocal001'",
        )))
        assertEquals("the last one liked first", listOf("Second Snow", "Tall Grass"), l.tracksOf(l.choices[0]).map { it.title })
        assertEquals(1, l.leftOutWhy.podcasts)
    }

    @Test fun viMusicAndItsFamily() {
        val b = db(
            "CREATE TABLE `Song` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `artistsText` TEXT, `durationText` TEXT, `thumbnailUrl` TEXT, `likedAt` INTEGER, `totalPlayTimeMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE `Playlist` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `browseId` TEXT)",
            "CREATE TABLE `SongPlaylistMap` (`songId` TEXT NOT NULL, `playlistId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `playlistId`))",
            "CREATE TABLE `Album` (`id` TEXT NOT NULL, `title` TEXT, PRIMARY KEY(`id`))", "CREATE TABLE `SongAlbumMap` (`songId` TEXT NOT NULL, `albumId` TEXT NOT NULL, `position` INTEGER, PRIMARY KEY(`songId`, `albumId`))",
            "INSERT INTO Song VALUES ('bbbbbbbbbb1','e:Slow Ferry','Harbour Lights Club','3:07',NULL,NULL,0),('bbbbbbbbbb2','Tall Grass','Paper Owls & Mira Tolle','1:02:03',NULL,7,5),('bbbbbbbbbb3','Never again','Nobody',NULL,NULL,-1,5)",
            "INSERT INTO Playlist (name) VALUES ('pinned:Road trip')", "INSERT INTO SongPlaylistMap VALUES ('bbbbbbbbbb2',1,0),('bbbbbbbbbb1',1,1)",
            "INSERT INTO Album VALUES ('m1','Harbour')", "INSERT INTO SongAlbumMap VALUES ('bbbbbbbbbb1','m1',NULL)",
        )
        val l = read(b)
        assertEquals(listOf("Liked" to listOf("Paper Owls & Mira Tolle - Tall Grass"), "Road trip" to listOf("Paper Owls & Mira Tolle - Tall Grass", "Harbour Lights Club - Slow Ferry")), shown(l))
        val (a, c) = l.tracksOf(l.choices[1]).let { it[0] to it[1] }
        assertEquals(3_723_000L, a.durationMs); assertEquals(187_000L, c.durationMs); assertEquals("Harbour", c.album)
    }

    @Test fun newPipesOwnPlaylists() {
        val b = db(
            "CREATE TABLE streams (uid INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, service_id INTEGER NOT NULL, url TEXT NOT NULL, title TEXT NOT NULL, stream_type TEXT NOT NULL, duration INTEGER NOT NULL, uploader TEXT NOT NULL)",
            "CREATE TABLE playlists (uid INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT)", "CREATE TABLE playlist_stream_join (playlist_id INTEGER NOT NULL, stream_id INTEGER NOT NULL, join_index INTEGER NOT NULL, PRIMARY KEY(playlist_id, join_index))",
            "INSERT INTO streams (service_id,url,title,stream_type,duration,uploader) VALUES (0,'https://www.youtube.com/watch?v=cccccccccc1','Harbour Lights Club - Slow Ferry (Official Video)','VIDEO_STREAM',187,'HarbourVEVO'),(0,'https://www.youtube.com/watch?v=cccccccccc2','Tall Grass','VIDEO_STREAM',201,'Paper Owls - Topic'),(0,'https://www.youtube.com/watch?v=cccccccccc3','Something only watched','VIDEO_STREAM',9,'Somebody')",
            "INSERT INTO playlists (name) VALUES ('Road trip')", "INSERT INTO playlist_stream_join VALUES (1,2,0),(1,1,1)",
        )
        val l = read(zip("newpipe.db" to b, "preferences.json" to "{}".toByteArray()))
        assertEquals(listOf("Road trip" to listOf("Paper Owls - Tall Grass", "Harbour Lights Club - Slow Ferry")), shown(l))
        assertEquals("nothing of what was only watched", 2, l.trackCount)
        assertEquals(setOf("cccccccccc1", "cccccccccc2"), l.videos.values.toSet())
    }

    @Test fun whatIsNoneIsSaid() {
        for (b in listOf("title,artist\r\nTall Grass,Paper Owls".toByteArray(), ByteArray(0), zip("a.csv" to "x".toByteArray()))) assertFalse(AppBackup.isOne { b.inputStream() })
        assertEquals(AppBackup.Reason.UNKNOWN, why(db("CREATE TABLE notes (id INTEGER PRIMARY KEY, words TEXT)")))
        val whole = zip("song.db" to tune())
        assertEquals(AppBackup.Reason.DAMAGED, why(whole.copyOf(whole.size / 2)))
        assertEquals(AppBackup.Reason.DAMAGED, why(tune().let { it.copyOf(it.size - 5_000) }))
        assertEquals("a table of the family is not there", AppBackup.Reason.UNKNOWN, why(db("CREATE TABLE playlist_song_map (id INTEGER PRIMARY KEY, playlistId TEXT, songId TEXT, position INTEGER)")))
    }

    /** Saved as a File playlist, a sync to YouTube takes the very videos of the backup. */
    @Test fun theVideosAreRememberedForASync() = runBlocking {
        val env = ContractEnv(); val l = read(zip("song.db" to tune()))
        val name = LocalFilesProvider.importTracks(env, "Road trip", l, l.tracksOf(l.choices[1]))
        val saved = LocalFilesProvider.tracks(env, name)
        assertEquals(listOf("aaaaaaaaaa1", "aaaaaaaaaa2", "aaaaaaaaaa1"), saved.map { env.store.cachedMatch(LocalFilesProvider.id, it.id, "ytm") })
        assertFalse("nobody_should_see" in env.store.data.toString() || "nobody should see" in env.store.data.toString())
    }
}
