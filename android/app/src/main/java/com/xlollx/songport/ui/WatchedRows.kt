package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.PlaylistNotices
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** What came and went in a playlist the user keeps an eye on; a new song goes to a playlist of theirs, on any service. */
@Composable
internal fun ColumnScope.WatchedRows(e: PlaylistNotices.Entry, snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable(e.id) { mutableStateOf<String?>(null) }
    adding?.let { a ->
        val track = remember(a) { Json.decodeFromString(Track.serializer(), a) }
        AddSomewhere(e.provider to track, onClose = { adding = null }) { scope.launch { snackbar.showSnackbar(it) } }
    }
    NoticeSongs(stringResource(R.string.notices_came_list), e.came, e.more('c')) { t ->
        TextButton(onClick = { adding = Json.encodeToString(Track.serializer(), t) }) { Text(stringResource(R.string.watch_add_song)) }
    }
    NoticeSongs(stringResource(R.string.notices_went_list), e.went, e.more('w'))
}
