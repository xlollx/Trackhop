package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.AlexaShortcut
import com.xlollx.songport.sync.RadioConnectors
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.launch
import java.util.UUID

/** For the UI tests: the "Listen on Alexa" row of New sync, and the dialog's own fields and buttons. */
const val NEW_SYNC_ALEXA_TAG = "new-sync-alexa"
const val ALEXA_NAME_TAG = "alexa-name"
const val ALEXA_NEXT_TAG = "alexa-next"
const val ALEXA_CREATE_TAG = "alexa-create"
const val ALEXA_PHRASE_TAG = "alexa-phrase"

/** Whether New sync offers "Listen on Alexa": a service Alexa plays is connected, and there is somewhere to read from. */
internal fun alexaShortcutAvailable(ctx: android.content.Context): Boolean {
    val connected = Connections.connected(ctx.env)
    return connected.any { it.requiresAuth } && AlexaShortcut.destinations(connected).isNotEmpty()
}

private enum class AlexaStep { SETUP, PREVIEW, DONE }

/**
 * New sync › "Listen on Alexa" (2.3): a playlist (or the liked songs) of a connected service copied
 * to a connected service Alexa plays, under a name that is easy to say. It is an ordinary sync
 * (daily, songs only added), made after a preview, and the last page gives the sentence to say to
 * the Echo. Nothing here talks to Amazon.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlexaShortcutDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected = remember { Connections.connected(ctx.env) }
    val sources = remember { connected.filter { it.requiresAuth && !RadioConnectors.isRadio(it.id) && it.id != RadioConnectors.SHAZAM } }

    var step by rememberSaveable { mutableStateOf(AlexaStep.SETUP) }
    var srcId by rememberSaveable { mutableStateOf(sources.firstOrNull()?.id ?: "") }
    var playlist by rememberSaveable(stateSaver = PlaylistSaver) { mutableStateOf<Playlist?>(null) }
    // Where it can write depends on the source: never the source's own account.
    val dsts = remember(srcId) { AlexaShortcut.destinations(connected, srcId) }
    var dstId by rememberSaveable { mutableStateOf("") }
    if (dsts.none { it.id == dstId }) dstId = dsts.firstOrNull()?.id ?: ""
    val src = sources.firstOrNull { it.id == srcId }
    val dst = dsts.firstOrNull { it.id == dstId }

    var lists by remember { mutableStateOf<List<Playlist>?>(null) }
    var listError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(srcId) {
        lists = null; listError = null
        val p = src ?: return@LaunchedEffect
        try { lists = p.libraryEntries(ctx.env, asTarget = false) + p.playlists(ctx.env) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { listError = e.userMessage(ctx); lists = emptyList() }
    }
    // What the destination already has: the new name must not be one of these (Alexa would not know which).
    var existing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(dstId) {
        existing = emptyList()
        val p = dst ?: return@LaunchedEffect
        existing = runCatching { p.playlists(ctx.env).map { it.name } }.getOrDefault(emptyList())
    }

    val and = stringResource(R.string.alexa_and)
    val fallback = stringResource(R.string.alexa_name_fallback)
    var name by rememberSaveable { mutableStateOf("") }
    var edited by rememberSaveable { mutableStateOf(false) }
    // The proposal follows the playlist and the destination until the user types a name of their own.
    LaunchedEffect(playlist?.id, dstId, existing, edited) {
        val pl = playlist
        if (!edited && pl != null) name = AlexaShortcut.voiceName(pl.name, existing, and, fallback)
    }
    val clash = name.isNotBlank() && AlexaShortcut.taken(name, existing)
    val clean = AlexaShortcut.voiceName(name, emptyList(), and, fallback)
    val sayable = name.isNotBlank() && clean == name.trim().replace(Regex("\\s+"), " ")
    val ready = src != null && dst != null && playlist != null && name.isNotBlank() && !clash && lists != null

    var busy by remember { mutableStateOf(false) }
    val spoken = name.trim()
    val phrase = stringResource(R.string.alexa_phrase, spoken, dst?.label(ctx.env) ?: "")

    SheetDialog(
        onDismissRequest = onDismiss, closable = !busy, changed = edited && step != AlexaStep.DONE,
        title = { Text(stringResource(R.string.alexa_title), Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (step) {
                    AlexaStep.SETUP -> {
                        Text(stringResource(R.string.alexa_intro), style = MaterialTheme.typography.bodyMedium)
                        PickField(stringResource(R.string.alexa_from), src?.label(ctx.env).orEmpty(), sources, { it.label(ctx.env) }, { srcId = it.id; playlist = null; edited = false }, leading = { ServiceLogo(src, 24.dp) }, itemLeading = { ServiceLogo(it, 24.dp) })
                        when {
                            lists == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.width(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.loading))
                            }
                            listError != null -> Text(listError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            else -> PickField(stringResource(R.string.alexa_playlist), playlist?.name.orEmpty(), lists.orEmpty(), { it.name }, { playlist = it; edited = false }, modifier = Modifier.testTag("alexa-playlist"))
                        }
                        PickField(stringResource(R.string.alexa_to), dst?.label(ctx.env).orEmpty(), dsts, { it.label(ctx.env) }, { dstId = it.id }, leading = { ServiceLogo(dst, 24.dp) }, itemLeading = { ServiceLogo(it, 24.dp) })
                        Text(stringResource(R.string.alexa_to_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = name, onValueChange = { name = it; edited = true }, singleLine = true,
                            label = { Text(stringResource(R.string.alexa_name)) },
                            supportingText = {
                                Text(stringResource(when {
                                    clash -> R.string.alexa_name_taken
                                    !sayable && name.isNotBlank() -> R.string.alexa_name_symbols
                                    else -> R.string.alexa_name_hint
                                }))
                            },
                            isError = clash,
                            modifier = Modifier.fillMaxWidth().testTag(ALEXA_NAME_TAG),
                        )
                    }
                    AlexaStep.PREVIEW -> {
                        Text(stringResource(R.string.alexa_preview_intro), style = MaterialTheme.typography.bodyMedium)
                        Text("• " + stringResource(R.string.alexa_preview_from, playlist?.name.orEmpty(), src?.label(ctx.env).orEmpty()))
                        Text("• " + stringResource(R.string.alexa_preview_to, spoken, dst?.label(ctx.env).orEmpty()))
                        Text("• " + stringResource(R.string.alexa_preview_keeps))
                        if (dst?.pluginBased == true) Text(stringResource(R.string.alexa_web_note, dst.label(ctx.env)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.alexa_preview_say), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                        Text("“$phrase”", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag(ALEXA_PHRASE_TAG))
                    }
                    AlexaStep.DONE -> {
                        Text(stringResource(R.string.alexa_done_started, spoken), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.alexa_preview_say), style = MaterialTheme.typography.titleSmall)
                        Text("“$phrase”", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag(ALEXA_PHRASE_TAG))
                        Text(stringResource(R.string.alexa_done_link, dst?.label(ctx.env).orEmpty()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                AlexaStep.SETUP -> MainButton(enabled = ready, onClick = { name = name.trim(); step = AlexaStep.PREVIEW }, modifier = Modifier.testTag(ALEXA_NEXT_TAG)) { Text(stringResource(R.string.alexa_preview)) }
                AlexaStep.PREVIEW -> MainButton(enabled = ready && !busy, modifier = Modifier.testTag(ALEXA_CREATE_TAG), onClick = {
                    val s = src ?: return@MainButton; val d = dst ?: return@MainButton; val pl = playlist ?: return@MainButton
                    busy = true
                    scope.launch {
                        val job = SyncJob(
                            id = UUID.randomUUID().toString(), name = spoken,
                            source = PlaylistRef(provider = s.id, playlistId = pl.id, playlistName = pl.name),
                            // A new playlist, even from the liked songs: that is what Alexa is told to play.
                            target = PlaylistRef(provider = d.id, playlistId = null, playlistName = spoken),
                            schedule = Schedule.DAILY,
                        )
                        val store = Store.get(ctx)
                        store.upsertJob(job); Scheduler.apply(ctx, job)
                        Scheduler.runInSequence(ctx, listOf(job.id))
                        busy = false
                        step = AlexaStep.DONE
                    }
                }) { Text(stringResource(R.string.alexa_create)) }
                AlexaStep.DONE -> MainButton(onClick = onDismiss) { Text(stringResource(R.string.alexa_close)) }
            }
        },
        dismissButton = when (step) {
            AlexaStep.SETUP -> ({ QuietButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
            AlexaStep.PREVIEW -> ({ QuietButton(enabled = !busy, onClick = { step = AlexaStep.SETUP }) { Text(stringResource(R.string.nav_back)) } })
            AlexaStep.DONE -> null
        },
    )
}

/** A read-only field that opens a menu of [items]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> PickField(
    label: String, value: String, items: List<T>, text: (T) -> String, onPick: (T) -> Unit,
    modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null, itemLeading: (@Composable (T) -> Unit)? = null,
) {
    var open by rememberSaveable(label) { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it && items.isNotEmpty() }, modifier = modifier) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, singleLine = true, enabled = items.isNotEmpty(),
            label = { Text(label) }, leadingIcon = leading,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (item in items) DropdownMenuItem(
                text = { Text(text(item)) }, leadingIcon = itemLeading?.let { f -> { f(item) } },
                onClick = { open = false; onPick(item) },
            )
        }
    }
}
