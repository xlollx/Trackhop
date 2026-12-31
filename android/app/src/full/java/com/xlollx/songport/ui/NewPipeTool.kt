package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.DocumentWrite
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.GrayjayBackup
import com.xlollx.songport.sync.NewPipeBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What the page holds while a rotation, another tab or a file picker passes: the songs may take minutes to find. */
internal class NewPipeKept(private val name: String) {
    var backup by mutableStateOf<Uri?>(null)
    var backupName by mutableStateOf("")
    /** How many playlists the backup has. */
    var has by mutableStateOf(0)
    var service by mutableStateOf<String?>(null)
    var ticked by mutableStateOf<Set<String>>(emptySet())
    var done by mutableStateOf<NewPipeBackup.Outcome?>(null)
    val progress = MutableStateFlow<Triple<String, Int, Int>?>(null)
    val run = AppRun<NewPipeBackup.Outcome>()

    /** The new file until it is saved where the person wants it: in the app's own cache, one at a time. */
    fun file(ctx: Context) = File(ctx.cacheDir, name)

    fun reset(ctx: Context) { file(ctx).delete(); done = null }

    companion object { val NEWPIPE = NewPipeKept("newpipe-new.zip"); val GRAYJAY = NewPipeKept("grayjay-new.zip") }
}

/**
 * File playlists › Playlists for NewPipe ([NewPipeBackup]): playlists of any service go into a copy of the
 * user's own NewPipe backup, saved as a new file. The backup chosen is opened for reading only.
 * "Playlists for Grayjay" ([GrayjayBackup]) is the same page without a backup: Grayjay adds what a file has.
 */
internal object NewPipeTool {
    const val here = true
    val title: Int get() = R.string.newpipe_title
    val row: Int get() = R.string.newpipe_row
    val grayjayTitle: Int get() = R.string.grayjay_title
    val grayjayRow: Int get() = R.string.grayjay_row
    /** In File: the apps whose backup its import takes ([com.xlollx.songport.sync.AppBackup]). */
    val backups: Int get() = R.string.newpipe_backups

    /** What is typed in a search of services names it ([NewPipeBackup.named]). */
    fun named(query: String) = NewPipeBackup.named(query) || GrayjayBackup.named(query)

    /** Its row in the choice of a service, for what [query] names: it says at once that no sync can use it. [onOpen]: true for Grayjay. */
    @Composable fun ChooserRow(query: String, onOpen: (Boolean) -> Unit) = Column {
        if (NewPipeBackup.named(query)) NotServiceRow("NewPipe", stringResource(R.string.newpipe_not_sync), Icons.Filled.Archive) { onOpen(false) }
        if (GrayjayBackup.named(query)) NotServiceRow("Grayjay", stringResource(R.string.newpipe_not_sync), Icons.Filled.Archive) { onOpen(true) }
    }

    /** On the page of the File playlists: the apps whose backup it reads, and the way to put playlists in NewPipe's and Grayjay's. [onOpen]: true for Grayjay. */
    @Composable fun OtherApps(onOpen: (Boolean) -> Unit) = PrefSection(stringResource(R.string.newpipe_other_apps), description = stringResource(backups)) {
        PrefRow(Icons.Filled.Archive, stringResource(title), stringResource(row), onClick = { onOpen(false) })
        PrefRow(Icons.Filled.Archive, stringResource(grayjayTitle), stringResource(grayjayRow), onClick = { onOpen(true) })
    }

    private fun reason(ctx: Context, e: Throwable): String = when ((e as? NewPipeBackup.Refused)?.reason) {
        "newpipe_error_not_backup" -> ctx.getString(R.string.newpipe_error_not_backup)
        "newpipe_error_damaged" -> ctx.getString(R.string.newpipe_error_damaged)
        "newpipe_error_large" -> ctx.getString(R.string.newpipe_error_large)
        "newpipe_error_version" -> ctx.getString(R.string.newpipe_error_version)
        else -> (e as? Exception ?: Exception(e)).userMessage(ctx)
    }

    private fun open(ctx: Context, uri: Uri) = ctx.contentResolver.openInputStream(uri) ?: throw IOException("no stream")

    @Composable fun Page(connected: List<MusicProvider>, snackbar: SnackbarHostState, grayjay: Boolean = false) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val k = if (grayjay) NewPipeKept.GRAYJAY else NewPipeKept.NEWPIPE
        val busy by k.run.running.collectAsState()
        val finished by k.run.finished.collectAsState()
        val progress by k.progress.collectAsState()
        val sources = remember(connected) { connected + LocalFilesProvider }
        val source = sources.firstOrNull { it.id == k.service } ?: sources.first()
        var lists by remember(source.id) { mutableStateOf<List<Playlist>?>(null) }

        LaunchedEffect(finished) {
            val r = finished ?: return@LaunchedEffect
            k.run.finished.value = null
            r.onSuccess { k.done = it }.onFailure { e -> withContext(Dispatchers.IO) { k.file(ctx).delete() }; scope.launch { snackbar.showSnackbar(reason(ctx, e)) } }
        }
        LaunchedEffect(source.id) {
            lists = try { withContext(Dispatchers.IO) { source.playlists(ctx.env) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                scope.launch { snackbar.showSnackbar(e.userMessage(ctx)) }; emptyList()
            }
        }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                try {
                    val has = withContext(Dispatchers.IO) { NewPipeBackup.playlists { open(ctx, uri) }.size }
                    val name = withContext(Dispatchers.IO) { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }
                    k.reset(ctx); k.backup = uri; k.backupName = name.orEmpty(); k.has = has
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(ctx, e)) }
            }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) scope.launch {
                // The person's own backup stays as it is, even when it is the file they pointed at.
                if (uri == k.backup) { snackbar.showSnackbar(ctx.getString(R.string.newpipe_same)); return@launch }
                try {
                    withContext(Dispatchers.IO) { DocumentWrite.to(ctx, uri) { out -> k.file(ctx).inputStream().use { it.copyTo(out) } } }
                    k.reset(ctx); k.ticked = emptySet(); k.backup = null
                    snackbar.showSnackbar(ctx.getString(if (grayjay) R.string.grayjay_saved else R.string.newpipe_saved), duration = SnackbarDuration.Long)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)) }
            }
        }

        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(stringResource(if (grayjay) R.string.grayjay_intro else R.string.newpipe_intro), style = MaterialTheme.typography.bodyMedium, color = muted)
        Text(stringResource(if (grayjay) R.string.grayjay_steps else R.string.newpipe_steps), style = MaterialTheme.typography.bodyMedium)
        if (!grayjay) Text(stringResource(R.string.newpipe_keep), style = MaterialTheme.typography.bodyMedium)
        // A file made and never saved (the app was closed): it says what a person watched, and does not stay.
        LaunchedEffect(Unit) { if (k.done == null && !k.run.running.value && k.run.finished.value == null) withContext(Dispatchers.IO) { k.file(ctx).delete() } }

        k.done?.let { d ->
            PageCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (d.added.isEmpty()) Text(stringResource(R.string.newpipe_none), color = MaterialTheme.colorScheme.error)
                    d.added.forEach { Text(stringResource(R.string.newpipe_added, it.name, it.songs), style = MaterialTheme.typography.titleSmall) }
                    d.stopped?.let { Text(stringResource(R.string.newpipe_stopped, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    val left = d.left.values.flatten()
                    if (left.isNotEmpty()) {
                        Text(stringResource(R.string.newpipe_left, left.size), style = MaterialTheme.typography.bodyMedium)
                        left.take(20).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = muted) }
                        if (left.size > 20) Text(stringResource(R.string.preview_more, left.size - 20), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { k.reset(ctx) }) { Text(stringResource(R.string.nav_back)) }
                if (d.added.isNotEmpty()) Button(onClick = { save.launch(if (grayjay) "Grayjay-Trackhop.zip" else k.backupName.removeSuffix(".zip").ifEmpty { "NewPipeData" } + "-Trackhop.zip") }) { Text(stringResource(R.string.newpipe_save)) }
            }
            return
        }

        if (!grayjay) OutlinedButton(enabled = !busy, onClick = { pick.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }) { Text(stringResource(R.string.newpipe_choose)) }
        if (k.backup != null) {
            Text(k.backupName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.newpipe_has, k.has), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Text(stringResource(R.string.newpipe_playlists), style = MaterialTheme.typography.titleMedium)
        ServicePicker(sources, source.id, { if (!busy) { k.service = it; k.ticked = emptySet() } })
        val searcher = remember(connected) { NewPipeBackup.searcher(ctx.env) }
        if (searcher == null) Text(stringResource(if (grayjay) R.string.grayjay_no_youtube else R.string.newpipe_no_youtube), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        val items = lists
        if (items == null) CircularProgressIndicator(Modifier.size(24.dp))
        else if (items.isNotEmpty()) PageCard {
            Column(Modifier.padding(vertical = 4.dp)) {
                items.forEach { p ->
                    val on = p.id in k.ticked
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { k.ticked = if (on) k.ticked - p.id else k.ticked + p.id }.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (p.trackCount >= 0) Text("${p.trackCount}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp))
                progress?.let { (name, n, all) -> Text(stringResource(R.string.newpipe_progress, name, n, all), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)) }
            }
            val chosen = items.orEmpty().filter { it.id in k.ticked }
            Button(enabled = !busy && (grayjay || k.backup != null) && chosen.isNotEmpty(), onClick = {
                val app = ctx.applicationContext; val uri = k.backup
                val said = { name: String, n: Int, all: Int -> k.progress.value = Triple(name, n, all) }
                k.progress.value = null
                k.run.start {
                    k.file(app).outputStream().use { out ->
                        if (grayjay) GrayjayBackup.export(app.env, source, chosen, out, progress = said)
                        else NewPipeBackup.export(app.env, source, chosen, { open(app, uri!!) }, out, progress = said)
                    }
                }
            }) { Text(stringResource(R.string.newpipe_make)) }
        }
    }
}
