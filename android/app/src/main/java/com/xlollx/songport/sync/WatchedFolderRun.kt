package com.xlollx.songport.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xlollx.songport.Notifications
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The files right in a folder of the system's picker, only read, as [FolderWatch] looks at them. */
class WatchedSaf(private val ctx: Context, private val tree: Uri) : FolderWatch.Source {
    /** The documents of the last listing: only these are opened. */
    @Volatile private var ids: Map<String, String> = emptyMap()

    override fun files(): List<FolderWatch.Entry> {
        val out = LinkedHashMap<String, Pair<String, FolderWatch.Entry>>()
        val d = DocumentsContract.Document.COLUMN_DOCUMENT_ID
        val rows = ctx.contentResolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
            arrayOf(d, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null,
        ) ?: throw java.io.IOException("the folder cannot be read")
        rows.use { c ->
            // A cloud folder that is still being fetched gives what it has so far: not a list to say "gone" from.
            if (c.extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true) throw java.io.IOException("the folder is still being read")
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                out.putIfAbsent(name, c.getString(0) to FolderWatch.Entry(name, if (c.isNull(3)) -1 else c.getLong(3), if (c.isNull(4)) -1 else c.getLong(4)))
            }
        }
        ids = out.mapValues { it.value.first }
        return out.values.map { it.second }
    }

    override fun open(name: String): java.io.InputStream {
        val id = ids[name] ?: throw java.io.FileNotFoundException(name)
        return ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id)) ?: throw java.io.IOException("$name cannot be opened")
    }
}

/** The File playlists' watched folder (#267) on the phone: looked at before the scheduled syncs, and while its page is open. */
object WatchedFolderRun {
    /** In place of the chosen folder's files (UI tests: the system's picker gives a test no permission to keep). */
    @Volatile internal var testSource: FolderWatch.Source? = null

    private const val MAX_WAIT_MS = 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun on(ctx: Context): Boolean = Store.get(ctx).data.settings.watchedFolder.isNotBlank()

    /**
     * One look, and a second one when a file changed a moment ago; what waits for an answer is notified. Null when none is
     * chosen, or when the folder (a cloud's, a network's) takes too long: the look goes on by itself and nothing waits for it.
     */
    suspend fun look(ctx: Context): FolderWatch.Result? {
        val app = ctx.applicationContext
        if (!on(app)) return null
        val job = scope.async {
            try {
                val first = once(app)
                if (first.waiting == 0) first else {
                    delay(FolderWatch.QUIET_MS + 200)
                    once(app).let { FolderWatch.Result(first.added + it.added, first.updated + it.updated, it.waiting, it.notice) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                Diagnostics.log(app, "folder", "watched folder: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        }
        return withTimeoutOrNull(MAX_WAIT_MS) { job.await() }
    }

    private fun once(app: Context): FolderWatch.Result = FolderWatch.look(app.env, app.env.watchedSource()).also { r -> r.notice?.let { Notifications.watchedFolder(app, it) } }
}
