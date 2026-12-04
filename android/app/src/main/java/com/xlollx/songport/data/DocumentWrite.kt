package com.xlollx.songport.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.xlollx.songport.R
import java.io.IOException
import java.io.OutputStream

/**
 * A file the person saves where the system's picker said (an export, a backup, a log): written
 * whole, or said as not saved. The picker has already made the empty file: when it cannot be opened,
 * or the write stops half way (no space left, the card removed, the cloud folder gone), what is
 * there is removed and the failure reaches the screen in plain words. Before, a file that could not
 * be opened was reported as exported, and half a playlist stayed behind looking like a whole one.
 */
object DocumentWrite {
    /** The write did not finish; [message] is for the person. */
    class NotSaved(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * Write and truncate: a file chosen in the picker may already exist (last week's backup), and
     * from Android 10 plain "w" does not promise to cut it, so a shorter new text left the old tail.
     */
    const val MODE = "wt"

    /**
     * [write] into what [open] gives; on any failure [discard] takes the half-written file away and
     * [NotSaved] is thrown with [message]. (Kept free of Android, for the unit tests.)
     */
    fun whole(open: () -> OutputStream?, discard: () -> Unit, message: String, write: (OutputStream) -> Unit) {
        try {
            val out = open() ?: throw IOException("no stream")
            out.use { write(it); it.flush() }
        } catch (e: Exception) {
            runCatching(discard)
            throw NotSaved(message, e)
        }
    }

    /**
     * The text [make] gives, saved whole by [whole]. When [make] fails or is stopped (cancelled), the
     * empty file the picker already made is taken away and its failure goes on to the screen. Never
     * a file of 0 bytes left behind looking like an export (Lidarr's list, whose artists are looked
     * up for up to a minute after the picker made the file).
     */
    suspend fun made(open: () -> OutputStream?, discard: () -> Unit, message: String, make: suspend () -> String) {
        val text = try {
            make()
        } catch (e: Throwable) {
            // Its own failure (no network…) is what the person is told; cancellation stays cancellation.
            runCatching(discard)
            throw e
        }
        whole(open, discard, message) { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** [made] into [uri], the file the system's picker made. */
    suspend fun made(ctx: Context, uri: Uri, make: suspend () -> String) = made(
        open = { ctx.contentResolver.openOutputStream(uri, MODE) },
        discard = { DocumentsContract.deleteDocument(ctx.contentResolver, uri) },
        message = ctx.getString(R.string.export_not_saved),
        make = make,
    )

    fun bytes(ctx: Context, uri: Uri, bytes: ByteArray) = to(ctx, uri) { it.write(bytes) }

    fun text(ctx: Context, uri: Uri, text: String) = bytes(ctx, uri, text.toByteArray(Charsets.UTF_8))

    fun to(ctx: Context, uri: Uri, write: (OutputStream) -> Unit) = whole(
        open = { ctx.contentResolver.openOutputStream(uri, MODE) },
        discard = { DocumentsContract.deleteDocument(ctx.contentResolver, uri) },
        message = ctx.getString(R.string.export_not_saved),
        write = write,
    )
}
