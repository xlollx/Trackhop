package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.NoRetry
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Playlists added to a NewPipe backup: databases made here by SQLite with NewPipe's own published
 * schema, written by [SqliteFile], then opened by SQLite again: sound (integrity_check, foreign keys),
 * the new rows there, every other row and every untouched page as before.
 */
class NewPipeBackupTest {
    @get:Rule val folder = TemporaryFolder()
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun <T> sql(file: File, block: (Connection) -> T): T = DriverManager.getConnection("jdbc:sqlite:${file.path}").use(block)
    private fun Connection.run(vararg s: String) = createStatement().use { st -> s.forEach { st.execute(it) } }
    private fun Connection.rows(q: String): List<List<Any?>> = createStatement().use { st ->
        st.executeQuery(q).use { r -> buildList { while (r.next()) add((1..r.metaData.columnCount).map { i -> r.getObject(i).let { if (it is ByteArray) it.toList() else it } }) } }
    }

    /** A NewPipe database of [version] with [streams] videos, a third in a playlist, half watched. */
    private fun database(version: Int = 9, streams: Int = 40, lists: Int = 3, pageSize: Int = 4096, vacuum: String = "NONE", seed: Long = 1): File {
        val rnd = Random(seed)
        val f = File(folder.root, "np-$version-$streams-$lists-$pageSize-$vacuum-$seed.db")
        val schema = javaClass.getResource("/newpipe/${version.coerceIn(8, 9)}.sql")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("--") }
        sql(f) { c ->
            c.run("PRAGMA page_size=$pageSize", "PRAGMA auto_vacuum=$vacuum")
            c.run(*schema.toTypedArray())
            c.run("PRAGMA user_version=$version")
            c.autoCommit = false
            c.prepareStatement("INSERT INTO streams (service_id,url,title,stream_type,duration,uploader,uploader_url,thumbnail_url,view_count,textual_upload_date,upload_date,is_upload_date_approximation) VALUES (?,?,?,'VIDEO_STREAM',?,?,?,?,?,NULL,?,1)").use { p ->
                for (i in 1..streams) {
                    p.setInt(1, if (i % 9 == 0) 1 else 0)
                    p.setString(2, if (i % 9 == 0) "https://soundcloud.com/a/$i" else "https://www.youtube.com/watch?v=" + video(i))
                    // Now and then a title past a page: SQLite keeps the rest on overflow pages.
                    p.setString(3, "Titolo è $i " + "x".repeat(if (i % 11 == 0) rnd.nextInt(3 * pageSize) else rnd.nextInt(60)))
                    p.setInt(4, rnd.nextInt(100_000)); p.setString(5, "Uploader ${rnd.nextInt(20)}"); p.setString(6, if (i % 2 == 0) null else "https://www.youtube.com/channel/$i")
                    p.setString(7, "https://i.ytimg.com/vi/$i/x.jpg"); p.setLong(8, rnd.nextLong()); p.setLong(9, 1_600_000_000_000 + i)
                    p.addBatch()
                }
                p.executeBatch()
            }
            for (l in 1..lists) {
                c.run("INSERT INTO playlists (name,is_thumbnail_permanent,thumbnail_stream_id${if (version >= 9) ",display_index" else ""}) VALUES ('List $l',0,$l${if (version >= 9) ",${l - 1}" else ""})")
                for (j in 0 until streams / 3) c.run("INSERT INTO playlist_stream_join VALUES ($l,${1 + rnd.nextInt(streams)},$j)")
            }
            for (i in 1..streams step 2) c.run("INSERT INTO stream_history VALUES ($i,${1_700_000_000_000 + i},1)", "INSERT INTO stream_state VALUES ($i,${i * 1000})")
            c.run("INSERT INTO subscriptions (service_id,url,name,notification_mode) VALUES (0,'https://www.youtube.com/channel/UC1','A channel',0)", "INSERT INTO search_history (creation_date,service_id,search) VALUES (1,0,'a search')")
            c.commit()
        }
        return f
    }

    private fun video(i: Int) = "vid%08d".format(i)
    private fun song(i: Int, title: String = "Song $i") = NewPipeBackup.Song(video(i), title, "Band", 201_900)

    private fun zip(db: ByteArray, vararg more: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> (listOf("newpipe.db" to db) + more).forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    private fun unzip(b: ByteArray): Map<String, ByteArray> = ZipInputStream(ByteArrayInputStream(b)).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes() } }

    private fun add(zip: ByteArray, vararg lists: NewPipeBackup.Entry): Pair<List<NewPipeBackup.Added>, ByteArray> {
        val out = ByteArrayOutputStream()
        return NewPipeBackup.add({ ByteArrayInputStream(zip) }, lists.toList(), out) to out.toByteArray()
    }

    private val tables = listOf(
        "subscriptions", "search_history", "stream_history", "stream_state", "remote_playlists", "feed", "feed_group", "feed_group_subscription_join",
        "feed_last_updated", "room_master_table", "sqlite_master",
    )

    /** What must hold for any backup: SQLite finds the copy sound, and everything that was there is there. */
    private fun check(before: File, after: File, ownStreams: Long, ownLists: Long) = sql(before) { a -> sql(after) { b ->
        assertEquals(listOf(listOf("ok")), b.rows("PRAGMA integrity_check"))
        assertEquals(emptyList<Any>(), b.rows("PRAGMA foreign_key_check"))
        for (p in listOf("user_version", "page_size", "auto_vacuum", "encoding", "journal_mode")) assertEquals(p, a.rows("PRAGMA $p"), b.rows("PRAGMA $p"))
        for (t in tables) assertEquals(t, a.rows("SELECT rowid,* FROM $t"), b.rows("SELECT rowid,* FROM $t"))
        assertEquals(a.rows("SELECT * FROM streams ORDER BY uid"), b.rows("SELECT * FROM streams WHERE uid<=$ownStreams ORDER BY uid"))
        assertEquals(a.rows("SELECT * FROM playlists ORDER BY uid"), b.rows("SELECT * FROM playlists WHERE uid<=$ownLists ORDER BY uid"))
        assertEquals(a.rows("SELECT rowid,* FROM playlist_stream_join ORDER BY rowid"), b.rows("SELECT rowid,* FROM playlist_stream_join WHERE playlist_id<=$ownLists ORDER BY rowid"))
    } }

    /** The pages of [db] that belong to the tables nothing is added to, by number. */
    private fun untouched(db: File): List<Int> = sql(db) { c ->
        c.rows("SELECT pageno FROM dbstat WHERE name NOT IN ('streams','index_streams_service_id_url','playlists','index_playlists_name','playlist_stream_join','index_playlist_stream_join_playlist_id_join_index','index_playlist_stream_join_stream_id','sqlite_autoindex_playlist_stream_join_1','sqlite_sequence')")
            .map { (it[0] as Number).toInt() }
    }

    /** Typed where a service is looked for: from three letters on, however it is written. */
    @Test fun aSearchOfServicesNamesIt() {
        for (q in listOf("NewPipe", "new pipe", "newp", " PIPE ")) assertTrue(q, NewPipeBackup.named(q))
        for (q in listOf("", "ne", "newpipes", "spotify")) assertFalse(q, NewPipeBackup.named(q))
    }

    @Test fun playlistsGoIntoACopyAndEverythingElseStays() {
        for (version in 7..9) {
            val db = database(version)
            val settings = byteArrayOf(1, 2, 3); val prefs = """{"theme":"dark"}""".toByteArray()
            val zip = zip(db.readBytes(), "newpipe.settings" to settings, "preferences.json" to prefs); val given = zip.copyOf()
            // Songs 5 and 6 are in the database already; "List 2" is a name it has.
            val (added, out) = add(zip, NewPipeBackup.Entry("Road trip", listOf(song(100), song(5), song(101), song(100))), NewPipeBackup.Entry("List 2", listOf(song(6), song(101))), NewPipeBackup.Entry("Empty", emptyList()))
            assertArrayEquals("the file given", given, zip)
            assertEquals(listOf(NewPipeBackup.Added("Road trip", 4), NewPipeBackup.Added("List 2 (2)", 2)), added)
            val files = unzip(out)
            assertEquals(listOf("newpipe.db", "newpipe.settings", "preferences.json"), files.keys.toList())
            assertArrayEquals(settings, files["newpipe.settings"]); assertArrayEquals(prefs, files["preferences.json"])
            val after = File(folder.root, "after-$version.db").apply { writeBytes(files["newpipe.db"]!!) }
            check(db, after, 40, 3)
            sql(after) { c ->
                assertEquals(listOf(listOf<Any?>(41, "https://www.youtube.com/watch?v=vid00000100", "Song 100", "VIDEO_STREAM", 201, "Band", null, "https://i.ytimg.com/vi/vid00000100/hqdefault.jpg"), listOf<Any?>(42, "https://www.youtube.com/watch?v=vid00000101", "Song 101", "VIDEO_STREAM", 201, "Band", null, "https://i.ytimg.com/vi/vid00000101/hqdefault.jpg")),
                    c.rows("SELECT uid,url,title,stream_type,duration,uploader,uploader_url,thumbnail_url FROM streams WHERE uid>40"))
                assertEquals(listOf(listOf<Any?>(4, "Road trip", 0, 41), listOf<Any?>(5, "List 2 (2)", 0, 6)), c.rows("SELECT uid,name,is_thumbnail_permanent,thumbnail_stream_id FROM playlists WHERE uid>3"))
                if (version == 9) assertEquals(listOf(listOf<Any?>(-1), listOf<Any?>(-1)), c.rows("SELECT display_index FROM playlists WHERE uid>3"))
                assertEquals(listOf(41, 5, 42, 41), c.rows("SELECT stream_id FROM playlist_stream_join WHERE playlist_id=4 ORDER BY join_index").map { it[0] })
                // NewPipe goes on from there: its next rows take the next numbers.
                c.run("INSERT INTO streams (service_id,url,title,stream_type,duration,uploader) VALUES (0,'u','t','VIDEO_STREAM',1,'b')")
                assertEquals(43, c.rows("SELECT max(uid) FROM streams")[0][0])
            }
            assertEquals(listOf("List 1", "List 2", "List 3", "Road trip", "List 2 (2)"), NewPipeBackup.playlists { ByteArrayInputStream(out) }.map { it.name })
        }
    }

    /** The first page holds counters that move; every other page of the tables not written is the same bytes. */
    @Test fun thePagesOfTheOtherTablesAreTheSameBytes() {
        for (vacuum in listOf("NONE", "FULL")) {
            val db = database(streams = 900, vacuum = vacuum); val before = db.readBytes()
            val after = unzip(add(zip(before), NewPipeBackup.Entry("New", (1..700).map { song(5000 + it) })).second)["newpipe.db"]!!
            val pages = untouched(db)
            assertTrue("${pages.size}", pages.size > 20)
            for (n in pages) for (i in (n - 1) * 4096 until n * 4096) {
                // The header: how many pages, the free list and the change counters.
                if (n == 1 && (i in 24..39 || i in 92..95)) continue
                if (before[i] != after[i]) fail("page $n, byte $i")
            }
        }
    }

    @Test fun databasesOfEverySizeStaySound() {
        var n = 0
        for (pageSize in listOf(512, 1024, 4096, 65536)) for (vacuum in listOf("NONE", "FULL", "INCREMENTAL")) for ((streams, songs) in listOf(0 to 1, 3 to 0, 30 to 3, 250 to 400, 1500 to 2500)) {
            n++
            if (pageSize == 65536 && vacuum == "INCREMENTAL") continue
            val db = database(if (n % 2 == 0) 9 else 7, streams, if (streams == 0) 0 else 2, pageSize, vacuum, n.toLong())
            val rnd = Random(n.toLong())
            val entry = NewPipeBackup.Entry("Città ${"y".repeat(rnd.nextInt(pageSize.coerceAtMost(5000)))}", (1..songs).map { song(1 + rnd.nextInt(streams + 2 * songs), "S".repeat(1 + rnd.nextInt(if (it % 50 == 0) 4 * pageSize else 80))) })
            val (added, out) = add(zip(db.readBytes()), entry)
            assertEquals(if (songs == 0) 0 else 1, added.size)
            val after = File(folder.root, "out.db").apply { writeBytes(unzip(out)["newpipe.db"]!!) }
            check(db, after, streams.toLong(), if (streams == 0) 0L else 2L)
            sql(after) { c ->
                if (songs > 0) assertEquals(entry.songs.map { "https://www.youtube.com/watch?v=${it.id}" }, c.rows("SELECT s.url FROM playlist_stream_join j JOIN streams s ON s.uid=j.stream_id WHERE j.playlist_id=(SELECT max(uid) FROM playlists) ORDER BY j.join_index").map { it[0] })
                // Its own free pages and trees hold up to more writing.
                c.run("DELETE FROM playlist_stream_join WHERE playlist_id=1", "VACUUM")
                assertEquals(listOf(listOf("ok")), c.rows("PRAGMA integrity_check"))
            }
            // And a second time over the copy.
            val again = File(folder.root, "again.db").apply { writeBytes(unzip(add(out, NewPipeBackup.Entry("Again", (1..40).map { song(90_000 + it) })).second)["newpipe.db"]!!) }
            sql(again) { c -> assertEquals(listOf(listOf("ok")), c.rows("PRAGMA integrity_check")) }
            db.delete(); after.delete(); again.delete()
        }
    }

    /** Rows deleted before leave holes and free pages, and their numbers are never given again. */
    @Test fun aDatabaseWithDeletedRowsStaysSound() {
        val db = database(streams = 600)
        sql(db) { it.run("DELETE FROM playlist_stream_join", "DELETE FROM playlists WHERE uid>1", "DELETE FROM stream_history", "DELETE FROM stream_state", "DELETE FROM streams WHERE uid%3=0 OR uid>500") }
        val after = File(folder.root, "holes.db").apply { writeBytes(unzip(add(zip(db.readBytes()), NewPipeBackup.Entry("New", (1..300).map { song(7000 + it) })).second)["newpipe.db"]!!) }
        check(db, after, 600, 3)
        sql(after) { c -> assertEquals(listOf<Any?>(601, 4), c.rows("SELECT (SELECT min(uid) FROM streams WHERE uid>500),(SELECT max(uid) FROM playlists)")[0]) }
    }

    private fun refused(reason: String, zip: ByteArray) {
        val out = ByteArrayOutputStream()
        try { NewPipeBackup.add({ ByteArrayInputStream(zip) }, listOf(NewPipeBackup.Entry("x", listOf(song(999)))), out); fail(reason) } catch (e: NewPipeBackup.Refused) { assertEquals(reason, e.reason) }
        assertEquals("nothing is written", 0, out.size())
    }

    @Test fun whatIsNotAKnownBackupIsRefusedAndNothingIsWritten() {
        val db = database().readBytes()
        refused("newpipe_error_not_backup", "not a zip".toByteArray())
        refused("newpipe_error_not_backup", unzip(zip(db)).let { ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("other.txt")); z.closeEntry() } }.toByteArray() })
        refused("newpipe_error_not_backup", zip(db, "newpipe.db-wal" to byteArrayOf(1)))
        refused("newpipe_error_damaged", zip("SQLite format 3".toByteArray()))
        refused("newpipe_error_damaged", zip(db.copyOf(db.size / 2)))
        refused("newpipe_error_damaged", zip(db).let { it.copyOf(it.size / 2) })
        refused("newpipe_error_version", zip(database(10, seed = 2).readBytes()))
        refused("newpipe_error_version", zip(database(6, seed = 3).readBytes()))
        val trigger = database(seed = 4).also { f -> sql(f) { it.run("CREATE TRIGGER t AFTER INSERT ON streams BEGIN DELETE FROM feed; END") } }
        refused("newpipe_error_version", zip(trigger.readBytes()))
        val column = database(seed = 5).also { f -> sql(f) { it.run("ALTER TABLE playlists ADD COLUMN colour TEXT") } }
        refused("newpipe_error_version", zip(column.readBytes()))
    }

    // ---- the songs

    private class Tube(val answer: (Track) -> List<Track>) : MemoryService("ytm") {
        var asked = 0
        override suspend fun search(ctx: Env, track: Track): List<Track> { asked++; return answer(track) }
    }

    private fun t(i: Int, id: String = "a-$i") = Track(id = id, title = NAMES[i], artists = listOf("Band"), album = "Album", durationMs = 200_000)

    @Test fun theSongsOfAnotherServiceAreFoundOnYouTube() = runBlocking {
        val env = ContractEnv(); val a = MemoryService("ma")
        val tube = Tube { s -> if (s.id == "a-2") emptyList() else listOf(s.copy(id = video(s.id.removePrefix("a-").toInt()))) }
        Providers.testDoubles = listOf(a, tube)
        env.store.putMatches(mapOf(FileStore.cacheKey("ma", "a-0", "ytm") to "chosenByMe1"))
        a.lists["pa"] = (0..3).map { t(it) }.toMutableList()
        val zip = zip(database().readBytes()); val out = ByteArrayOutputStream()
        val o = NewPipeBackup.export(env, a, listOf(Playlist("pa", "Mine", 4)), { ByteArrayInputStream(zip) }, out, tube)
        assertEquals(listOf(NewPipeBackup.Added("Mine", 3)), o.added)
        assertEquals(mapOf("Mine" to listOf("a-2")), o.left.mapValues { l -> l.value.map { it.id } })
        assertEquals(3, tube.asked)
        assertEquals(video(1), env.store.cachedMatch("ma", "a-1", "youtube"))
        // The second time nothing found is asked again.
        NewPipeBackup.export(env, a, listOf(Playlist("pa", "Mine", 4)), { ByteArrayInputStream(zip) }, ByteArrayOutputStream(), tube)
        assertEquals(4, tube.asked)
        assertEquals("the playlist is only read", 4, a.lists["pa"]!!.size)
    }

    @Test fun aUsedUpQuotaEndsTheSearchNotTheExport() = runBlocking {
        val env = ContractEnv(); val a = MemoryService("ma"); var n = 0
        val tube = Tube { s -> if (++n == 2) throw ProviderException("quota used up", NoRetry()) else listOf(s.copy(id = video(n))) }
        Providers.testDoubles = listOf(a, tube)
        val r = NewPipeBackup.resolve(env, a, (0..5).map { t(it) }, tube)
        assertEquals(listOf(video(1)), r.songs.map { it.id })
        assertEquals(5, r.left.size); assertEquals("quota used up", r.stopped); assertEquals(2, tube.asked)
    }

    @Test fun aYouTubePlaylistNeedsNoSearchAndNoYouTubeAccountLeavesTheRestOut() = runBlocking {
        val env = ContractEnv(); val tube = Tube { fail("asked"); emptyList() }; val a = MemoryService("ma")
        assertEquals(listOf("abcdefghij1"), NewPipeBackup.resolve(env, tube, listOf(t(0, "abcdefghij1"), t(1, "upload:9")), tube).songs.map { it.id })
        val r = NewPipeBackup.resolve(env, a, listOf(t(0)), null)
        assertEquals(0, r.songs.size); assertEquals(1, r.left.size)
        val out = ByteArrayOutputStream(); a.lists["pa"] = mutableListOf(t(0)); Providers.testDoubles = listOf(a)
        val zip = zip(database().readBytes())
        assertTrue(NewPipeBackup.export(env, a, listOf(Playlist("pa", "Mine", 1)), { ByteArrayInputStream(zip) }, out).added.isEmpty())
        assertEquals("no song, no file", 0, out.size())
    }

    private companion object { val NAMES = listOf("Kitchen demo", "Basement loop", "Yesterday's rain", "Long way north", "Paper boats", "Second moon") }
}
