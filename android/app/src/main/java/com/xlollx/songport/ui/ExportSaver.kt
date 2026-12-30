package com.xlollx.songport.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.withResumed
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.Wanted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An export built whole, and how many songs it has: what the picker's answer writes. */
internal class ReadyExport(val export: Wanted.Export, val songs: Int)

/**
 * The exports built and waiting for their picker's answer, by screen and format. Kept out of the
 * screen: Android may make the activity anew while the picker is open (a rotation), and the answer
 * then reaches the new one. Lost with the process: the answer then writes what is known without asking.
 */
internal object ReadyExports {
    private val ready = java.util.concurrent.ConcurrentHashMap<String, ReadyExport>()
    fun put(key: String, r: ReadyExport) { ready[key] = r }
    fun take(key: String): ReadyExport? = ready.remove(key)
    fun has(key: String): Boolean = ready.containsKey(key)
}

/** Starts a save ([start]) and says which format is being built meanwhile ([working]). */
internal class ExportSaver(val working: Wanted.Format?, val start: (Wanted.Format, String) -> Unit)

/**
 * "Export" of a list ([wants]) into a file the person picks (4/12, 0-byte Lidarr lists): the text is
 * built whole FIRST (Lidarr's artists are looked up on MusicBrainz for up to a minute), and only then
 * does the system's picker open, whose answer writes it at once. The picker makes the file, so a file
 * made before its text stayed empty for that minute: shared or opened meanwhile, or left behind when
 * the page was. The build runs in the screen's scope: leaving the screen stops it before any file
 * exists (the next export starts again, with the names found so far remembered); switching apps meanwhile
 * opens the picker on the way back. A failed build says why and opens no picker.
 */
@Composable
internal fun rememberExportSaver(key: String, snackbar: SnackbarHostState, wants: () -> List<Wanted.Want>): ExportSaver {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var working by remember { mutableStateOf<Wanted.Format?>(null) }
    val launchers = Wanted.Format.entries.associateWith { f ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.mime)) { uri ->
            val ready = ReadyExports.take("$key:${f.name}")
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                try {
                    // Written whole even if the page is left now: it takes no time, the text is ready.
                    val r = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        val r = ready ?: wants().let { ReadyExport(f.exportKnown(ctx.env, it), it.size) }
                        com.xlollx.songport.data.DocumentWrite.text(ctx, uri, r.export.text)
                        r
                    }
                    snackbar.showSnackbar(ctx.getString(R.string.tools_export_done, r.songs) +
                        if (r.export.leftOut > 0) " " + ctx.getString(R.string.tools_wanted_lidarr_left_out, r.export.leftOut) else "")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx))
                }
            }
        }
    }
    return ExportSaver(working) { f, fileName ->
        if (working == null) {
            val w = wants()
            working = f
            scope.launch {
                try {
                    val out = withContext(Dispatchers.IO) { f.export(ctx.env, w) }
                    ReadyExports.put("$key:${f.name}", ReadyExport(out, w.size))
                    lifecycle.withResumed { launchers.getValue(f).launch(fileName) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                    snackbar.showSnackbar(e.userMessage(ctx))
                } finally { working = null }
            }
        }
    }
}
