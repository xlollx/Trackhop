package com.xlollx.songport.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** The log is made to be shared: a backup folder's address may hold the cloud account's name and the path. */
class BackupFolderLogTest {
    @Test fun onlyTheAppThatOffersTheFolderIsSaid() {
        assertEquals("content://org.nextcloud.documents/…", BackupExport.withoutPaths("content://org.nextcloud.documents/tree/marta%40example.org%2F42"))
        assertEquals("content://com.android.externalstorage.documents/…", BackupExport.withoutPaths("content://10@com.android.externalstorage.documents/tree/primary%3AMusic"))
        assertEquals(
            "Permission Denial: reading content://org.nextcloud.documents/… from pid=1",
            BackupExport.withoutPaths("Permission Denial: reading content://org.nextcloud.documents/tree/marta%2F42/document/7 from pid=1"),
        )
        assertEquals("no space left on device", BackupExport.withoutPaths("no space left on device"))
    }

    @Test fun noLogLineHoldsTheFolderItself() {
        val lines = File("src/main/java/com/xlollx/songport/sync/BackupExport.kt").readLines().filter { "Diagnostics.log" in it }
        lines.forEach { assertFalse(it, "\$folder\"" in it || "\${e.message}" in it) }
    }
}
