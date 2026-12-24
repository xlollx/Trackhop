package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import com.xlollx.songport.sync.PlaylistNotices

/** The songs a service put in the place of the ones that were chosen: what was, and what is there now. */
@Composable
internal fun ColumnScope.SwappedRows(e: PlaylistNotices.Entry, @Suppress("UNUSED_PARAMETER") snackbar: SnackbarHostState) {
    e.pairs.forEach { PrefRow(null, it.was.title, it.was.artistLine + "\n→ " + it.now.title + " · " + it.now.artistLine, chevron = false) }
    NoticeSongs(null, emptyList(), e.more('p'))
}
