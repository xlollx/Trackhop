package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.Notifications
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.PlaysAgain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The songs that did not play and play again: each with its question, yes or no, or the one line that says there is nothing to do. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.AgainRows(e: PlaylistNotices.Entry) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = Providers.byId(e.provider)
    val running by PutBacks.running.collectAsState()
    fun yes(pairs: List<PlaylistNotices.Pair>) { if (provider != null) PutBacks.again(ctx.applicationContext, provider, e, pairs) }
    fun no(pairs: List<PlaylistNotices.Pair>) {
        Notifications.againAnswered(ctx, e.provider, e.playlistId)
        scope.launch { withContext(Dispatchers.IO) { PlaysAgain.no(ctx.env, e.provider, e.playlistId, pairs.map { it.was.id }) } }
    }
    val (asked, plays) = e.pairs.partition(PlaysAgain::asks)
    if (asked.size > 1) {
        val busy = asked.any { PutBacks.key(e, it) in running }
        PrefBlock(indent = false) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = { yes(asked) }, Modifier.heightIn(min = 48.dp).testTag("again_yes_all_${e.id}"), enabled = provider != null && !busy) { Text(stringResource(R.string.again_yes_all)) }
                TextButton(onClick = { no(asked) }, Modifier.heightIn(min = 48.dp).testTag("again_no_all_${e.id}"), enabled = !busy) { Text(stringResource(R.string.again_no_all)) }
            }
        }
    }
    asked.forEach { p ->
        val busy = PutBacks.key(e, p) in running
        PrefBlock(indent = false) {
            Text(PlaysAgain.words(ctx.env, e, p), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
            PlaysAgain.version(ctx.env, p).let { if (it.isNotEmpty()) Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = { yes(listOf(p)) }, Modifier.heightIn(min = 48.dp).testTag("again_yes_${p.was.id}"), enabled = provider != null && !busy) {
                    if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.yes))
                }
                TextButton(onClick = { no(listOf(p)) }, Modifier.heightIn(min = 48.dp).testTag("again_no_${p.was.id}"), enabled = !busy) { Text(stringResource(R.string.no)) }
            }
        }
    }
    plays.forEach { p -> PrefBlock(indent = false) { Text(PlaysAgain.words(ctx.env, e, p), Modifier.padding(vertical = 6.dp).testTag("again_plays_${p.was.id}"), style = MaterialTheme.typography.bodyMedium) } }
    NoticeSongs(null, emptyList(), e.more('p'))
}

/** The switch of these questions, and the way back from a no. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.AgainSettings(on: Boolean, onChange: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    PrefSwitch(null, stringResource(R.string.again_switch), stringResource(R.string.again_switch_desc), on, onChange = onChange)
    val changes by PlaylistNotices.changes.collectAsState()
    val refused by produceState(0, changes) { value = withContext(Dispatchers.IO) { PlaysAgain.refused(ctx.env).size } }
    if (refused > 0) PrefBlock {
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.again_refused, refused), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { PlaysAgain.askAgain(ctx.env) } } }, Modifier.heightIn(min = 48.dp).testTag("again_ask")) { Text(stringResource(R.string.unplayable_fine_again)) }
        }
    }
}
