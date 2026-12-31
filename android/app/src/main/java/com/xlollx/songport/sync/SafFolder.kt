package com.xlollx.songport.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.xlollx.songport.shared.CloudDocument
import com.xlollx.songport.shared.CloudDocuments
import com.xlollx.songport.shared.DirFolder
import com.xlollx.songport.shared.GroupFolder
import com.xlollx.songport.shared.PathDocument
import com.xlollx.songport.shared.SharedFolders

/**
 * A shared playlist's folder picked with the system's folder picker (the "File" tools' and the
 * backup folder's way): Google Drive, Nextcloud, Dropbox, or a Syncthing folder on the phone.
 * A file is replaced whole where the folder's app allows it (written beside, then renamed over);
 * elsewhere it is written in place, and the other members skip a copy they catch half written.
 */
class SafFolder(ctx: Context, private val tree: Uri) : GroupFolder {
    private val resolver = ctx.contentResolver
    private val dirId = DocumentsContract.getTreeDocumentId(tree)
    private val dirUri = DocumentsContract.buildDocumentUriUsingTree(tree, dirId)

    private class Entry(val name: String, val uri: Uri, val size: Long, val flags: Int)

    private fun children(): List<Entry> {
        val out = ArrayList<Entry>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_FLAGS, Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(4) == Document.MIME_TYPE_DIR) continue
                val name = c.getString(1) ?: continue
                out += Entry(name, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), if (c.isNull(2)) -1 else c.getLong(2), c.getInt(3))
            }
        } ?: throw java.io.IOException("folder not readable")
        return out
    }

    override fun list(): List<String> = children().map { it.name }

    override fun read(name: String, max: Int): ByteArray? {
        val e = children().firstOrNull { it.name == name } ?: return null
        if (e.size > max) return null
        return runCatching {
            resolver.openInputStream(e.uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) return@use null
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    override fun write(name: String, bytes: ByteArray) {
        val all = children()
        val tmpName = ".$name.tmp"
        all.filter { it.name == tmpName }.forEach { runCatching { DocumentsContract.deleteDocument(resolver, it.uri) } }
        val old = all.firstOrNull { it.name == name }
        // Beside, then over: readers never meet a half-written file.
        val tmp = runCatching { DocumentsContract.createDocument(resolver, dirUri, MIME, tmpName) }.getOrNull()
        if (tmp != null) {
            val written = runCatching { put(tmp, bytes) }.isSuccess
            val flags = children().firstOrNull { it.name == tmpName }?.flags ?: 0
            val renamable = written && (flags and Document.FLAG_SUPPORTS_RENAME) != 0
            if (renamable && (old == null || runCatching { DocumentsContract.deleteDocument(resolver, old.uri) }.getOrDefault(false))) {
                val renamed = runCatching { DocumentsContract.renameDocument(resolver, tmp, name) }.isSuccess &&
                    children().any { it.name == name }
                if (renamed) return
            }
            runCatching { DocumentsContract.deleteDocument(resolver, tmp) }
        }
        // In place: the folder's app cannot rename (or the rename went wrong).
        val target = children().firstOrNull { it.name == name }?.uri
            ?: DocumentsContract.createDocument(resolver, dirUri, MIME, name)
            ?: throw java.io.IOException("cannot create $name")
        put(target, bytes)
    }

    private fun put(doc: Uri, bytes: ByteArray) {
        resolver.openOutputStream(doc, "wt")?.use { it.write(bytes) } ?: throw java.io.IOException("cannot write")
    }

    companion object {
        private const val MIME = "application/json"

        /** Shared playlists open their folders through this: a picked folder by its address, a path as a plain folder. */
        fun install(ctx: Context) {
            val app = ctx.applicationContext
            CloudDocuments.opener = { ref -> if (ref.startsWith("content://")) SafDocument(app, Uri.parse(ref)) else PathDocument(java.io.File(ref)) }
            SharedFolders.opener = { ref -> if (ref.startsWith("content://")) SafFolder(app, Uri.parse(ref)) else DirFolder(java.io.File(ref)) }
        }

        /** The folder's name as the picker shows it, for the group's screen. */
        fun displayName(ctx: Context, tree: Uri): String = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            ctx.contentResolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull().orEmpty()
    }
}

/**
 * The user's own file in their cloud, made with the system's "save as" screen: one document, which more
 * apps offer than a whole folder. Written over in place, so that it stays the same file with the same link.
 */
class SafDocument(ctx: Context, private val uri: Uri) : CloudDocument {
    private val resolver = ctx.contentResolver

    override fun read(max: Int): ByteArray? = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > max) return@use null
            }
            out.toByteArray()
        }
    }.getOrNull()

    override fun empty(): Boolean = try {
        resolver.openInputStream(uri)?.use { it.read() < 0 } ?: true
    } catch (e: Exception) {
        // Just made, some apps cannot open it yet: its size says it, where they give one.
        runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }
        }.getOrNull().let { it == null || it == 0L }
    }

    override fun write(bytes: ByteArray) {
        // "wt": cut to the new length. An app that knows only "w" gets that, and what is left over of a longer text is no part of ours.
        try {
            (resolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("cannot write")).use { it.write(bytes) }
        } catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is UnsupportedOperationException && e !is java.io.FileNotFoundException) throw java.io.IOException(e.message, e)
            try {
                (resolver.openOutputStream(uri, "w") ?: throw java.io.IOException("cannot write")).use { it.write(bytes) }
            } catch (e: Exception) {
                // A permission taken back or a file deleted comes as a SecurityException.
                throw java.io.IOException(e.message, e)
            }
        }
    }

    companion object {
        /** Keeps the right to write the file after the app and the phone restart; false: its app does not give it. */
        fun keep(ctx: Context, uri: Uri): Boolean = runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.isSuccess

        /** The file's name as its app shows it. */
        fun name(ctx: Context, uri: Uri): String = runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull().orEmpty()
    }
}
