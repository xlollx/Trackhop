package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import com.xlollx.songport.R
import com.xlollx.songport.data.DocumentWrite
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.SharedNames
import com.xlollx.songport.sync.SavedMatches
import com.xlollx.songport.sync.SavedMatchesCsv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tools › Saved matches › Export as CSV: the rows now listed (filters and search included), written
 * row by row into the file the person chose, off the main thread, with its progress, and cancellable.
 * It lives in the process, not in the screen: a rotation does not stop it, and its answer waits in
 * [message] for the screen to say.
 */
internal object SavedMatchesExport {
    data class Progress(val done: Int, val total: Int)

    val progress = MutableStateFlow<Progress?>(null)
    /** What to tell the person once it ends (done, cancelled, failed); the screen clears it after saying. */
    val message = MutableStateFlow<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: Job? = null

    /** The suggested file name: "saved-matches-chosen-to-tidal.csv". */
    fun fileName(kind: SavedMatches.Kind?, to: String?): String =
        listOfNotNull("saved-matches", kind?.let { SavedMatchesCsv.kindName(it).replace('_', '-') }, to?.let { "to-" + it.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }).joinToString("-") + ".csv"

    fun start(ctx: Context, uri: Uri, entries: List<SavedMatches.Entry>, names: Map<String, Track>) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        progress.value = Progress(0, entries.size)
        job = scope.launch {
            val me = coroutineContext[Job]!!
            try {
                val shared = SharedNames.resolver(app.env, app.getString(R.string.nway_title))
                val memo = HashMap<String, String>()
                val service = { fam: String, key: String? -> shared(fam, key) ?: memo.getOrPut(fam.substringBefore('#')) { providerOf(fam, ctx = app)?.displayName ?: fam.substringBefore('#') } }
                var rows = 0
                DocumentWrite.to(app, uri) { stream ->
                    val w = stream.bufferedWriter(Charsets.UTF_8)
                    rows = SavedMatchesCsv.write(w, entries, names, service, cancelled = { !me.isActive }, progress = { progress.value = Progress(it, entries.size) })
                    w.flush()
                }
                message.value = app.getString(R.string.saved_matches_export_done, java.text.NumberFormat.getIntegerInstance().format(rows))
            } catch (e: Exception) {
                // A cancelled write is thrown wrapped by DocumentWrite (the half file is taken away there).
                message.value = if (!me.isActive || e is CancellationException || e.cause is CancellationException) app.getString(R.string.saved_matches_export_cancelled) else e.userMessage(app)
            } finally {
                progress.value = null
            }
        }
    }

    fun cancel() { job?.cancel() }
}
