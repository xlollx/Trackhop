package com.xlollx.songport.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xlollx.songport.providers.SongsFolderProvider

/** The files that describe a game's songs below a folder of the system's picker, as [game] reads them. */
class SongsFolderSaf(private val ctx: Context, private val tree: Uri, private val game: SongsFolderProvider) : SongsFolderProvider.Source {
    override fun songs(): List<SongsFolderProvider.Entry> {
        val out = ArrayList<SongsFolderProvider.Entry>()
        walk(DocumentsContract.getTreeDocumentId(tree), "", out)
        return out
    }

    private fun walk(dirId: String, path: String, out: MutableList<SongsFolderProvider.Entry>) {
        val kids = ArrayList<Triple<String, String, String>>()
        ctx.contentResolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId),
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null,
        )?.use { c -> while (c.moveToNext()) kids += Triple(c.getString(0), c.getString(1), c.getString(2)) }
        val (dirs, files) = kids.sortedBy { it.second }.partition { it.third == DocumentsContract.Document.MIME_TYPE_DIR }
        for ((id, name, _) in files) if (game.wanted(name)) {
            val text = runCatching { ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use(SongsFolderProvider::start) }.getOrNull()
            if (text != null) out += SongsFolderProvider.Entry(path, name, text)
        }
        val inside = if (path.isEmpty()) game.inside(dirs.map { it.second }).toSet() else null
        for ((id, name, _) in dirs) if (inside == null || name in inside) walk(id, if (path.isEmpty()) name else "$path/$name", out)
    }
}
