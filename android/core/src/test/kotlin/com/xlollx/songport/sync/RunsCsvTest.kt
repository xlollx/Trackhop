package com.xlollx.songport.sync

import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RunsCsvTest {
    private val job = SyncJob(id = "j", name = "=Road, trip", source = PlaylistRef("one", "p", "Mix \"A\""), target = PlaylistRef("two", "q", "Copy"))
    private fun rows(vararg r: SyncReport): List<List<String>> {
        val sb = StringBuilder()
        RunsCsv.write(sb, RunsCsv.rows(StoreData(reports = r.toList())), listOf(job)) { it.replace("SECRET", "…") }
        return CsvCodec.parseRows(sb.toString())
    }

    @Test fun oneLineARunWithWhatIsKnown() {
        val out = rows(
            SyncReport("1", "j", job.name, 1_800_000_000_000, 61_500, sourceCount = 40, added = 3, removed = 1, unmatched = listOf("x", "y")),
            SyncReport("2", "gone", "Old one", 1_800_000_000_000, 0, error = "refused:\nkey SECRET"),
            SyncReport("3", "j", job.name, 1_800_000_000_000, 0, partial = true),
        )
        assertEquals(RunsCsv.HEADER, out[0])
        assertEquals(3, out.size)
        assertEquals(listOf("2027-01-15T08:00:00Z", "2027-01-15T08:01:01Z", "61", "'=Road, trip", "one", "Mix \"A\"", "two", "Copy", "ok", "3", "1", "2", "0", "40", "1", ""), out[1])
        // Its sync is deleted: no playlists to name; it read nothing: no zero for it.
        assertEquals(listOf("Old one", "", "", "", "", "failed", "0", "0", "0", "0", "", "1", "refused: key …"), out[2].drop(3))
        assertFalse(out.flatten().any { "SECRET" in it })
    }
}
