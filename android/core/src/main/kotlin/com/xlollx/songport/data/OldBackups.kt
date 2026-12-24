package com.xlollx.songport.data

import com.xlollx.songport.sync.CsvCodec
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * "Keep the copies for N days" ([Settings.backupKeepDays]): which files of the folder the backups are
 * copied to can go. Only what Trackhop itself writes there, by its name and by what is inside: a
 * playlist's dated version ("Service - Playlist (2026-11-11 19.41).csv") and the set-up of a day
 * ("trackhop-2026-11-11.trackhop"). The newest version of each playlist and the newest set-up stay
 * whatever their age: a playlist that never changes is written once, and that copy is its backup.
 */
object OldBackups {
    private val VERSION = Regex("""(.+ - .+) \((\d{4}-\d{2}-\d{2} \d{2}\.\d{2})\)(?: \((\d+)\))?\.csv""")
    private val SET_UP = Regex("""trackhop-(\d{4}-\d{2}-\d{2})\.${ConfigBackup.EXTENSION}""")

    /** A file whose name is one Trackhop gives: [of] what (a playlist's versions, the set-ups), written [at]; [nth] of the same minute. */
    private class Named(val file: File, val of: String, val at: Long, val nth: Int)

    private fun date(pattern: String, s: String): Long? =
        runCatching { SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }.parse(s)?.time }.getOrNull()

    private fun named(f: File): Named? {
        VERSION.matchEntire(f.name)?.let { m -> return Named(f, "csv:" + m.groupValues[1], date("yyyy-MM-dd HH.mm", m.groupValues[2]) ?: return null, m.groupValues[3].toIntOrNull() ?: 1) }
        SET_UP.matchEntire(f.name)?.let { m -> return Named(f, "set-up", date("yyyy-MM-dd", m.groupValues[1]) ?: return null, 1) }
        return null
    }

    /**
     * Deletes from [dir] the copies older than [days] at [now], and answers how many. [stillHere]: the names Trackhop
     * still has in its own data, which the next backup would only copy again. 0 days: nothing is ever deleted.
     */
    fun delete(dir: File, days: Int, stillHere: Set<String>, now: Long = System.currentTimeMillis()): Int {
        if (days <= 0) return 0
        val before = now - days * 24L * 3_600_000
        // Links are left alone: what they lead to is not in this folder.
        val files = dir.listFiles { f -> f.isFile && !java.nio.file.Files.isSymbolicLink(f.toPath()) }.orEmpty().mapNotNull { named(it) }
        return files.groupBy { it.of }.values.sumOf { versions ->
            // The newest that is Trackhop's inside too: a stranger with a later date in its name is not the copy to keep.
            val newestFirst = versions.sortedWith(compareByDescending<Named> { it.at }.thenByDescending { it.nth })
            val kept = newestFirst.firstOrNull { ours(it.file) } ?: return@sumOf 0
            newestFirst.count { v -> v !== kept && v.at < before && v.file.name !in stillHere && ours(v.file) && v.file.delete() }
        }
    }

    /** What is inside is Trackhop's: its columns and as many cells in every row, or a set-up it can read. */
    private fun ours(f: File): Boolean = runCatching {
        val text = f.readText()
        if (f.extension == ConfigBackup.EXTENSION) { ConfigBackup.read(text); return true }
        if (!text.startsWith(CsvCodec.HEADER.joinToString(",")) || !text.endsWith("\r\n")) return false
        val rows = CsvCodec.parseRows(text).filter { r -> r.any { it.isNotEmpty() } }
        rows.all { it.size == rows.first().size }
    }.getOrDefault(false)
}
