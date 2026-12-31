package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.LibraryStars
import com.xlollx.songport.sync.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Copy stars for the whole library" (#102), from the File playlists screen: the stars of every
 * rated song in the files go to a server that takes ratings, with no playlist made there. It saves
 * the stars-only sync for that server ([LibraryStars]), the same one each time, starts it and hands
 * over to the Syncs tab ([onStarted]), where it runs, reports and is reviewed like any other sync.
 */
@Composable
fun LibraryStarsDialog(onDismiss: () -> Unit, onStarted: () -> Unit) {
    val ctx = LocalContext.current
    var targets by remember { mutableStateOf<List<MusicProvider>?>(null) }
    LaunchedEffect(Unit) { targets = withContext(Dispatchers.IO) { LibraryStars.targets(ctx.env, Connections.connected(ctx.env)) } }
    // Kept across a rotation, like every dialog: the server picked and the switch.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var computed by rememberSaveable { mutableStateOf(false) }
    var replace by rememberSaveable(picked) { mutableStateOf<Boolean?>(null) }
    val list = targets
    val chosen = list?.firstOrNull { it.id == picked } ?: list?.singleOrNull()
    // Asked again for the same server: its sync keeps the album-derived choice it had.
    LaunchedEffect(chosen?.id) { chosen?.let { p -> Store.get(ctx).job(LibraryStars.jobId(p.id))?.let { computed = it.copyComputedRatings } } }

    SheetDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.StarOutline, null) },
        title = { Text(stringResource(R.string.library_stars_title)) },
        intro = stringResource(R.string.library_stars_body),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    list == null -> Unit
                    list.isEmpty() -> Text(stringResource(R.string.library_stars_none), color = MaterialTheme.colorScheme.error)
                    else -> {
                        Text(stringResource(R.string.library_stars_to), style = MaterialTheme.typography.titleSmall)
                        list.forEach { p ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected = chosen?.id == p.id, role = Role.RadioButton) { picked = p.id },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = chosen?.id == p.id, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Text(p.label(ctx), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        SwitchRow(stringResource(R.string.editor_copy_computed_ratings), stringResource(R.string.editor_copy_computed_ratings_desc), computed) { computed = it }
                        chosen?.let { p -> StarsKept(Store.get(ctx).data, p, setOf(LibraryStars.jobId(p.id)), replace ?: RatingWriter.replaces(Store.get(ctx).data, p)) { replace = it } }
                    }
                }
            }
        },
        confirmButton = {
            MainButton(enabled = chosen != null, onClick = {
                val target = chosen ?: return@MainButton
                val store = Store.get(ctx)
                val job = LibraryStars.job(
                    store.job(LibraryStars.jobId(target.id)), target, computed,
                    name = ctx.getString(R.string.library_stars_sync_name),
                    sourceName = ctx.getString(R.string.library_stars_source),
                    targetName = ctx.getString(R.string.library_stars_target),
                )
                replace?.let { yes -> store.update { d -> RatingWriter.replaces(d, target, yes) } }
                store.upsertJob(job)
                Scheduler.runNow(ctx, job.id)
                onStarted()
            }) { Text(stringResource(R.string.library_stars_go)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
