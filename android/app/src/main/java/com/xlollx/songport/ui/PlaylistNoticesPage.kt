package com.xlollx.songport.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tools › News about your playlists ([PlaylistNotices]), where the day's notice and its entry in the
 * bell lead: a section for each kind, a card for each playlist. What a card shows and offers is its
 * kind's own: [WatchedRows], [SwappedRows], [GoneRows], [FolderRows], [AgainRows], [SentRows].
 */
@Composable
internal fun PlaylistNoticesPage(snackbar: SnackbarHostState, onReplace: (PlaylistNotices.Entry) -> Unit) {
    val ctx = LocalContext.current
    val changes by PlaylistNotices.changes.collectAsState()
    val entries by produceState<List<PlaylistNotices.Entry>?>(null, changes) {
        value = withContext(Dispatchers.IO) { PlaylistNotices.entries(ctx.env) }
    }
    val all = entries ?: return ToolLoading(stringResource(R.string.loading))
    // On screen, they need no notice any more.
    LaunchedEffect(all) { withContext(Dispatchers.IO) { PlaylistNotices.markSeen(ctx.env, all.filter { !it.seen || !it.told }.map { it.id }) } }
    PutBackResults(snackbar)
    val settings = @Composable { PrefSection(stringResource(R.string.settings_section_notifications), Modifier.testTag("notices_settings")) { PlaylistNoticeSettings() } }
    if (all.isEmpty()) { FolderList(snackbar); WatchList(snackbar); settings() }
    if (all.isEmpty()) return ToolEmpty(stringResource(R.string.notices_title), body = stringResource(R.string.notices_none), icon = Icons.Filled.NotificationsNone)
    for (kind in PlaylistNotices.Kind.entries) {
        val of = all.filter { it.kind == kind }
        if (of.isEmpty()) continue
        PrefSection(stringResource(kindTitle(kind)), Modifier.testTag("notices_${kind.key}"), accent = kindColor(kind)) {
            of.forEach { NoticeCard(it, snackbar, onReplace) }
        }
    }
    FolderList(snackbar)
    WatchList(snackbar)
    settings()
    ToolNote(stringResource(R.string.notices_about, PlaylistNotices.KEEP_DAYS))
}

internal fun kindTitle(kind: PlaylistNotices.Kind): Int = when (kind) {
    PlaylistNotices.Kind.WATCHED -> R.string.notices_kind_watched
    PlaylistNotices.Kind.SWAPPED -> R.string.notices_kind_swapped
    PlaylistNotices.Kind.GONE -> R.string.notices_kind_gone
    PlaylistNotices.Kind.SENT -> R.string.linkup_kind
    PlaylistNotices.Kind.FOLDER -> R.string.folder_kind_new
    PlaylistNotices.Kind.FOLDER_ASK -> R.string.folder_kind_wait
    PlaylistNotices.Kind.AGAIN -> R.string.notices_kind_again
}

private fun kindColor(kind: PlaylistNotices.Kind): JobColor = when (kind) {
    PlaylistNotices.Kind.WATCHED -> JobColor.TEAL
    PlaylistNotices.Kind.SWAPPED -> JobColor.ORANGE
    PlaylistNotices.Kind.GONE -> JobColor.PINK
    PlaylistNotices.Kind.SENT -> JobColor.BLUE
    PlaylistNotices.Kind.FOLDER, PlaylistNotices.Kind.FOLDER_ASK -> JobColor.TEAL
    PlaylistNotices.Kind.AGAIN -> JobColor.GREEN
}

/** One playlist: its name, its service and when; what its kind has to show; and the way out of the list. */
@Composable
private fun ColumnScope.NoticeCard(e: PlaylistNotices.Entry, snackbar: SnackbarHostState, onReplace: (PlaylistNotices.Entry) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = Providers.byId(e.provider)
    val what = PlaylistNotices.words(ctx.env, e.kind, e.counts).joinToString(", ")
    PrefRow(null, e.name, listOf(provider?.label(ctx.env) ?: e.provider, formatDate(e.at)).joinToString(" · ") + "\n" + what,
        leading = { ProviderBadge(provider) }, chevron = false)
    when (e.kind) {
        PlaylistNotices.Kind.WATCHED -> WatchedRows(e, snackbar)
        PlaylistNotices.Kind.SWAPPED -> SwappedRows(e, snackbar)
        PlaylistNotices.Kind.GONE -> GoneRows(e, snackbar, onReplace)
        PlaylistNotices.Kind.SENT -> SentRows(e)
        PlaylistNotices.Kind.FOLDER, PlaylistNotices.Kind.FOLDER_ASK -> FolderRows(e)
        PlaylistNotices.Kind.AGAIN -> AgainRows(e)
    }
    // Playlists that wait have their own two answers.
    if (e.kind == PlaylistNotices.Kind.FOLDER_ASK) return
    PrefBlock(indent = false) {
        TextButton(onClick = { if (e.kind == PlaylistNotices.Kind.AGAIN) Notifications.againAnswered(ctx, e.provider, e.playlistId); scope.launch { withContext(Dispatchers.IO) { if (e.kind.state) SongSwaps.acceptAll(ctx.env, e) else PlaylistNotices.remove(ctx.env, e.id) } } }, Modifier.testTag("notice_remove_${e.id}")) {
            Text(stringResource(R.string.notices_remove))
        }
    }
}

/** Songs of a card, by title and artists, and how many more there are. */
@Composable
internal fun ColumnScope.NoticeSongs(title: String?, songs: List<com.xlollx.songport.model.Track>, more: Int, trailing: (@Composable (com.xlollx.songport.model.Track) -> Unit)? = null) {
    if (songs.isEmpty() && more == 0) return
    title?.let { PrefBlock(indent = false) { Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelLarge) } }
    songs.forEach { t -> PrefRow(null, t.title, t.artistLine, chevron = false, trailing = trailing?.let { f -> { f(t) } }) }
    if (more > 0) PrefBlock(indent = false) { Text(stringResource(R.string.notices_more, more), style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
}
