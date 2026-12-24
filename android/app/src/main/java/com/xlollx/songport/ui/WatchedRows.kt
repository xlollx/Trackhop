package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.sync.PlaylistNotices

/** What came and went in a playlist the user keeps an eye on. */
@Composable
internal fun ColumnScope.WatchedRows(e: PlaylistNotices.Entry, @Suppress("UNUSED_PARAMETER") snackbar: SnackbarHostState) {
    NoticeSongs(stringResource(R.string.notices_came_list), e.came, e.more('c'))
    NoticeSongs(stringResource(R.string.notices_went_list), e.went, e.more('w'))
}
