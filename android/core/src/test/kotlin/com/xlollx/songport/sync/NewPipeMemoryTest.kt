package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.OutputStream
import java.sql.DriverManager
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What the test below runs in a program of its own: a playlist added to the backup in the file given. */
object NewPipeInASmallHeap {
    @JvmStatic fun main(args: Array<String>) {
        val file = File(args[0])
        // What the server holds besides, in megabytes.
        val held = ByteArray(args[1].toInt() * 1024 * 1024) { 1 }
        val songs = (1..200).map { NewPipeBackup.Song("new%08d".format(it), "Song $it", "Band", 200_000) }
        println(try {
            val has = NewPipeBackup.playlists { file.inputStream() }.size
            val out = File(file.path + ".out")
            val added = out.outputStream().buffered().use { NewPipeBackup.add({ file.inputStream() }, listOf(NewPipeBackup.Entry("Road trip", songs)), it) }
            "had $has, added ${added.size}"
        } catch (e: NewPipeBackup.Refused) { "refused ${e.reason}" })
        check(held[0].toInt() == 1)
    }
}

/**
 * The Docker image ends its JVM at the first lack of memory (ExitOnOutOfMemoryError), with every sync
 * under way: a backup too large for the memory there is must be refused before, never found out so.
 */
class NewPipeMemoryTest {
    @get:Rule val folder = TemporaryFolder()

    /** What Java picks by itself in a small container, and in one of two processors and 2 GB. */
    private val COLLECTORS = listOf("-XX:+UseSerialGC", "-XX:+UseG1GC")

    /** What the program says, or how it ended; with the server image's own option and [heap] megabytes. */
    private fun run(backup: File, heap: Int, held: Int = 0): String = COLLECTORS.map { run(it, backup, heap, held) }.distinct().joinToString(" / ")

    private fun run(collector: String, backup: File, heap: Int, held: Int): String {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val out = File(folder.root, "said.txt")
        val p = ProcessBuilder(java, "-Xmx${heap}m", collector, "-XX:+ExitOnOutOfMemoryError", "-cp", System.getProperty("java.class.path"), "com.xlollx.songport.sync.NewPipeInASmallHeap", backup.path, "$held")
            .redirectErrorStream(true).redirectOutput(out).also { it.environment() -= setOf("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS") }.start()
        assertTrue(p.waitFor(120, TimeUnit.SECONDS))
        return if (p.exitValue() == 0) out.readLines().last() else "ended with ${p.exitValue()}: ${out.readText().take(300)}"
    }

    private fun zip(name: String, db: (OutputStream) -> Unit): File = File(folder.root, name).also { f ->
        ZipOutputStream(f.outputStream().buffered()).use { z -> z.putNextEntry(ZipEntry("newpipe.db")); db(z); z.closeEntry() }
    }

    /** A database with [streams] videos as NewPipe keeps them (about 450 bytes each), all in one playlist and all watched. */
    private fun database(streams: Int): File = File(folder.root, "np-$streams.db").also { f ->
        val schema = javaClass.getResource("/newpipe/9.sql")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("--") }
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c ->
            c.createStatement().use { st -> schema.forEach { st.execute(it) }; st.execute("PRAGMA user_version=9") }
            c.autoCommit = false
            c.createStatement().use { st ->
                val n = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<$streams)"
                st.execute("$n INSERT INTO streams (service_id,url,title,stream_type,duration,uploader,uploader_url,thumbnail_url,view_count) SELECT 0,printf('https://www.youtube.com/watch?v=vid%08d',i),printf('A video with a title of some length, number %d',i),'VIDEO_STREAM',200,'An uploader','https://www.youtube.com/channel/UCxxxxxxxxxxxxxxxxxxxxxx',printf('https://i.ytimg.com/vi/vid%08d/hqdefault.jpg?sqp=xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx',i),i FROM n")
                st.execute("INSERT INTO playlists (name,is_thumbnail_permanent,thumbnail_stream_id,display_index) VALUES ('All',0,1,0)")
                st.execute("$n INSERT INTO playlist_stream_join SELECT 1,i,i-1 FROM n")
                st.execute("$n INSERT INTO stream_history SELECT i,1700000000000+i,1 FROM n")
            }
            c.commit()
        }
    }

    @Test fun aSmallZipThatOpensToHundredsOfMegabytesIsRefused() {
        val real = database(40).readBytes()
        for (counted in listOf(false, true)) {
            val pages = 250L * 1024 * 1024 / 4096
            val head = real.copyOf()
            if (counted) for (i in 0..3) head[28 + i] = (pages shr (24 - 8 * i)).toByte()
            val bomb = zip("bomb-$counted.zip") { o -> o.write(head); val empty = ByteArray(4096); repeat((pages - head.size / 4096).toInt()) { o.write(empty) } }
            assertTrue("${bomb.length()}", bomb.length() < 2_000_000)
            val said = run(bomb, 256)
            assertTrue("counted=$counted: $said", said == "refused newpipe_error_large")
        }
    }

    /** Two pages, and sixteen thousand cells that are all the same 33,000 bytes of the first: half a gigabyte once read. */
    @Test fun aTinyFileThatReadsAsAHugeOneIsRefused() {
        fun number(n: Int) = generateSequence(n) { it ushr 7 }.takeWhile { it > 0 }.toList().reversed().let { l -> ByteArray(l.size) { i -> (l[i] and 0x7F or if (i < l.size - 1) 0x80 else 0).toByte() } }
        fun ByteArray.put(i: Int, bytes: Int, v: Int) { for (k in 0 until bytes) this[i + k] = (v shr (8 * (bytes - 1 - k))).toByte() }
        val sql = "CREATE TABLE x(a TEXT, ${"b".repeat(32_000)} TEXT)"
        val types = number(13 + 2 * 5) + number(13 + 2) + number(13 + 2) + number(1) + number(13 + 2 * sql.length)
        val payload = number(types.size + 1) + types + "tablexx".toByteArray() + 2.toByte() + sql.toByteArray()
        val cell = number(payload.size) + number(1) + payload
        val page = ByteArray(65536); val at = page.size - cell.size; val count = 16_000
        "SQLite format 3\u0000".toByteArray().copyInto(page)
        page.put(16, 2, 1); page[18] = 1; page[19] = 1
        for ((i, v) in listOf(24 to 1, 28 to 2, 44 to 4, 56 to 1, 60 to 9, 92 to 1)) page.put(i, 4, v)
        page[100] = 13; page.put(103, 2, count); page.put(105, 2, at)
        for (i in 0 until count) page.put(108 + 2 * i, 2, at)
        cell.copyInto(page, at)
        val f = zip("same.zip") { it.write(page); it.write(ByteArray(65536)) }
        assertTrue("${f.length()}", f.length() < 1000)
        assertEquals("refused newpipe_error_damaged", run(f, 256))
    }

    /** Twenty thousand videos, years of use, go in on a server of 1 GB (a heap of 256 MB) that already holds 60 MB. */
    @Test fun aLargeBackupGoesInWhereThereIsRoomAndIsRefusedWhereThereIsNot() {
        val twenty = database(20_000).let { d -> zip("20000.zip") { it.write(d.readBytes()) } }
        assertEquals("had 1, added 1", run(twenty, 256, held = 60))
        val many = database(120_000).let { d -> zip("120000.zip") { it.write(d.readBytes()) } }
        for ((heap, held) in listOf(256 to 60, 128 to 40, 96 to 20, 64 to 10)) for (b in listOf(twenty, many)) {
            val said = run(b, heap, held)
            assertTrue("${b.name} in $heap MB: $said", said.split(" / ").all { it == "refused newpipe_error_large" || it == "had 1, added 1" })
        }
    }

    /** The database is small, what comes with it is not. */
    @Test fun whatElseIsInTheZipIsLimitedToo() {
        val real = database(40).readBytes()
        val f = File(folder.root, "others.zip")
        ZipOutputStream(f.outputStream().buffered()).use { z ->
            z.putNextEntry(ZipEntry("newpipe.db")); z.write(real); z.closeEntry()
            z.putNextEntry(ZipEntry("preferences.json")); val empty = ByteArray(1024 * 1024); repeat(300) { z.write(empty) }; z.closeEntry()
        }
        assertEquals("refused newpipe_error_large", run(f, 128))
    }
}
