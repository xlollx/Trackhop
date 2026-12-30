package com.xlollx.songport.sync

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The watched folder (#267) on the phone, through a folder of the system's picker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class WatchedFolderRunTest {
    /** A folder with one folder in it, as the system's own files app would show it. */
    class Folder : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = MatrixCursor(projection!!).apply {
            asked += uri.toString()
            if (loading) extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
            dir.listFiles()!!.sorted().forEach { f ->
                val row = mapOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID to "lists/${f.name}", DocumentsContract.Document.COLUMN_DISPLAY_NAME to f.name,
                    DocumentsContract.Document.COLUMN_MIME_TYPE to if (f.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream",
                    DocumentsContract.Document.COLUMN_SIZE to f.length(), DocumentsContract.Document.COLUMN_LAST_MODIFIED to f.lastModified(),
                )
                addRow(projection.map { row[it] })
            }
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            assertEquals("only ever read", "r", mode)
            return ParcelFileDescriptor.open(File(dir, DocumentsContract.getDocumentId(uri).substringAfterLast('/')), ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = throw AssertionError("written to")
        override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = throw AssertionError("written to")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = throw AssertionError("written to")
    }

    companion object {
        lateinit var dir: File
        var loading = false
        val asked = ArrayList<String>()
    }

    private val ctx: Application get() = RuntimeEnvironment.getApplication()
    private val tree = Uri.parse("content://test.lists.documents/tree/lists")
    private fun m3u(songs: Iterable<Int>) = "#EXTM3U\n" + songs.joinToString("") { "#EXTINF:200,Band $it - Song $it\nMusic/$it.mp3\n" }
    private fun songs(id: String) = runBlocking { LocalFilesProvider.tracks(ctx.env, id) }.map { it.title.removePrefix("Song ").toInt() }
    private fun put(name: String, songs: Iterable<Int>, date: Long) = File(dir, name).run { writeText(m3u(songs)); setLastModified(date) }
    private fun look() = runBlocking { WatchedFolderRun.look(ctx) }
    private fun choose() = ctx.env.store.updateSettings { it.copy(watchedFolder = tree.toString()) }

    @Before fun aFolder() {
        dir = File(ctx.cacheDir, "lists").apply { deleteRecursively(); mkdirs() }; loading = false; asked.clear()
        File(dir, "Inner").mkdirs(); File(dir, "Inner/Deep.m3u8").writeText(m3u(1..3))
        Robolectric.buildContentProvider(Folder::class.java).create("test.lists.documents")
    }

    @Test fun offUntilAFolderIsChosenAndOnlyWithItsPermission() {
        put("Road.m3u8", 1..3, 1_000_000_000_000)
        assertNull(look())
        choose()
        assertNull("no permission kept", ctx.env.watchedSource())
        look()
        assertEquals(emptyList<String>(), asked)
        assertTrue(FolderWatch.state(ctx.env).lost > 0)
    }

    @Test fun aFileIsTakenInFollowedAndAskedAbout() {
        ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        choose()
        put("Road.m3u8", 1..20, 1_000_000_000_000)
        assertEquals(listOf("Road"), look()!!.added)
        assertEquals("nothing of the folder inside", listOf("Road"), LocalFilesProvider.entries(ctx.env).map { it.id })
        put("Road.m3u8", 1..21, 1_000_000_100_000)
        assertEquals(listOf("Road"), look()!!.updated)
        assertEquals((1..21).toList(), songs("Road"))
        put("Road.m3u8", 101..120, 1_000_000_200_000)
        assertNotNull(look()!!.notice)
        assertEquals((1..21).toList(), songs("Road"))
        Thread.sleep(300)
        assertEquals(NotifTarget.WatchedFile("Road.m3u8").encode(), NotifyHistory.of(ctx.filesDir).entries.value.first().target)
        // A cloud folder still being fetched: not a folder its files are gone from.
        loading = true; dir.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        look()
        assertEquals(0L, FolderWatch.state(ctx.env).files.getValue("Road.m3u8").missing)
    }
}
