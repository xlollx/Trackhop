package com.xlollx.songport.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xlollx.songport.providers.CloneHeroProvider

/** The song.ini files below a folder of the system's picker, as [CloneHeroProvider] reads them. */
class CloneHeroSaf(private val ctx: Context, private val tree: Uri) : CloneHeroProvider.Source {
    override fun songs(): List<CloneHeroProvider.Entry> {
        val out = ArrayList<CloneHeroProvider.Entry>()
        walk(DocumentsContract.getTreeDocumentId(tree), "", out)
        return out
    }

    private fun walk(dirId: String, path: String, out: MutableList<CloneHeroProvider.Entry>) {
        val kids = ArrayList<Triple<String, String, String>>()
        ctx.contentResolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId),
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null,
        )?.use { c -> while (c.moveToNext()) kids += Triple(c.getString(0), c.getString(1), c.getString(2)) }
        for ((id, name, mime) in kids.sortedBy { it.second }) {
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, if (path.isEmpty()) name else "$path/$name", out)
            else if (name.equals("song.ini", true)) {
                val text = runCatching { ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                if (text != null) out += CloneHeroProvider.Entry(path, text)
            }
        }
    }
}
