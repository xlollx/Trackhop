package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.AiArtists
import com.xlollx.songport.sync.Blocklist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val BLACKLIST_SONG_TAG = "blacklist_song"
const val BLACKLIST_ARTIST_TAG = "blacklist_artist"
const val AI_REPORT_TAG = "ai_report"
const val AI_NOT_AI_TAG = "ai_not_ai"

/**
 * What a long-press on a track offers: this song, or its artist, into the blocklist (Settings › Blacklist);
 * "Report as AI…" (the artist into the blocklist, then the upstream list's GitHub form, prefilled, if the
 * user wants it: nothing is sent by us); and, for an artist the known-AI list catches, "Not AI".
 */
@Composable
fun BlacklistMenu(expanded: Boolean, onDismiss: () -> Unit, track: Track, onPick: (artistOnly: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var reporting by remember { mutableStateOf(false) }
    val artist = track.artists.firstOrNull { it.isNotBlank() }
    if (reporting && artist != null) AlertDialog(
        onDismissRequest = { reporting = false },
        title = { Text(stringResource(R.string.ai_report_title, artist)) },
        text = { Text(stringResource(R.string.ai_report_body, artist)) },
        confirmButton = { TextButton(onClick = { reporting = false; runCatching { uri.openUri(AiArtists.reportUrl(artist, track.artistIds.firstOrNull())) } }) { Text(stringResource(R.string.ai_report_open)) } },
        dismissButton = { TextButton(onClick = { reporting = false }) { Text(stringResource(R.string.cancel)) } },
    )
    val settings = Store.get(ctx).state.collectAsState().value.settings
    val aiItem = if (settings.skipAiArtists) AiArtists.current.find(track, settings.aiNotAi.toSet()) else null
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (Blocklist.entryFor(track, artistOnly = false) != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.blacklist_track)) }, modifier = androidx.compose.ui.Modifier.testTag(BLACKLIST_SONG_TAG), onClick = { onDismiss(); onPick(false) })
        }
        if (Blocklist.entryFor(track, artistOnly = true) != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.blacklist_artist)) }, modifier = androidx.compose.ui.Modifier.testTag(BLACKLIST_ARTIST_TAG), onClick = { onDismiss(); onPick(true) })
        }
        if (aiItem != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.ai_not_ai, aiItem.name)) }, modifier = androidx.compose.ui.Modifier.testTag(AI_NOT_AI_TAG), onClick = {
                onDismiss(); Store.get(ctx).updateSettings { it.copy(aiNotAi = (it.aiNotAi + AiArtists.key(aiItem.name)).distinct()) }
            })
        }
        if (artist != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.ai_report)) }, modifier = androidx.compose.ui.Modifier.testTag(AI_REPORT_TAG), onClick = { onDismiss(); onPick(true); reporting = true })
        }
    }
}

/**
 * Puts [track]'s song or artist into the same blocklist the Settings dialog edits, and says so with
 * Undo. Written from the caller's (main) thread; an entry already on the list is left as it is.
 */
fun blacklistTrack(ctx: Context, store: Store, scope: CoroutineScope, snackbar: SnackbarHostState, track: Track, artistOnly: Boolean) {
    val entry = Blocklist.entryFor(track, artistOnly) ?: return
    val known = Blocklist.key(entry) in store.data.settings.blocklist.map { Blocklist.key(it) }
    if (!known) store.updateSettings { it.copy(blocklist = Blocklist.added(it.blocklist, listOf(entry))) }
    scope.launch {
        snackbar.currentSnackbarData?.dismiss()
        val r = snackbar.showSnackbar(
            ctx.getString(R.string.blacklist_added, entry.toString()),
            actionLabel = if (known) null else ctx.getString(R.string.unplayable_undo), duration = SnackbarDuration.Long,
        )
        if (r == SnackbarResult.ActionPerformed) store.updateSettings { it.copy(blocklist = Blocklist.removed(it.blocklist, listOf(entry))) }
    }
}
