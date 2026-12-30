package com.xlollx.songport.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.DocumentWrite
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AppRun
import com.xlollx.songport.sync.DjExport
import com.xlollx.songport.sync.TraktorNml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the page found, kept for the process: the look goes on when the page is left. */
internal object DjKept {
    var found by mutableStateOf<DjExport.Found?>(null)
    /** The file made, until it is written where the person says. */
    var made: DjExport.Made? = null
    val progress = MutableStateFlow<Pair<Int, Int>?>(null)
    val run = AppRun<DjExport.Found>()
    fun clear() { found = null; made = null; progress.value = null }
}

/** How many songs without a file are listed at first. */
private const val FIRST_WITHOUT = 50

private fun how(f: DjExport.Format) = when (f) {
    DjExport.Format.REKORDBOX -> R.string.dj_how_rekordbox
    DjExport.Format.SERATO -> R.string.dj_how_serato
    DjExport.Format.TRAKTOR -> R.string.dj_how_traktor
}

/**
 * Tools › For your DJ program ([DjExport]): a playlist as a rekordbox XML, a Serato crate or a Traktor .nml, made
 * only of the person's own files, with the list of the songs that have none.
 */
@Composable
internal fun DjPage(connected: List<MusicProvider>, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val services = remember(connected) { (listOfNotNull(Providers.byId("csv")) + connected).filter { !it.linkOnly }.distinctBy { it.id } }
    val servers = remember(connected) { connected.filter { it.matchesByPath } }
    var serviceId by rememberSaveable { mutableStateOf(services.firstOrNull()?.id) }
    val service = services.firstOrNull { it.id == serviceId } ?: services.firstOrNull()
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistName by rememberSaveable { mutableStateOf("") }
    val playlist = playlistId?.let { Playlist(it, playlistName) }
    var lists by remember(service?.id) { mutableStateOf<List<Playlist>?>(null) }
    var notAsked by rememberSaveable { mutableStateOf(ArrayList<String>()) }
    val busy by DjKept.run.running.collectAsState()
    val done by DjKept.run.finished.collectAsState()
    val progress by DjKept.progress.collectAsState()
    fun say(text: String) { scope.launch { snackbar.showSnackbar(text) } }
    LaunchedEffect(done) {
        val r = done ?: return@LaunchedEffect
        DjKept.run.finished.value = null
        r.onSuccess { DjKept.found = it }.onFailure { say(it.userMessage(ctx)) }
    }
    LaunchedEffect(service?.id) {
        if (service == null || lists != null) return@LaunchedEffect
        lists = try { service.libraryEntries(ctx.env, asTarget = false) + service.playlists(ctx.env) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.userMessage(ctx)); emptyList() }
    }

    Text(stringResource(R.string.dj_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ServicePicker(services, service?.id, { if (it != serviceId) { serviceId = it; playlistId = null; DjKept.clear() } })
    PlaylistChoice(stringResource(R.string.editor_playlist), lists, playlist, service, onPick = { playlistId = it.id; playlistName = it.name; DjKept.clear() })
    val asked = servers.filter { it.id != service?.id }
    if (asked.isNotEmpty()) PrefSection(null) {
        for (s in asked) PrefSwitch(null, stringResource(R.string.dj_ask, s.label(ctx)), null, s.id !in notAsked, enabled = !busy) { on -> notAsked = ArrayList(if (on) notAsked - s.id else notAsked + s.id) }
    }
    if (busy) ToolLoading(progress?.let { (n, all) -> stringResource(R.string.dj_looking, n, all) } ?: stringResource(R.string.loading), progress = progress?.let { (n, all) -> if (all > 0) n.toFloat() / all else null })
    val found = DjKept.found
    if (found == null || busy) {
        ToolPrimaryButton(stringResource(R.string.dj_look), enabled = service != null && playlist != null, busy = busy, onClick = {
            val from = service ?: return@ToolPrimaryButton; val pl = playlist ?: return@ToolPrimaryButton
            val env = ctx.applicationContext.env; val ask = asked.filter { it.id !in notAsked }
            DjKept.clear()
            DjKept.run.start { DjExport.look(env, pl.name, from, from.tracks(env, pl.id), ask) { n, all -> DjKept.progress.value = n to all } }
        })
        return
    }
    DjFound(found, servers.any { it.serviceId == "subsonic" }) { say(it) }
}

@Composable
private fun DjFound(found: DjExport.Found, subsonic: Boolean, say: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val without = remember(found) { found.songs.filter { !it.whole }.map { it.track } }
    var format by rememberSaveable { mutableStateOf(DjExport.Format.REKORDBOX) }
    // Prefilled with the folder the files share; empty when some paths only start at a folder nobody named.
    var from by rememberSaveable(found) { mutableStateOf(if (found.inPart == 0) found.commonFolder() else "") }
    var to by rememberSaveable(found) { mutableStateOf("") }
    var disk by rememberSaveable { mutableStateOf(TraktorNml.MAC_DISK) }
    var wrong by remember(to) { mutableStateOf(false) }
    var all by remember(found) { mutableStateOf(false) }
    val list = stringResource(R.string.dj_without)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val made = DjKept.made
        if (uri != null && made != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { DocumentWrite.bytes(ctx.applicationContext, uri, made.zip(list)) }
                say(ctx.getString(R.string.dj_saved, made.inside, made.without.size))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.userMessage(ctx)) }
        }
    }

    PageCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(found.name, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.dj_counts, found.withFile, found.songs.size - found.withFile), style = MaterialTheme.typography.bodyLarge)
            if (found.inPart > 0) Text(stringResource(R.string.dj_part, found.inPart), style = MaterialTheme.typography.bodyMedium)
            if (subsonic && without.isNotEmpty()) Text(stringResource(R.string.dj_navidrome), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (found.withFile + found.inPart == 0) return ToolNote(stringResource(R.string.dj_none))
    PrefSection(stringResource(R.string.dj_program)) {
        Column(Modifier.selectableGroup()) {
            for (f in DjExport.Format.entries) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = f == format, role = Role.RadioButton) { format = f }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = f == format, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(f.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
        PrefBlock(indent = false) { Text(stringResource(how(format)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    PrefSection(stringResource(R.string.dj_folders), description = stringResource(R.string.dj_folders_about)) {
        PrefBlock(indent = false) {
            OutlinedTextField(from, { from = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(stringResource(R.string.dj_from)) })
            OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth().testTag("dj_to"), singleLine = true, isError = wrong, label = { Text(stringResource(R.string.dj_to)) },
                supportingText = { Text(stringResource(if (wrong) R.string.dj_bad_folder else R.string.dj_to_hint)) })
            if (format == DjExport.Format.TRAKTOR) OutlinedTextField(disk, { disk = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.dj_disk)) },
                supportingText = { Text(stringResource(R.string.dj_disk_about)) })
        }
    }
    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = {
        try {
            val made = DjExport.make(found, format, DjExport.Folders(from, to), disk)
            DjKept.made = made
            save.launch("${made.name} (${format.label}).zip")
        } catch (e: DjExport.Nothing) { say(ctx.getString(R.string.dj_none)) } catch (e: IllegalArgumentException) { wrong = true; say(ctx.getString(R.string.dj_bad_folder)) }
    }) { Text(stringResource(R.string.dj_save)) }
    if (without.isNotEmpty()) PrefSection("${stringResource(R.string.dj_without)}: ${without.size}") {
        PrefBlock(indent = false) {
            for (t in if (all) without else without.take(FIRST_WITHOUT)) Text(if (t.artists.isEmpty()) t.title else "${t.artistLine} – ${t.title}", style = MaterialTheme.typography.bodyMedium)
            if (!all && without.size > FIRST_WITHOUT) TextButton(onClick = { all = true }) { Text(stringResource(R.string.tools_make_show_all, without.size)) }
        }
    }
}
