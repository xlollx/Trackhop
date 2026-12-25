package com.xlollx.songport.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.PlayHistory
import com.xlollx.songport.sync.Scheduler
import com.xlollx.songport.sync.Wrapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * The dated copies of a personal server's play counts (sync/PlayHistory) on Hopback: the switch and the button that
 * deletes them, where the listening source is chosen, and since when they are kept, under a server chosen.
 */

private fun day(ctx: Context, d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(discoverLocale(ctx)))

/** "since 1 Jan 2027", for a Hopback made from two copies of a server's counts; null for any other. */
internal fun playedSince(ctx: Context, w: Wrapped.Saved): String? =
    w.since.ifEmpty { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { ctx.getString(R.string.play_history_played_since, day(ctx, it)) }

/** What each of the [listening] sources can tell: a server's copies add their periods ([PlayHistory.periods]), read off the main thread. */
@Composable
internal fun periodsOffered(listening: List<Pair<Listening.Source, MusicProvider>>): Map<Listening.Source, List<Listening.Period>> {
    val ctx = LocalContext.current
    val changes by PlayHistory.changes.collectAsState()
    val offered by produceState(listening.associate { (s, _) -> s to s.periods }, listening.map { it.second.id }, changes) {
        value = withContext(Dispatchers.IO) { listening.associate { (s, p) -> s to PlayHistory.periods(ctx.env, s, p) } }
    }
    return offered
}

/** "Counts kept since 1 Jan 2027", under [p] chosen as the source; nothing while it has no copy. */
@Composable
internal fun PlayHistorySince(p: MusicProvider) {
    val ctx = LocalContext.current
    val changes by PlayHistory.changes.collectAsState()
    val since by produceState<LocalDate?>(null, p.id, changes) { value = withContext(Dispatchers.IO) { PlayHistory.since(ctx.env, p) } }
    since?.let {
        Text(stringResource(R.string.play_history_since, day(ctx, it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The switch with its line, and, while copies are kept, the button that deletes them once the person says yes. */
@Composable
internal fun PlayHistoryChoice() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store.get(ctx) }
    val data by store.state.collectAsState()
    val on = data.settings.playHistory
    val changes by PlayHistory.changes.collectAsState()
    val kept by produceState(0, changes) { value = withContext(Dispatchers.IO) { PlayHistory.count(ctx.env) } }
    var asking by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Switch) { v ->
                store.updateSettings { it.copy(playHistory = v) }
                scope.launch(Dispatchers.IO) { Scheduler.applyPlayHistory(ctx.applicationContext) }
            }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.play_history_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.play_history_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = on, onCheckedChange = null, colors = themedSwitchColors())
        }
        if (kept > 0) TextButton(onClick = { asking = true }) { Text(stringResource(R.string.play_history_delete)) }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.play_history_delete)) },
        text = { Text(stringResource(R.string.play_history_delete_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                scope.launch {
                    withContext(Dispatchers.IO) { PlayHistory.deleteAll(ctx.env) }
                    // The sheet covers the page's snackbar.
                    Toast.makeText(ctx, R.string.play_history_deleted, Toast.LENGTH_SHORT).show()
                }
            }) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
