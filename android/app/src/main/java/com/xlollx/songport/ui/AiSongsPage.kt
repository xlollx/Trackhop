package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.AiArtists
import com.xlollx.songport.sync.AiSongs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val AI_SONGS_SHARE_TAG = "ai-songs-share"
internal const val AI_SONGS_ROW_TAG = "ai-songs-row"

/**
 * Tools › a service › AI-made songs ([AiSongs]): how many of the songs of its playlists and liked songs are by an artist of
 * the community's list, and which. A look only reads, can be stopped and gone on with; what is done to the ticked songs is
 * asked first and can be undone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiSongsPage(provider: MusicProvider, snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val notAi = store.state.collectAsState().value.settings.aiNotAi.toSet()
    val now = AiSongsWork.running.collectAsState().value[provider.id]
    val changed = AiSongsWork.changed.collectAsState().value
    var look by remember(provider.id) { mutableStateOf<AiSongs.Look?>(null) }
    var lists by remember(provider.id) { mutableStateOf<List<Playlist>?>(null) }
    // Null: all of them.
    var chosenId by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    var picked by rememberSaveable(provider.id) { mutableStateOf(HashSet<String>()) }
    var closed by rememberSaveable(provider.id) { mutableStateOf(HashSet<String>()) }
    var asking by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    var reporting by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(provider.id, changed) { look = withContext(Dispatchers.IO) { AiSongs.last(ctx.env, provider) } }
    LaunchedEffect(provider.id) {
        lists = try { withContext(Dispatchers.IO) { AiSongs.targets(ctx.env, provider) } } catch (e: CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(e.userMessage(ctx)); emptyList() }
    }
    val said = AiSongsWork.said.collectAsState().value.firstOrNull { it.provider == provider.id }
    LaunchedEffect(said) {
        if (said == null) return@LaunchedEffect
        val pressed = snackbar.showSnackbar(said.text, actionLabel = if (said.undo) ctx.getString(R.string.unplayable_undo) else null, duration = SnackbarDuration.Long)
        AiSongsWork.said.update { it - said }
        if (pressed == SnackbarResult.ActionPerformed) AiSongsWork.undo(ctx.applicationContext, provider)
    }

    val found = remember(look, notAi) { look?.found(notAi).orEmpty() }
    fun key(p: AiSongs.Part, s: AiSongs.Song) = p.id + "|" + s.track.id
    val rows = found.flatMap { p -> p.found.map { Triple(key(p, it), p, it) } }
    val ticked = rows.filter { it.first in picked }
    fun picks() = ticked.groupBy({ it.second.id }, { it.third.track.id }).mapValues { it.value.toSet() }
    val artists = ticked.map { AiSongs.artist(it.third) }.distinct()

    fun notAi(songs: List<AiSongs.Song>) {
        val names = songs.map { it.listed }.distinct()
        AiSongs.notAi(store, names)
        picked = HashSet()
        scope.launch {
            val r = snackbar.showSnackbar(ctx.getString(R.string.ai_not_ai_added, names.joinToString(", ")), actionLabel = ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) AiSongs.aiAfterAll(store, names)
        }
    }
    fun block(names: List<String>) {
        val new = AiSongs.block(store, names)
        picked = HashSet()
        scope.launch {
            val r = snackbar.showSnackbar(ctx.resources.getQuantityString(R.plurals.ai_songs_blocked, names.size, names.size), actionLabel = if (new.isEmpty()) null else ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) store.updateSettings { s -> s.copy(blocklist = s.blocklist - new.toSet()) }
        }
    }

    OfferToolSelection(
        if (ticked.isEmpty()) null else ToolSelection(
            count = ticked.size, onClear = { picked = HashSet() },
            onSelectAll = { picked = rows.filter { it.third.why.sure }.mapTo(HashSet(picked)) { it.first } }.takeIf { rows.any { it.third.why.sure && it.first !in picked } },
            bottom = {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
                    FlowRow(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val free = now == null
                        TextButton(enabled = free, modifier = Modifier.heightIn(min = 48.dp), onClick = { notAi(ticked.map { it.third }) }) { Text(stringResource(R.string.ai_songs_not_ai)) }
                        TextButton(enabled = free, modifier = Modifier.heightIn(min = 48.dp), onClick = { block(artists) }) { Text(stringResource(R.string.ai_songs_block)) }
                        if (provider.canRemoveTracks) {
                            TextButton(enabled = free, modifier = Modifier.heightIn(min = 48.dp), onClick = { asking = "move" }) { Text(stringResource(R.string.ai_songs_move)) }
                            FilledTonalButton(enabled = free, modifier = Modifier.heightIn(min = 48.dp), onClick = { asking = "remove" }) { Text(stringResource(R.string.ai_review_remove)) }
                        }
                    }
                }
            },
        ),
    )

    if (asking != null && ticked.isNotEmpty()) TakeOutDialog(
        provider, move = asking == "move", songs = ticked.map { it.third.track.id }.distinct().size, from = ticked.map { playlistDisplayName(it.second.id, it.second.name, provider.id) }.distinct(),
        effects = remember(ticked) { AiSongs.effects(ctx.env, provider, ticked.map { it.second }) }, lists = lists, onDismiss = { asking = null },
    ) { to, alsoBlock ->
        AiSongsWork.takeOut(ctx.applicationContext, provider, picks(), to, if (alsoBlock) artists else emptyList())
        asking = null; picked = HashSet()
    }
    if (reporting) ReportArtist { reporting = false }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ai_songs_note), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.ai_skip_note, AiArtists.current.size, AiArtists.current.updated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { runCatching { uri.openUri(AiArtists.SOURCES_URL) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_songs_list)) }
            TextButton(onClick = { reporting = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_songs_report)) }
        }
    }

    val all = stringResource(R.string.ai_songs_all)
    val chosen = lists?.firstOrNull { it.id == chosenId }
    if (now == null) {
        if (lists == null) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading)) }
        else PlaylistChoice(
            stringResource(R.string.editor_playlist), lists, chosen, provider, onPick = { chosenId = it.id }, title = chosen?.let { playlistDisplayName(it.id, it.name, provider.id) } ?: all,
            first = { close -> item("all") { PickerRow(all, onClick = { chosenId = null; close() }, selected = chosen == null) { PlaylistThumb(all, null, 48.dp, icon = Icons.Filled.LibraryMusic) } } },
        )
        // Stopped half way: gone on with, where the same is chosen.
        val half = look?.takeIf { it.at > 0 && it.ended == 0L && it.playlist == chosen?.id }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            look?.change?.let { c ->
                OutlinedButton(onClick = { AiSongsWork.undo(ctx.applicationContext, provider) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(pluralStringResource(R.plurals.ai_songs_undo, c.songs, c.songs)) }
            }
            if (half != null) OutlinedButton(onClick = { picked = HashSet(); AiSongsWork.look(ctx.applicationContext, provider, chosen?.id, anew = true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_songs_start_again)) }
            Button(enabled = !lists.isNullOrEmpty(), onClick = { picked = HashSet(); AiSongsWork.look(ctx.applicationContext, provider, chosen?.id, anew = false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (half != null) R.string.connect_continue else R.string.unplayable_scan))
            }
        }
    } else PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = now.step
            Text(
                when {
                    !now.look -> now.progress?.takeIf { it.step == com.xlollx.songport.model.Progress.Step.HELD }?.let { progressText(it) } ?: stringResource(R.string.ai_songs_working)
                    now.stopping -> stringResource(R.string.sync_stopping)
                    s == null -> stringResource(R.string.loading)
                    else -> stringResource(R.string.ai_songs_reading, s.name, s.done, s.total)
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (now.look && s != null && s.total > 0) LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (now.look) OutlinedButton(enabled = !now.stopping, onClick = { AiSongsWork.stop(provider) }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.sync_stop)) }
        }
    }

    val l = look?.takeIf { it.at > 0 } ?: return
    if (now?.look == true) return
    val locale = LocalConfiguration.current.locales[0]
    val sure = l.sure(notAi); val toCheck = l.toCheck(notAi); val songs = l.songs
    PageCard(Modifier.testTag(AI_SONGS_SHARE_TAG)) {
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                provider.label(ctx) + " · " + if (l.playlist == null) all else playlistDisplayName(l.playlist, l.playlistName, provider.id),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Only what is sure makes the share; what goes by a name alone has a figure of its own.
            val figures = stringResource(R.string.ai_songs_figures, sure, toCheck)
            if (sure > 0) Text(stringResource(R.string.ai_songs_share, AiSongs.percent(sure, songs, locale)), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            else if (toCheck > 0) Text(figures, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            else Text(stringResource(R.string.ai_songs_none), style = MaterialTheme.typography.titleMedium)
            if (sure > 0 && toCheck > 0) Text(figures, style = MaterialTheme.typography.titleMedium)
            Text(pluralStringResource(R.plurals.ai_songs_of, songs, sure, songs), style = MaterialTheme.typography.bodyLarge)
            if (l.ended == 0L) Text(stringResource(R.string.ai_songs_half, l.parts.size, l.lists) + if (l.stopped.isEmpty()) "" else "\n" + l.stopped, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (l.notRead.isNotEmpty()) Text(stringResource(R.string.finder_failed, l.notRead.map { playlistDisplayName(it.id, it.name, provider.id) }.joinToString(", ")), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
    if (rows.isNotEmpty() && !provider.canRemoveTracks) PageNote(stringResource(R.string.error_no_removals, provider.displayName))

    @Composable
    fun row(p: AiSongs.Part, s: AiSongs.Song, where: Boolean) = key(p, s).let { k ->
        SongRow(
            s, if (where) playlistDisplayName(p.id, p.name, provider.id) else null, ticked = k in picked, enabled = now == null,
            onTick = { picked = HashSet(picked).apply { if (it) add(k) else remove(k) } }, onNotAi = { notAi(listOf(s)) }, onBlock = { block(listOf(AiSongs.artist(s))) },
        )
    }

    found.forEach { p ->
        val mine = p.found.filter { it.why.sure }
        if (mine.isEmpty()) return@forEach
        val open = p.id !in closed
        PageSectionTitle(playlistDisplayName(p.id, p.name, provider.id)) {
            IconButton(onClick = { closed = HashSet(closed).apply { if (open) add(p.id) else remove(p.id) } }) {
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(if (open) R.string.hide_details else R.string.show_details) + ", " + playlistDisplayName(p.id, p.name, provider.id))
            }
        }
        Text(
            stringResource(R.string.ai_songs_share, AiSongs.percent(mine.size, p.ids.size, locale)) + " · " + pluralStringResource(R.plurals.ai_songs_of, p.ids.size, mine.size, p.ids.size),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (open) mine.forEach { row(p, it, where = false) }
    }
    for ((guest, title, note) in listOf(
        Triple(false, R.string.ai_songs_same_title, R.string.ai_songs_same_note),
        Triple(true, R.string.ai_songs_guest_title, R.string.ai_songs_guest_note),
    )) {
        val these = rows.filter { if (guest) it.third.why == AiSongs.Why.GUEST else it.third.why.toCheck }
        if (these.isEmpty()) continue
        PageSectionTitle(stringResource(title))
        Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        these.forEach { row(it.second, it.third, where = true) }
    }
}

/** One song, with the reason it is here; ticked with a tap anywhere on it. */
@Composable
private fun SongRow(s: AiSongs.Song, where: String?, ticked: Boolean, enabled: Boolean, onTick: (Boolean) -> Unit, onNotAi: () -> Unit, onBlock: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    PageCard(Modifier.testTag(AI_SONGS_ROW_TAG), selected = ticked) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).toggleable(ticked, enabled, Role.Checkbox, onTick).padding(start = 16.dp, top = 10.dp, bottom = 10.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled)
                Spacer(Modifier.width(12.dp))
                val quiet = if (ticked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                Column(Modifier.weight(1f)) {
                    Text(s.track.title, style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(s.track.artistLine.ifBlank { null }, where).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = quiet)
                    Text(
                        when (s.why) {
                            AiSongs.Why.ID -> stringResource(R.string.ai_songs_why_id)
                            AiSongs.Why.NAME, AiSongs.Why.SAME_NAME -> stringResource(R.string.ai_songs_why_same)
                            AiSongs.Why.GUEST -> stringResource(R.string.ai_songs_why_guest, s.listed)
                        },
                        style = MaterialTheme.typography.labelMedium, color = quiet,
                    )
                }
            }
            IconButton(enabled = enabled, onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.more_actions) + ", " + s.track.title)
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.ai_not_ai, s.listed)) }, onClick = { menu = false; onNotAi() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.ai_songs_block)) }, onClick = { menu = false; onBlock() })
                }
            }
        }
    }
}

/** Before the ticked songs leave their playlists: which ones, where they go ([move]), what the syncs would make of it ([effects]), and whether syncs may add their artists again. */
@Composable
private fun TakeOutDialog(
    provider: MusicProvider, move: Boolean, songs: Int, from: List<String>, effects: List<AiSongs.Effect>, lists: List<Playlist>?, onDismiss: () -> Unit, onYes: (AiSongs.Target?, Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var block by rememberSaveable { mutableStateOf(false) }
    var toId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf(ctx.getString(R.string.ai_songs_title)) }
    val to = lists?.firstOrNull { it.id == toId }
    val fresh = stringResource(R.string.editor_new_playlist)
    val canMake = provider.canCreatePlaylists
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(if (move) R.plurals.ai_songs_move_title else R.plurals.ai_songs_remove_title, songs, songs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (move) {
                    PlaylistChoice(
                        stringResource(R.string.editor_playlist), lists, to, provider, onPick = { toId = it.id }, title = to?.let { playlistDisplayName(it.id, it.name, provider.id) } ?: fresh.takeIf { canMake },
                        first = if (!canMake) null else ({ close -> item("new") { PickerRow(fresh, onClick = { toId = null; close() }, selected = to == null) { PlaylistThumb(fresh, null, 48.dp, icon = Icons.Filled.PlaylistAdd) } } }),
                    )
                    if (to == null && canMake) OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.editor_new_playlist_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.ai_songs_where, provider.displayName, from.joinToString(", ")))
                effects.forEach { e -> PageNote(playlistDisplayName(e.id, e.name, provider.id) + "\n" + e.words(ctx.env).joinToString("\n"), tone = Tone.Warning) }
                Text(stringResource(R.string.ai_songs_undo_note, AiSongs.KEPT))
                Row(Modifier.fillMaxWidth().toggleable(block, role = Role.Checkbox) { block = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(block, null); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.ai_songs_block_too))
                }
            }
        },
        confirmButton = {
            MainButton(danger = !move, enabled = !move || to != null || canMake && name.isNotBlank(), onClick = { onYes(if (!move) null else to?.let { AiSongs.Target.Existing(it) } ?: AiSongs.Target.New(name.trim()), block) }) {
                Text(stringResource(if (move) R.string.ai_songs_move else R.string.ai_review_remove))
            }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** An artist the list does not have: its public form, with the name in it. Nothing is sent by us. */
@Composable
private fun ReportArtist(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    var name by rememberSaveable { mutableStateOf("") }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_songs_report)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.ai_songs_report_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.ai_songs_report_note))
            }
        },
        confirmButton = { MainButton(enabled = name.isNotBlank(), onClick = { onDismiss(); runCatching { uri.openUri(AiArtists.reportUrl(name.trim())) } }) { Text(stringResource(R.string.ai_report_open)) } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
