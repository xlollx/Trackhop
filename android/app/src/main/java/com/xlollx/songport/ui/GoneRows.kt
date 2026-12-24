package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The songs of a playlist that no longer play: each fine as it is, or a version that plays in its place,
 * chosen on "Unplayable tracks" ([onReplace]; null where it cannot be opened from).
 */
@Composable
internal fun ColumnScope.GoneRows(e: PlaylistNotices.Entry, @Suppress("UNUSED_PARAMETER") snackbar: SnackbarHostState, onReplace: ((PlaylistNotices.Entry) -> Unit)?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    NoticeSongs(null, e.went, e.more('w')) { t ->
        TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { SongSwaps.acceptGone(ctx.env, e.provider, e.playlistId, t.id) } } }, Modifier.heightIn(min = 48.dp).testTag("gone_fine_${t.id}")) {
            Text(stringResource(R.string.notices_fine))
        }
    }
    if (onReplace != null) PrefBlock(indent = false) {
        FilledTonalButton(onClick = { onReplace(e) }, Modifier.heightIn(min = 48.dp).testTag("gone_replace_${e.id}")) { Text(stringResource(R.string.notices_replace)) }
    }
}
