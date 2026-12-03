package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Blocklist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val BLACKLIST_SONG_TAG = "blacklist_song"
const val BLACKLIST_ARTIST_TAG = "blacklist_artist"

/** The two actions a long-press on a track offers: this song, or its artist, into the blocklist (Settings › Blacklist). */
@Composable
fun BlacklistMenu(expanded: Boolean, onDismiss: () -> Unit, track: Track, onPick: (artistOnly: Boolean) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (Blocklist.entryFor(track, artistOnly = false) != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.blacklist_track)) }, modifier = androidx.compose.ui.Modifier.testTag(BLACKLIST_SONG_TAG), onClick = { onDismiss(); onPick(false) })
        }
        if (Blocklist.entryFor(track, artistOnly = true) != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.blacklist_artist)) }, modifier = androidx.compose.ui.Modifier.testTag(BLACKLIST_ARTIST_TAG), onClick = { onDismiss(); onPick(true) })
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
