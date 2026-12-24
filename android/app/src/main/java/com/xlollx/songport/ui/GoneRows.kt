package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import com.xlollx.songport.sync.PlaylistNotices

/** The songs of a playlist that are no longer there. */
@Composable
internal fun ColumnScope.GoneRows(e: PlaylistNotices.Entry, @Suppress("UNUSED_PARAMETER") snackbar: SnackbarHostState) {
    NoticeSongs(null, e.went, e.more('w'))
}
