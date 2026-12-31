package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.sync.FileUpdate
import com.xlollx.songport.sync.FolderWatch
import com.xlollx.songport.sync.ItunesLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * "Update from file" (#267): what a newer file would change in a File playlist, asked about before anything is
 * written, then said with an Undo. Kept outside the screen, as [LibraryImport], which reads the files: a turned
 * phone or a return from the picker finds the question still there.
 */
object FileUpdates {
    /** The songs that [playlistId] would have. */
    class Item(val playlistId: String, val read: FileUpdate.Read)

    sealed interface State {
        data object Idle : State
        /**
         * What [items] would change. [exists]: a new import that has the name of a playlist, so it may become one of its
         * own. [note]: what was done before the question. [token] tells one question from the next, for its ticks.
         */
        class Asking(val token: Long, val fileName: String, val items: List<Item>, val plans: List<FileUpdate.Plan>, val exists: Boolean, val note: String?, /** Of the watched folder: the file as it was read ([com.xlollx.songport.sync.FolderWatch.Question.mark]). */ val watched: String? = null) : State
        /** Said once; [undo]: the playlists that one tap puts back. */
        class Said(val text: String, val undo: List<String> = emptyList()) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun clear() { state.value = State.Idle }

    /** Asks about [items]; off the main thread. Nothing to change and nothing to choose: only said. */
    fun ask(ctx: Context, fileName: String, items: List<Item>, exists: Boolean, note: String? = null, watched: String? = null) {
        val said = ArrayList<String>().apply { note?.let(::add) }
        val still = ArrayList<Item>(); val plans = ArrayList<FileUpdate.Plan>()
        for (item in items) try {
            plans += LocalFilesProvider.planUpdate(ctx.env, item.playlistId, fileName, item.read); still += item
        } catch (e: Exception) { said += why(ctx, e, item.playlistId, fileName) }
        if (!exists && plans.all { it.nothingNew }) {
            plans.forEach { said += ctx.getString(R.string.fileup_nothing, it.playlistId) }
            state.value = State.Said(said.joinToString("\n"))
        } else state.value = if (plans.isEmpty()) State.Said(said.joinToString("\n"))
        else State.Asking(System.nanoTime(), fileName, still, plans, exists, said.joinToString("\n").ifEmpty { null }, watched)
    }

    /** The question about [name], a file of the watched folder, read now. */
    fun watched(ctx: Context, name: String) {
        val app = ctx.applicationContext
        scope.launch {
            try {
                val q = FolderWatch.ask(app.env, app.env.watchedSource(), name)
                val id = q?.playlistId
                if (id == null) { state.value = State.Said(app.getString(R.string.fileup_gone, name)); return@launch }
                // The same by now: nothing is left to ask.
                if (LocalFilesProvider.planUpdate(app.env, id, name, q.read).nothingNew) {
                    FolderWatch.answered(app.env, name, q.mark, id)
                    LibraryImport.imported.value++
                    state.value = State.Said(app.getString(R.string.fileup_nothing, id))
                } else ask(app, name, listOf(Item(id, q.read)), exists = q.taken, watched = q.mark)
            } catch (e: Exception) {
                val id = FolderWatch.state(app.env).files[name]?.id.orEmpty().ifEmpty { LocalFilesProvider.nameOf(name) }
                state.value = State.Said(why(app, e, id, name))
            }
        }
    }

    /** The plans of [s] at [ticked] written as they were shown; one whose playlist changed since is asked about again. */
    fun update(ctx: Context, s: State.Asking, ticked: Set<Int>) {
        val app = ctx.applicationContext
        state.value = State.Idle
        scope.launch {
            val done = ArrayList<FileUpdate.Plan>(); val said = ArrayList<String>(); val again = ArrayList<Item>()
            for (i in ticked.sorted()) {
                val plan = s.plans[i]
                if (plan.nothingNew) continue
                try {
                    LocalFilesProvider.update(app.env, plan); done += plan
                    s.watched?.let { FolderWatch.answered(app.env, s.fileName, it, plan.playlistId) }
                    app.env.log("files", "updated ${plan.playlistId} from ${s.fileName}: +${plan.added.size} -${plan.removed.size}")
                } catch (_: FileUpdate.Changed) {
                    again += s.items[i]; said += app.getString(R.string.fileup_changed, plan.playlistId)
                } catch (e: Exception) { said += why(app, e, plan.playlistId, s.fileName) }
            }
            LibraryImport.imported.value++
            said.addAll(0, done.map { app.getString(R.string.fileup_done, it.playlistId, it.added.size, it.removed.size) })
            if (again.isNotEmpty()) ask(app, s.fileName, again, s.exists, said.joinToString("\n"), s.watched)
            else state.value = State.Said(said.joinToString("\n"), done.map { it.playlistId })
        }
    }

    /** The new import as a playlist of its own, "name (2)". */
    fun makeNew(ctx: Context, s: State.Asking) {
        val app = ctx.applicationContext
        state.value = State.Idle
        scope.launch {
            val item = s.items.first()
            LibraryImport.state.value = try {
                val id = LocalFilesProvider.importTracks(app.env, item.playlistId, item.read.tracks, item.read.videos)
                s.watched?.let { FolderWatch.answered(app.env, s.fileName, it, id) }
                LibraryImport.imported.value++
                LibraryImport.State.Done(listOf(id to item.read.tracks.size), Playlist(id, id, item.read.tracks.size), null, item.read.leftOut)
            } catch (e: Exception) { LibraryImport.State.Done(emptyList(), null, e.userMessage(app)) }
        }
    }

    fun undo(ctx: Context, ids: List<String>) {
        val app = ctx.applicationContext
        scope.launch {
            val said = ids.mapNotNull { id ->
                try { LocalFilesProvider.undoUpdate(app.env, id)?.let { app.getString(R.string.fileup_undone, id) } } catch (e: Exception) { e.userMessage(app) }
            }
            LibraryImport.imported.value++
            if (said.isNotEmpty()) state.value = State.Said(said.joinToString("\n"))
        }
    }

    /** Why [id] stays as it is. */
    fun why(ctx: Context, e: Throwable, id: String, fileName: String): String = when ((e as? FileUpdate.Refused)?.why) {
        FileUpdate.Why.EMPTY -> ctx.getString(R.string.fileup_empty, fileName, id)
        FileUpdate.Why.CUT_SHORT -> ctx.getString(R.string.fileup_cut, fileName, id)
        FileUpdate.Why.UNREADABLE -> ctx.getString(R.string.fileup_unreadable, fileName, id)
        FileUpdate.Why.OTHER_PLAYLISTS -> ctx.getString(R.string.fileup_several, fileName, id)
        FileUpdate.Why.GONE -> ctx.getString(R.string.fileup_gone, id)
        null -> e.userMessage(ctx)
    }
}

/** [this] library's songs as an update takes them. */
internal fun ItunesLibrary.forUpdate(tracks: List<Track>) = FileUpdate.Read(tracks, leftOutWhy, videos)

/** Where [FileUpdates] shows. */
@Composable
internal fun FileUpdatesHost(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by FileUpdates.state.collectAsState()
    when (val s = state) {
        is FileUpdates.State.Asking -> FileUpdateSheet(s)
        is FileUpdates.State.Said -> LaunchedEffect(s) {
            FileUpdates.clear()
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val res = snackbar.showSnackbar(s.text, actionLabel = if (s.undo.isEmpty()) null else ctx.getString(R.string.bulk_undo), duration = SnackbarDuration.Long)
                if (res == SnackbarResult.ActionPerformed) FileUpdates.undo(ctx, s.undo)
            }
        }
        FileUpdates.State.Idle -> Unit
    }
}

@Composable
private fun FileUpdateSheet(s: FileUpdates.State.Asking) {
    val ctx = LocalContext.current
    val alone = s.plans.size == 1
    // Ticked at first: what needs no answer.
    var tickedText by rememberSaveable(s.token) { mutableStateOf(s.plans.indices.filter { s.plans[it].let { p -> !p.nothingNew && p.doubt == null } }.joinToString(",")) }
    val ticked = tickedText.split(',').mapNotNull { it.toIntOrNull() }.toSet()
    fun tick(i: Int, on: Boolean) { tickedText = (if (on) ticked + i else ticked - i).sorted().joinToString(",") }
    val some = s.plans.any { !it.nothingNew }
    SheetDialog(
        onDismissRequest = { FileUpdates.clear() },
        title = {
            Text(
                if (!alone) stringResource(R.string.fileup_from)
                else stringResource(if (s.exists) R.string.fileup_exists else R.string.fileup_title, s.plans[0].playlistId),
            )
        },
        intro = s.note, card = false,
        dismissButton = {
            QuietButton(onClick = { FileUpdates.clear() }) { Text(stringResource(R.string.cancel)) }
            if (s.exists && some) QuietButton(onClick = { FileUpdates.makeNew(ctx, s) }) { Text(stringResource(R.string.fileup_new)) }
        },
        confirmButton = {
            if (some) MainButton(onClick = { FileUpdates.update(ctx, s, ticked) }, enabled = ticked.isNotEmpty()) {
                Text(stringResource(if (s.exists) R.string.fileup_existing else R.string.bell_update_update))
            } else MainButton(onClick = { FileUpdates.makeNew(ctx, s) }) { Text(stringResource(R.string.fileup_new)) }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            s.plans.forEachIndexed { i, p -> PlanCard(p, s.token, alone, i in ticked) { tick(i, it) } }
            if (some) Text(stringResource(R.string.fileup_keeps), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlanCard(p: FileUpdate.Plan, token: Long, alone: Boolean, ticked: Boolean, onTick: (Boolean) -> Unit) = SheetCard {
    if (!alone) {
        if (p.nothingNew || p.doubt != null) Text(p.playlistId, style = MaterialTheme.typography.titleSmall)
        else TickLine(p.playlistId, ticked, onTick)
    }
    if (p.nothingNew) { Text(stringResource(R.string.fileup_nothing, p.playlistId), style = MaterialTheme.typography.bodyMedium); return@SheetCard }
    Text(stringResource(R.string.fileup_counts, p.added.size, p.removed.size, p.same), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    if (p.onlyOrder) Text(stringResource(R.string.fileup_order), style = MaterialTheme.typography.bodyMedium)
    Songs(stringResource(R.string.nf_added), p.added, "$token:${p.playlistId}:+")
    Songs(stringResource(R.string.nf_removed), p.removed, "$token:${p.playlistId}:-")
    val (asked, yes) = when (p.doubt) {
        FileUpdate.Doubt.ANOTHER -> stringResource(R.string.fileup_another, p.playlistId) to stringResource(R.string.fileup_another_ok)
        FileUpdate.Doubt.FEWER -> stringResource(R.string.fileup_fewer, p.removed.size, p.before) to stringResource(R.string.fileup_fewer_ok)
        null -> return@SheetCard
    }
    Text(asked, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    TickLine(yes, ticked, onTick)
}

@Composable
private fun TickLine(text: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Checkbox(checked, onCheckedChange = null)
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
}

/** How many songs are named under "Added" and "Removed". */
private const val NAMED = 50

@Composable
private fun Songs(label: String, songs: List<Track>, key: String) {
    if (songs.isEmpty()) return
    var open by rememberSaveable(key) { mutableStateOf(songs.size <= 10) }
    Column {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ${songs.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        if (open) {
            songs.take(NAMED).forEach { Text(it.toString(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp)) }
            if (songs.size > NAMED) Text(stringResource(R.string.nf_and_more, songs.size - NAMED), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
