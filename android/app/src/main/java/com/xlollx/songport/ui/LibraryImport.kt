package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.importStream
import com.xlollx.songport.sync.AppBackup
import com.xlollx.songport.sync.DjFiles
import com.xlollx.songport.sync.FileUpdate
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.sync.PlaylistFiles
import com.xlollx.songport.sync.SearchText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * An Apple Music / iTunes library picked in Account › File › Import (#67): read a piece at a time
 * outside the screen (turning the phone or leaving the app does not stop it), then its playlists to
 * tick, each saved as a file. A file cut short, a read that fails or one stopped by the person adds
 * nothing; adding stops cleanly and says what was added (each file is written whole).
 *
 * Any other playlist file of some size is read the same way ([startFile]), with the same progress,
 * and added as one file named after it.
 */
object LibraryImport {
    sealed interface State {
        data object Idle : State
        /** [library] is false for a playlist file that is not a library: only the words change. */
        data class Reading(val name: String, val read: Long, val total: Long, val library: Boolean = true) : State
        /** [token] tells one library from the next, for the ticks kept across a turned screen. */
        class Picking(val token: Long, val name: String, val library: ItunesLibrary) : State
        class Adding(val name: String) : State
        /** Done: what was added ([single] when it was one list, to send on to a service). */
        class Done(val added: List<Pair<String, Int>>, val single: Playlist?, val error: String?, val leftOut: ItunesLibrary.LeftOut = ItunesLibrary.LeftOut()) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    /** Goes up after every import, so File's list reads itself again. */
    val imported = MutableStateFlow(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** True when [uri] has playlists to pick from: it starts like an Apple plist, or is the backup of a music app for Android. */
    fun isLibrary(ctx: Context, uri: Uri): Boolean = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { ItunesLibrary.looksLike(String(head(it, 4096), Charsets.UTF_8)) } == true || AppBackup.isOne { open(ctx, uri) }
    }.getOrDefault(false)

    /** Why a DJ program's file was not read, in the person's language. */
    fun words(ctx: Context, e: DjFiles.Refused): String = ctx.getString(when (e.why) {
        DjFiles.Why.NOT_CRATE -> R.string.dj_file_not_crate
        DjFiles.Why.NOT_NML -> R.string.dj_file_not_nml
        DjFiles.Why.REKORDBOX_COLUMNS -> R.string.dj_file_rekordbox_columns
        DjFiles.Why.SERATO_COLUMNS -> R.string.dj_file_serato_columns
    })

    private fun open(ctx: Context, uri: Uri) = ctx.contentResolver.openInputStream(uri) ?: error(ctx.getString(R.string.library_cannot_open))

    /** The first [n] bytes of [from], fewer when it ends before: InputStream.readNBytes is there only from Android 13. */
    internal fun head(from: java.io.InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var at = 0
        while (at < n) {
            val got = from.read(buf, at, n - at)
            if (got < 0) break
            at += got
        }
        return buf.copyOf(at)
    }

    /** A file up to this size is read on the spot, without the progress: it takes a moment. */
    const val SMALL_FILE = 5_000_000L

    /** The size of [uri] in bytes, or -1 when its provider does not say. */
    fun size(ctx: Context, uri: Uri): Long = runCatching {
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        }
    }.getOrNull() ?: -1L

    /**
     * A playlist file that is not a library (CSV, M3U, PLS, XSPF, OPML, JSON, text), read a piece at
     * a time and added as one file named after it. Cut short, failed or stopped: nothing is added.
     */
    fun startFile(ctx: Context, uri: Uri, name: String) {
        val app = ctx.applicationContext
        val total = size(app, uri)
        job?.cancel()
        state.value = State.Reading(name, 0, total, library = false)
        job = scope.launch {
            try {
                if (asksFirst(app, uri, name, total, { !isActive })) { state.value = State.Idle; return@launch }
            } catch (e: java.util.concurrent.CancellationException) { return@launch }
            var leftOut = ItunesLibrary.LeftOut()
            val added = try {
                val input = app.contentResolver.openInputStream(uri) ?: error(app.getString(R.string.library_cannot_open))
                input.use { s ->
                    LocalFilesProvider.importStream(
                        app, name, PlaylistFiles.reader(s),
                        progress = { state.value = State.Reading(name, it, total, library = false) }, cancelled = { !isActive },
                        onLeftOut = { leftOut = it },
                    )
                }
            } catch (e: java.util.concurrent.CancellationException) {
                return@launch
            } catch (e: ItunesLibrary.Incomplete) {
                state.value = State.Done(emptyList(), null, app.getString(R.string.file_incomplete)); return@launch
            } catch (e: DjFiles.Refused) {
                state.value = State.Done(emptyList(), null, words(app, e)); return@launch
            } catch (e: Throwable) {
                state.value = State.Done(emptyList(), null, app.getString(R.string.library_failed, e.message ?: e.javaClass.simpleName)); return@launch
            }
            imported.value++
            state.value = State.Done(listOf(added.id to added.trackCount), added, null, leftOut)
        }
    }

    /**
     * True when a new import named [name] has the name of a playlist that is here (#267): [FileUpdates] then asks
     * whether to update that one. A file that would not do for an update is left to the import. Off the main thread.
     */
    fun asksFirst(ctx: Context, uri: Uri, name: String, total: Long = -1, cancelled: () -> Boolean = { false }): Boolean {
        val id = LocalFilesProvider.namesake(ctx.env, LocalFilesProvider.nameOf(name)) ?: return false
        val read = try {
            FileUpdate.read(ctx.env, id, name, ctx.getString(R.string.liked_songs), { n -> if (total > SMALL_FILE) state.value = State.Reading(name, n, total, library = false) }, cancelled) { open(ctx, uri) }
        } catch (_: FileUpdate.Refused) { return false }
        FileUpdates.ask(ctx, name, listOf(FileUpdates.Item(id, read)), exists = true)
        return true
    }

    /** "Update from file" (#267): [uri] read for [playlistId], then [FileUpdates] shows what it would change. */
    fun startUpdate(ctx: Context, uri: Uri, name: String, playlistId: String) {
        val app = ctx.applicationContext
        val total = size(app, uri)
        // A small one takes a moment.
        val slow = total < 0 || total > SMALL_FILE
        job?.cancel()
        state.value = if (slow) State.Reading(name, 0, total, library = false) else State.Idle
        job = scope.launch {
            try {
                val read = FileUpdate.read(app.env, playlistId, name, app.getString(R.string.liked_songs), { if (slow) state.value = State.Reading(name, it, total, library = false) }, { !isActive }) { open(app, uri) }
                FileUpdates.ask(app, name, listOf(FileUpdates.Item(playlistId, read)), exists = false)
            } catch (e: java.util.concurrent.CancellationException) {
                return@launch
            } catch (e: Exception) {
                FileUpdates.state.value = FileUpdates.State.Said(FileUpdates.why(app, e, playlistId, name))
            }
            state.value = State.Idle
        }
    }

    fun start(ctx: Context, uri: Uri, name: String) {
        val app = ctx.applicationContext
        val total = size(app, uri)
        job?.cancel()
        state.value = State.Reading(name, 0, total)
        job = scope.launch {
            val lib = try {
                val told = { n: Long -> state.value = State.Reading(name, n, total) }
                if (AppBackup.isOne { open(app, uri) }) AppBackup.read({ open(app, uri) }, app.getString(R.string.liked_songs), told) { !isActive }
                else open(app, uri).use { s ->
                    val reader = s.reader(Charsets.UTF_8).buffered(64 * 1024)
                    reader.mark(1); if (reader.read() != '﻿'.code) reader.reset()
                    ItunesLibrary.read(reader, progress = told, cancelled = { !isActive })
                }
            } catch (e: java.util.concurrent.CancellationException) {
                return@launch
            } catch (e: ItunesLibrary.Incomplete) {
                state.value = State.Done(emptyList(), null, app.getString(if (e.apple) R.string.library_incomplete else R.string.file_incomplete)); return@launch
            } catch (e: DjFiles.Refused) {
                state.value = State.Done(emptyList(), null, words(app, e)); return@launch
            } catch (e: AppBackup.Unreadable) {
                state.value = State.Done(emptyList(), null, app.getString(when (e.reason) {
                    AppBackup.Reason.UNKNOWN -> R.string.library_backup_unknown
                    AppBackup.Reason.DAMAGED -> R.string.library_backup_damaged
                    AppBackup.Reason.LARGE -> R.string.library_backup_large
                })); return@launch
            } catch (e: Throwable) {
                state.value = State.Done(emptyList(), null, app.getString(R.string.library_failed, e.message ?: e.javaClass.simpleName)); return@launch
            }
            if (lib.worthPicking) state.value = State.Picking(System.nanoTime(), name, lib)
            else {
                // One list only: it may be a newer one of a playlist that is here.
                val songs = lib.asOneList(); val id = LocalFilesProvider.namesake(app.env, LocalFilesProvider.nameOf(name))
                if (id != null && songs.isNotEmpty()) {
                    FileUpdates.ask(app, name, listOf(FileUpdates.Item(id, lib.forUpdate(songs))), exists = true)
                    state.value = State.Idle
                } else add(app, name, lib, emptyList(), whole = true)
            }
        }
    }

    /** Stops a reading under way: nothing is added. */
    fun stop() {
        job?.cancel(); job = null
        state.value = State.Idle
    }

    /** [same]: those with the name of a playlist that is here update it, once [FileUpdates] has shown what changes (#267). */
    fun pick(ctx: Context, p: State.Picking, picked: List<ItunesLibrary.Playlist>, whole: Boolean, filters: List<QueuedFilter> = emptyList(), same: Boolean = false) {
        val app = ctx.applicationContext
        state.value = State.Adding(p.name)
        job = scope.launch {
            val updates = LinkedHashMap<String, FileUpdate.Read>()
            fun kept(name: String, songs: () -> List<com.xlollx.songport.model.Track>): Boolean {
                val id = if (same) LocalFilesProvider.namesake(app.env, name) else null
                if (id == null || id in updates) return false
                updates[id] = p.library.forUpdate(songs().ifEmpty { return false })
                return true
            }
            val fresh = picked.filterNot { pl -> kept(pl.name) { p.library.tracksOf(pl) } }
            val lists = filters.filterNot { q -> kept(q.name) { p.library.filter(q.filter) } }
            val all = whole && !kept(LocalFilesProvider.nameOf(p.name)) { p.library.asOneList() }
            if (updates.isEmpty()) return@launch add(app, p.name, p.library, fresh, all, lists)
            var said: String? = null
            if (fresh.isNotEmpty() || lists.isNotEmpty() || all) {
                add(app, p.name, p.library, fresh, all, lists)
                said = (state.value as? State.Done)?.let { text(app, it) }
            }
            FileUpdates.ask(app, p.name, updates.map { (id, read) -> FileUpdates.Item(id, read) }, exists = false, note = said)
            state.value = State.Idle
        }
    }

    /** What an import did, in words. */
    fun text(ctx: Context, s: State.Done): String {
        val names = s.added.joinToString(", ") { it.first }
        val text = when {
            s.error != null && s.added.isEmpty() -> s.error
            s.error != null -> ctx.getString(R.string.library_partial, names, s.error)
            s.single != null -> ctx.getString(R.string.csv_imported, s.single.trackCount)
            else -> ctx.resources.getQuantityString(R.plurals.library_added, s.added.size, s.added.size, names)
        }
        return leftOutText(ctx, s.leftOut)?.takeIf { s.error == null }?.let { text + "\n" + it } ?: text
    }

    private fun add(ctx: Context, fileName: String, lib: ItunesLibrary, picked: List<ItunesLibrary.Playlist>, whole: Boolean, filters: List<QueuedFilter> = emptyList()) {
        val added = ArrayList<Pair<String, Int>>()
        val error = runCatching {
            for (p in picked) {
                val tracks = lib.tracksOf(p).takeIf { it.isNotEmpty() } ?: continue
                added += LocalFilesProvider.importTracks(ctx.env, p.name, lib, tracks) to tracks.size
            }
            for (q in filters) {
                val tracks = lib.filter(q.filter).takeIf { it.isNotEmpty() } ?: continue
                added += LocalFilesProvider.importTracks(ctx.env, q.name, lib, tracks) to tracks.size
            }
            if (whole) lib.asOneList().takeIf { it.isNotEmpty() }?.let {
                val base = fileName.substringBeforeLast('.').ifBlank { "Library" }
                added += LocalFilesProvider.importTracks(ctx.env, base, lib, it) to it.size
            }
        }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
        imported.value++
        val single = added.singleOrNull()?.takeIf { error == null && picked.isEmpty() }?.let { (id, n) -> Playlist(id, id, n) }
        state.value = State.Done(added, single, error, lib.leftOutWhy)
    }

    fun clear() { state.value = State.Idle }

    /** What an import of a library left out, and why (#103): "3 entries left out…: internet radio: 2, podcasts: 1"; null for none. */
    fun leftOutText(ctx: Context, l: ItunesLibrary.LeftOut): String? {
        if (l.total == 0) return null
        val parts = l.parts.joinToString(", ") { (why, n) ->
            ctx.getString(
                when (why) {
                    ItunesLibrary.Why.RADIO -> R.string.library_left_radio
                    ItunesLibrary.Why.CLOUD -> R.string.library_left_cloud
                    ItunesLibrary.Why.PODCASTS -> R.string.library_left_podcasts
                    ItunesLibrary.Why.VIDEOS -> R.string.library_left_videos
                    ItunesLibrary.Why.MEMOS -> R.string.library_left_memos
                },
                n,
            )
        }
        return ctx.getString(R.string.library_left_out, l.total, parts)
    }
}

/**
 * Where [LibraryImport] shows: the reading's progress, the playlists to tick, and what was added.
 * Hosted by the main screen, so it is there wherever the person is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryImportHost(snackbar: SnackbarHostState, onSendTo: (id: String, name: String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by LibraryImport.state.collectAsState()
    FileUpdatesHost(snackbar)
    when (val s = state) {
        is LibraryImport.State.Reading -> ReadingDialog(s)
        is LibraryImport.State.Adding -> SheetDialog(
            onDismissRequest = {}, closable = false,
            confirmButton = {},
            title = { Text(stringResource(R.string.library_adding)) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp)) },
        )
        is LibraryImport.State.Picking -> PickDialog(s)
        is LibraryImport.State.Done -> LaunchedEffect(s) {
            LibraryImport.clear()
            val text = LibraryImport.text(ctx, s)
            scope.launch {
                val single = s.single
                val res = snackbar.showSnackbar(
                    message = text,
                    actionLabel = if (single != null) ctx.getString(R.string.files_send_to) else null,
                    duration = SnackbarDuration.Long,
                )
                if (single != null && res == SnackbarResult.ActionPerformed) onSendTo(single.id, single.name)
            }
        }
        LibraryImport.State.Idle -> Unit
    }
}

@Composable
private fun ReadingDialog(s: LibraryImport.State.Reading) {
    val ctx = LocalContext.current
    // Hidden, not stopped: the reading goes on and the playlists show when it ends.
    var hidden by rememberSaveable(s.name) { mutableStateOf(false) }
    if (hidden) return
    SheetDialog(
        onDismissRequest = { hidden = true },
        confirmButton = { MainButton(onClick = { hidden = true }) { Text(stringResource(R.string.library_hide)) } },
        dismissButton = { QuietButton(onClick = { LibraryImport.stop() }) { Text(stringResource(android.R.string.cancel)) } },
        title = { Text(stringResource(if (s.library) R.string.library_reading else R.string.file_reading)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.total > 0) LinearProgressIndicator(progress = { (s.read.toFloat() / s.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    if (s.total > 0) stringResource(R.string.library_read_of, Formatter.formatShortFileSize(ctx, s.read.coerceAtMost(s.total)), Formatter.formatShortFileSize(ctx, s.total))
                    else stringResource(R.string.library_read, Formatter.formatShortFileSize(ctx, s.read)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(stringResource(if (s.library) R.string.library_reading_note else R.string.file_reading_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDialog(p: LibraryImport.State.Picking) {
    val ctx = LocalContext.current
    val lib = p.library
    val choices = lib.choices
    val numbers = remember { NumberFormat.getIntegerInstance() }
    // Ticked at first: the person's own playlists; smart ones and the whole library are left to choose.
    val initial = choices.indices.filter { choices[it].kind == ItunesLibrary.Kind.USER }.joinToString(",")
    var tickedText by rememberSaveable(p.token) { mutableStateOf(initial) }
    var whole by rememberSaveable(p.token) { mutableStateOf(false) }
    var query by rememberSaveable(p.token) { mutableStateOf("") }
    val ticked = tickedText.split(',').mapNotNull { it.toIntOrNull() }.toSet()
    fun set(i: Int, on: Boolean) { tickedText = (if (on) ticked + i else ticked - i).sorted().joinToString(",") }
    var queueText by rememberSaveable(p.token) { mutableStateOf("") }
    val queue = remember(queueText) { QueuedFilter.decodeAll(queueText) }
    // The playlists here with the name of one of the file's: they can be updated in its place (#267).
    var same by rememberSaveable(p.token) { mutableStateOf(false) }
    val here = remember(p.token, queue) {
        (choices.map { it.name } + queue.map { it.name } + LocalFilesProvider.nameOf(p.name)).mapNotNull { LocalFilesProvider.namesake(ctx.env, it) }.distinct()
    }
    val count = ticked.size + queue.size + if (whole) 1 else 0

    // The rows to show: folder headings, then the smart ones, then "all at once".
    data class Row(val heading: String? = null, val index: Int = -1, val isWhole: Boolean = false)
    val shown = SearchText.filter(choices.indices.toList(), query) { choices[it].name }
    val rows = buildList {
        var folder: String? = null
        shown.filter { choices[it].kind == ItunesLibrary.Kind.USER }.forEach { i ->
            val f = choices[i].folder
            if (f != folder) { folder = f; if (f != null) add(Row(heading = ctx.getString(R.string.library_folder, f))) }
            add(Row(index = i))
        }
        val smart = shown.filter { choices[it].kind == ItunesLibrary.Kind.SMART }
        if (smart.isNotEmpty()) { add(Row(heading = ctx.getString(R.string.library_smart))); smart.forEach { add(Row(index = it)) } }
        if (query.isBlank()) { add(Row(heading = ctx.getString(R.string.library_all_at_once))); add(Row(isWhole = true)) }
    }

    Dialog(onDismissRequest = { LibraryImport.clear() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag("library-pick")) {
            ThemedScaffold(
                topBar = {
                    ThemedTopAppBar(
                        title = { Text(stringResource(R.string.library_title)) },
                        navigationIcon = { IconButton(onClick = { LibraryImport.clear() }) { Icon(Icons.Filled.Close, stringResource(android.R.string.cancel)) } },
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 2.dp) {
                        Button(
                            onClick = { LibraryImport.pick(ctx, p, ticked.sorted().map { choices[it] }, whole, queue, same) },
                            enabled = count > 0,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text(pluralStringResource(R.plurals.library_import, count, count)) }
                    }
                },
            ) { padding ->
                LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp)) {
                    item(key = "summary") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                            Text(
                                stringResource(R.string.library_summary, numbers.format(lib.trackCount), numbers.format(choices.size)),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (choices.size > 6) OutlinedTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                leadingIcon = { Icon(Icons.Filled.Search, null) },
                                placeholder = { Text(stringResource(R.string.library_pick_search)) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { tickedText = shown.joinToString(",") }) { Text(stringResource(R.string.library_select_all)) }
                                TextButton(onClick = { tickedText = ""; whole = false }) { Text(stringResource(R.string.library_select_none)) }
                            }
                            if (here.isNotEmpty()) CheckRow(same, stringResource(R.string.fileup_same_names, here.take(5).joinToString(", ") + if (here.size > 5) "…" else ""), null) { same = it }
                        }
                    }
                    items(rows, key = { r -> r.heading?.let { "h:$it" } ?: if (r.isWhole) "whole" else "p:${r.index}" }) { r ->
                        when {
                            r.heading != null -> Text(r.heading.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                            r.isWhole -> CheckRow(whole, stringResource(R.string.library_whole), pluralStringResource(R.plurals.library_songs_as_before, lib.trackCount, numbers.format(lib.trackCount))) { whole = it }
                            else -> {
                                val pl = choices[r.index]
                                val songs = pluralStringResource(R.plurals.library_songs, pl.size, numbers.format(pl.size))
                                CheckRow(r.index in ticked, pl.name, if (pl.kind == ItunesLibrary.Kind.SMART) stringResource(R.string.library_smart_songs, songs) else songs) { set(r.index, it) }
                            }
                        }
                    }
                    item(key = "filters") {
                        LibraryFilterCard(
                            token = p.token, lib = lib, queue = queue,
                            onAdd = { queueText = QueuedFilter.encodeAll(queue + it) },
                            onRemove = { i -> queueText = QueuedFilter.encodeAll(queue.filterIndexed { j, _ -> j != i }) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, title: String, sub: String?, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = if (sub == null) Int.MAX_VALUE else 2)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
