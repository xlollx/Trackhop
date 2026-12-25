package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.CsvCodec
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat

/** The backup folder kept to the last days: only Trackhop's own files go, and never the newest copy of a playlist. */
class OldBackupsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = SimpleDateFormat("yyyy-MM-dd HH.mm").parse("2026-12-20 10.00")!!.time
    private val songs = CsvCodec.encode(listOf(Track("1", "First, Song", listOf("One & Two"), album = "Al \"bum\"", durationMs = 1000), Track("2", "Second", listOf("Band"))))
    private val dir by lazy { tmp.newFolder("backups") }

    private fun put(name: String, text: String = songs) = File(dir, name).writeText(text)
    private fun left() = dir.list()!!.sorted()

    @Test fun oldVersionsGoAndTheNewestOfEachPlaylistStays() {
        put("Navidrome - Rock (2026-09-01 08.00).csv")
        put("Navidrome - Rock (2026-10-01 08.00).csv")
        put("Navidrome - Rock (2026-12-19 08.00).csv")
        // Never changed since: its only copies are old, the last of them is the backup.
        put("Navidrome - Jazz (2026-01-01 08.00).csv")
        put("Navidrome - Jazz (2026-01-01 08.00) (2).csv")
        val setUp = ConfigBackup.export(ContractEnv(), "test")
        put("trackhop-2026-10-01.trackhop", setUp)
        put("trackhop-2026-10-02.trackhop", setUp)
        assertEquals("off: nothing goes", 0, OldBackups.delete(dir, 0, emptySet(), now))
        assertEquals(4, OldBackups.delete(dir, 30, emptySet(), now))
        assertEquals(listOf("Navidrome - Jazz (2026-01-01 08.00) (2).csv", "Navidrome - Rock (2026-12-19 08.00).csv", "trackhop-2026-10-02.trackhop"), left())
    }

    @Test fun nothingButItsOwnFilesIsEverDeleted() {
        val others = mapOf(
            // No date in the name, a playlist file of the person's, another program's, a date that is none.
            "My songs.csv" to songs, "Navidrome - Rock.csv" to songs, "holiday (2020-01-01 10.00).csv" to songs,
            "photo - sea (2020-01-01 10.00).jpg" to "x", "Navidrome - Rock (2020-13-41 10.00).csv" to songs,
            // The name of a backup, something else inside.
            "Bank - Account (2020-01-01 10.00).csv" to "date,amount\r\n2020-01-01,10\r\n", "Bank - Account (2020-01-02 10.00).csv" to "date,amount\r\n",
            "trackhop-2020-01-01.trackhop" to "notes", "trackhop-2020-01-02.trackhop" to "{}",
            "Navidrome - Mine (2020-01-01 10.00).csv" to songs + "a note of mine\r\n",
        )
        others.forEach { (n, t) -> put(n, t) }
        put("Navidrome - Mine (2020-01-02 10.00).csv")
        File(dir, "Navidrome - Folder (2020-01-01 10.00).csv").mkdir()
        val before = left()
        assertEquals(0, OldBackups.delete(dir, 1, emptySet(), now))
        assertEquals(before, left())
    }

    @Test fun aStrangerWithALaterDateDoesNotCostTheOnlyCopy() {
        put("Navidrome - Rock (2026-01-01 08.00).csv")
        put("Navidrome - Rock (2026-02-01 08.00).csv", "half a fi")
        assertEquals(0, OldBackups.delete(dir, 30, emptySet(), now))
    }

    @Test fun whatTrackhopStillHasInItsOwnDataStays() {
        put("Navidrome - Rock (2026-09-01 08.00).csv")
        put("Navidrome - Rock (2026-10-01 08.00).csv")
        put("Navidrome - Rock (2026-12-01 08.00).csv")
        assertEquals(1, OldBackups.delete(dir, 30, setOf("Navidrome - Rock (2026-10-01 08.00).csv"), now))
        assertEquals(listOf("Navidrome - Rock (2026-10-01 08.00).csv", "Navidrome - Rock (2026-12-01 08.00).csv"), left())
    }
}
