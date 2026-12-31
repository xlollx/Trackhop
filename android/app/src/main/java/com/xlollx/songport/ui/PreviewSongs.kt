package com.xlollx.songport.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.KeptOutSong
import com.xlollx.songport.model.MatchReview
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncPlan
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.KeptOut
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** For the UI tests: a count of the preview that opens its songs, the sheet, and what can be said of a song there. */
internal const val PREVIEW_WHICH_TAG = "preview-which"
internal const val PREVIEW_SONGS_TAG = "preview-songs"
internal const val PREVIEW_SONG_ACT_TAG = "preview-song-act"

/** A note of the preview that opens the songs it counts. */
@Composable
internal fun WhichNote(text: String, onClick: () -> Unit) = PageNote(
    text,
    Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.show_details), onClick = onClick).testTag(PREVIEW_WHICH_TAG),
    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
)

/** The songs behind "N ignored": what keeps each one out, and the way back. Nothing is written to a playlist here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IgnoredSheet(job: SyncJob, plan: SyncPlan, onChosen: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by Store.get(ctx).state.collectAsState()
    val still by produceState<Set<String>?>(null, plan, data.ignoredTracks, data.jobs, data.matchCache) {
        value = withContext(Dispatchers.Default) { KeptOut.still(ctx.env, job, plan.keptOut.map { it.track.id }) }
    }
    val from = nwayService(job.source.provider); val to = nwayService(job.target.provider)
    val here = remember(data.jobs) { (data.jobs.firstOrNull { it.id == job.id } ?: job).ignoredSourceIds.toSet() }
    @Composable fun why(k: KeptOutSong) = k.service?.let { stringResource(R.string.kept_out_from, nwayService(it)) }
        ?: if (k.track.id in here) stringResource(R.string.preview_ignored_here) else stringResource(R.string.preview_ignored_between, from, to)
    Sheet(stringResource(R.string.preview_ignored, plan.ignored), stringResource(R.string.kept_out_note, to), onDismiss) {
        items(plan.keptOut.size) { i ->
            val k = plan.keptOut[i]
            val out = still?.let { k.track.id in it }
            SongRow(k.track, if (out == false) stringResource(R.string.kept_out_done) else why(k), done = out == false, act = stringResource(R.string.kept_out_let_in).takeIf { out == true }) {
                scope.launch(Dispatchers.Default) { KeptOut.letIn(ctx.env, job, k.track.id) }
                onChosen()
            }
        }
        if (plan.ignored > plan.keptOut.size) item { More(plan.ignored - plan.keptOut.size) }
    }
}

/** The songs of the source that the target holds as one, each to be told apart from it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharingSheet(job: SyncJob, plan: SyncPlan, engine: SyncEngine, onChosen: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val store = Store.get(ctx)
    val data by store.state.collectAsState()
    val service = nwayService(job.target.provider)
    var asking by remember { mutableStateOf<MatchReview?>(null) }
    fun apart(r: MatchReview) { engine.twoSongs(job, listOf(r)); onChosen() }
    asking?.let { r -> TwoSongsAsk(r.source, r.chosen, engine.copiesBetween(job), { asking = null }) { asking = null; apart(r) } }
    Sheet(stringResource(R.string.preview_same_title, service), stringResource(R.string.preview_same_body, service), onDismiss) {
        plan.sharing.forEach { s ->
            if (s.target.title.isNotBlank()) item {
                Text(s.target.toString(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp).semantics { heading() })
            }
            items(s.sources.size) { i ->
                val t = s.sources[i]
                val two = remember(data.twoSongs, t.id) { store.areTwoSongs(job.source.provider, t.id, job.target.provider, s.target.id) }
                SongRow(t, if (two) stringResource(R.string.preview_not_same_done) else t.album, done = two, act = stringResource(R.string.preview_not_same).takeIf { !two }) {
                    // An exact copy may then take a song off: said first, as in the review.
                    MatchReview(t, s.target, 0.0).let { if (engine.copiesBetween(job).isNotEmpty()) asking = it else apart(it) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(title: String, body: String, onDismiss: () -> Unit, rows: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().testTag(PREVIEW_SONGS_TAG), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            item {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
            rows()
        }
    }

@Composable
private fun More(n: Int) = Text(stringResource(R.string.stat_list_more, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A song, what is known of it, and what can be said of it: below it with a large font. */
@Composable
private fun SongRow(t: Track, sub: String, done: Boolean, act: String?, onAct: () -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    val button: @Composable () -> Unit = {
        if (act != null) TextButton(onClick = onAct, modifier = Modifier.heightIn(min = 48.dp).testTag(PREVIEW_SONG_ACT_TAG).semantics { contentDescription = "$act: $t" }) { Text(act) }
    }
    Column {
        Row(Modifier.heightIn(min = 48.dp).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.toString(), style = MaterialTheme.typography.bodyMedium)
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = if (done) addedTint() else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!large) button()
        }
        if (large) button()
    }
}
