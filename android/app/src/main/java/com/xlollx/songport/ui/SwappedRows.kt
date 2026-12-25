package com.xlollx.songport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PlaylistNotices
import com.xlollx.songport.sync.SongSwaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The songs a service put in the place of the ones that were chosen: then and now side by side, and the two answers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.SwappedRows(e: PlaylistNotices.Entry, @Suppress("UNUSED_PARAMETER") snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = Providers.byId(e.provider)
    val running by PutBacks.running.collectAsState()
    // What a person cannot be told for sure comes last.
    e.pairs.sortedBy { it.why == SongSwaps.UNSURE }.forEach { p ->
        val busy = PutBacks.key(e, p) in running
        PrefBlock(indent = false) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Version(stringResource(R.string.notices_yours), p.was, p.now, Modifier.weight(1f).fillMaxHeight())
                Version(stringResource(R.string.notices_today), p.now, p.was, Modifier.weight(1f).fillMaxHeight())
            }
            if (p.why == SongSwaps.UNSURE) Text(
                stringResource(R.string.notices_unsure, provider?.label(ctx.env) ?: e.provider),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (provider != null && provider.canWrite) FilledTonalButton(
                    onClick = { PutBacks.start(ctx.applicationContext, provider, e, p) }, Modifier.heightIn(min = 48.dp).testTag("swap_back_${p.was.id}"), enabled = !busy,
                ) {
                    if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.notices_put_back))
                }
                TextButton(
                    onClick = { scope.launch { withContext(Dispatchers.IO) { SongSwaps.accept(ctx.env, e.provider, e.playlistId, p) } } },
                    Modifier.heightIn(min = 48.dp).testTag("swap_fine_${p.was.id}"), enabled = !busy,
                ) { Text(stringResource(R.string.notices_fine)) }
            }
        }
    }
    NoticeSongs(null, emptyList(), e.more('p'))
}

/** One of the two versions; what the [other] has otherwise is in bold. */
@Composable
private fun Version(head: String, t: Track, other: Track, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.Start,
    ) {
        @Composable
        fun line(text: String, theirs: String, main: Boolean = false) {
            if (text.isNotBlank()) Text(
                text, style = if (main) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall, fontWeight = if (text != theirs) FontWeight.Bold else FontWeight.Normal,
                color = if (main || text != theirs) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(head, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        line(t.title, other.title, main = true)
        line(t.artistLine, other.artistLine)
        line(t.album, other.album)
        line(facts(t), facts(other))
    }
}

/** "3:42 · explicit": the length, and which version it is where the service says. */
@Composable
private fun facts(t: Track): String = listOfNotNull(
    if (t.durationMs > 0) SongSwaps.length(t) else null,
    when (Matcher.explicitOf(t)) { true -> stringResource(R.string.notices_explicit); false -> stringResource(R.string.notices_clean); null -> null },
).joinToString(" · ")
