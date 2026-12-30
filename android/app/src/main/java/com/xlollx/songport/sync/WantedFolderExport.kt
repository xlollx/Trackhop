package com.xlollx.songport.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.data.DocumentWrite
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * "Missing on my server", also saved to a folder the user picked with the system's picker (local,
 * Syncthing, Nextcloud, SMB…), rewritten after every sync ([WantedFolder] does the choosing of files,
 * [SafReplace] the writing). Never part of a sync's outcome: a folder that is gone or a write that
 * fails is one log line and a notice (once, until it works again), and the sync is as it was.
 */
object WantedFolderExport {
    private const val NOTICE_ID = 4292
    private val lock = Any()

    /** What is wrong with [folder] right now, as a text for the person, or null when it can be written. */
    fun problem(ctx: Context, folder: String): String? {
        if (folder.isBlank()) return null
        val tree = Uri.parse(folder)
        val allowed = ctx.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
        return if (allowed && BackupExport.folderReachable(ctx, tree)) null else ctx.getString(R.string.wanted_folder_lost)
    }

    /** Writes what the settings ask for; true when it all went well (or nothing is asked). Never throws. */
    fun run(ctx: Context): Boolean = synchronized(lock) {
        val app = ctx.applicationContext
        try {
            val data = Store.get(app).data
            val folder = data.settings.wantedFolder
            if (folder.isBlank()) return true
            val lost = problem(app, folder)
            if (lost != null) { trouble(app, "folder not reachable: $folder", lost); return false }
            val r = WantedFolder.sync(data, app.env, SafSink(app, Uri.parse(folder)), where = folder) ?: return true
            if (r.written.isNotEmpty() || r.removed.isNotEmpty()) Diagnostics.log(app, "wanted-folder", "wrote ${r.written.size} files, removed ${r.removed.size}")
            when {
                r.foreign.isNotEmpty() -> { trouble(app, "left alone: ${r.foreign.joinToString()}", app.getString(R.string.wanted_folder_foreign, r.foreign.joinToString(", "))); false }
                r.error != null -> { trouble(app, "write failed: ${r.error}", app.getString(R.string.wanted_folder_failed, r.error)); false }
                else -> { app.env.keyValues("wanted_folder_state")["told"] = ""; true }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            trouble(app, "failed: ${e.message}", app.getString(R.string.wanted_folder_failed, e.message ?: e.javaClass.simpleName))
            false
        }
    }

    /**
     * Follows the syncs to a personal server: when one is turned off, on again or deleted, the folder is written and
     * the list sent to the Trackhop server (each when chosen) without waiting for a run, which may never come. What it
     * was last done for is kept, so a change made while a send failed is taken up at the next start.
     */
    suspend fun follow(ctx: Context) {
        val app = ctx.applicationContext
        val kv = app.env.keyValues("wanted_folder_state")
        Store.get(app).state.map { Wanted.counted(it) }.distinctUntilChanged().collectLatest { counted ->
            if (kv["counted"] == counted) return@collectLatest
            // Several at once (a multi sync turned off) are one change.
            delay(1_500)
            val written = run(app)
            val sent = WantedToServer.afterSync(app.env, Store.get(app).data)
            if (written && sent !is WantedToServer.Result.Failed) kv["counted"] = counted
        }
    }

    /** One log line each time, and the notice once per kind of trouble until a run goes well again. */
    private fun trouble(ctx: Context, log: String, text: String) {
        Diagnostics.log(ctx, "wanted-folder", log)
        val kv = ctx.env.keyValues("wanted_folder_state")
        if (kv["told"] == text) return
        kv["told"] = text
        Notifications.notice(ctx, NOTICE_ID, ctx.getString(R.string.wanted_folder_title), text)
    }

    /** [tree] (a folder of the picker) as a place to write files whole; also the games folder's. */
    fun sink(ctx: Context, tree: Uri): WantedFolder.Sink = SafSink(ctx, tree)

    /** A folder of the picker as [WantedFolder] writes to it. */
    private class SafSink(private val ctx: Context, private val tree: Uri) : WantedFolder.Sink {
        private val resolver = ctx.contentResolver
        private val dirId = DocumentsContract.getTreeDocumentId(tree)
        private val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)
        private val ids = HashMap<String, String>()

        override fun names(): Set<String> {
            ids.clear()
            resolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null,
            )?.use { c -> while (c.moveToNext()) ids[c.getString(0)] = c.getString(1) }
            return ids.keys.toSet()
        }

        private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

        override fun write(name: String, mime: String, bytes: ByteArray) {
            val ops = object : SafReplace.Ops<Uri> {
                override fun create(name: String) = DocumentsContract.createDocument(resolver, dirUri, mime, name) ?: throw java.io.IOException("no file")
                override fun write(doc: Uri, bytes: ByteArray) = DocumentWrite.bytes(ctx, doc, bytes)
                override fun delete(doc: Uri) { DocumentsContract.deleteDocument(resolver, doc) }
                override fun rename(doc: Uri, name: String): Uri? = runCatching { DocumentsContract.renameDocument(resolver, doc, name) }.getOrNull()
            }
            SafReplace.put(ops, name, ids[name]?.let { uri(it) }, bytes)
        }

        override fun delete(name: String) {
            ids[name]?.let { DocumentsContract.deleteDocument(resolver, uri(it)) }
        }
    }
}
