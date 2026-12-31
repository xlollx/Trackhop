package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SongMarks
import com.xlollx.songport.sync.MarksCopy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The preview shown and the work under way, for as long as the app runs: the screen turned, it goes on. */
internal object MarksKept {
    var plan by mutableStateOf<MarksCopy.Plan?>(null)
    var done by mutableStateOf<MarksCopy.Done?>(null)
    var error by mutableStateOf<String?>(null)
    /** What is being done, in words; null = nothing. */
    var busy by mutableStateOf<String?>(null)
    fun clear() { plan = null; done = null; error = null }
}

private const val SHOWN = 200

/**
 * Tools › Stars and plays between servers ([MarksCopy]): from one home server to another, what to copy
 * and what happens to a song that has its own there; then the preview, and only from it the writing.
 */
@Composable
fun MarksPage(connected: List<MusicProvider>) {
    val ctx = LocalContext.current
    val kept = MarksKept
    val sources = remember(connected) { MarksCopy.sources(ctx.env, connected) }
    val targets = remember(connected) { MarksCopy.targets(ctx.env, connected) }
    var toId by rememberSaveable { mutableStateOf(kept.plan?.to ?: targets.firstOrNull { t -> sources.any { it.id != t.id } }?.id) }
    var fromId by rememberSaveable { mutableStateOf(kept.plan?.from ?: sources.firstOrNull { it.id != toId }?.id) }
    var stars by rememberSaveable { mutableStateOf(kept.plan?.choice?.stars ?: true) }
    var plays by rememberSaveable { mutableStateOf(kept.plan?.choice?.plays ?: false) }
    var rule by rememberSaveable { mutableStateOf(kept.plan?.choice?.rule ?: MarksCopy.Rule.KEEP) }
    Text(stringResource(R.string.marks_intro), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (!MarksCopy.offered(ctx.env, connected)) { Text(stringResource(R.string.marks_need_two)); return }
    val src = sources.firstOrNull { it.id == fromId }
    val dst = targets.firstOrNull { it.id == toId }
    val can = SongMarks.of(dst)
    val busy = kept.busy != null
    val choice = MarksCopy.Choice(stars && can?.setsStars == true, plays && can?.setsPlays == true, rule)

    fun work(block: suspend () -> Unit) {
        kept.error = null; kept.done = null; kept.busy = ctx.getString(R.string.loading)
        AppWork.scope.launch {
            try { withContext(Dispatchers.IO) { block() } } catch (e: CancellationException) { throw e } catch (e: Exception) { kept.error = e.userMessage(ctx) } finally { kept.busy = null }
        }
    }

    PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transfer_from), style = MaterialTheme.typography.titleSmall)
            ServicePicker(sources, fromId, { id ->
                if (busy) return@ServicePicker
                fromId = id; if (toId == id) toId = targets.firstOrNull { it.id != id }?.id
                kept.clear()
            })
            Text(stringResource(R.string.transfer_to), style = MaterialTheme.typography.titleSmall)
            ServicePicker(targets, toId, { id ->
                if (busy) return@ServicePicker
                toId = id; if (fromId == id) fromId = sources.firstOrNull { it.id != id }?.id
                kept.clear()
            })
            SwitchRow(stringResource(R.string.marks_stars), dst?.takeIf { can?.setsStars == true && can.starsUnseen }?.let { stringResource(R.string.marks_stars_unseen, it.label(ctx.env)) }, choice.stars, enabled = !busy && can?.setsStars == true) { stars = it; kept.clear() }
            SwitchRow(
                stringResource(R.string.marks_plays), dst?.takeIf { can?.setsPlays != true }?.let { stringResource(R.string.marks_no_plays, it.label(ctx.env)) },
                choice.plays, enabled = !busy && can?.setsPlays == true, modifier = Modifier.testTag("marks_plays"),
            ) { plays = it; kept.clear() }
            Text(stringResource(R.string.marks_own), style = MaterialTheme.typography.titleSmall)
            Column(Modifier.selectableGroup()) {
                for ((r, text) in listOf(MarksCopy.Rule.KEEP to R.string.marks_keep, MarksCopy.Rule.HIGHER to R.string.marks_higher, MarksCopy.Rule.REPLACE to R.string.marks_replace)) Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = rule == r, enabled = !busy, role = Role.RadioButton) { rule = r; kept.clear() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = rule == r, onClick = null, enabled = !busy)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
                }
            }
            val ready = !busy && src != null && dst != null && (choice.stars || choice.plays)
            val look = {
                kept.plan = null
                work { kept.plan = MarksCopy.plan(ctx.env, src!!, dst!!, choice) { p, n -> kept.busy = ctx.getString(R.string.marks_reading, p.label(ctx.env), n) } }
            }
            if (kept.plan == null) MainButton(onClick = look, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.marks_look)) }
            else OutlinedButton(onClick = look, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.marks_look)) }
        }
    }
    kept.busy?.let {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(it, style = MaterialTheme.typography.bodyMedium)
            WorkBar(null, Modifier.fillMaxWidth())
        }
    }
    kept.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val plan = kept.plan ?: return
    val name = Providers.byId(plan.to)?.label(ctx.env) ?: return
    kept.done?.let { d ->
        PageCard {
            Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.marks_done, name, d.written), style = MaterialTheme.typography.titleMedium)
                if (d.moved > 0) Text(stringResource(R.string.marks_done_moved, d.moved))
                if (d.failed > 0) Text(stringResource(R.string.marks_done_failed, d.failed, d.why.orEmpty()), color = MaterialTheme.colorScheme.error)
            }
        }
        return
    }
    PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (plan.changes.isEmpty()) stringResource(R.string.marks_none, name) else stringResource(R.string.marks_would, name, plan.changes.size), style = MaterialTheme.typography.titleMedium)
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            if (plan.same > 0) Text(stringResource(R.string.marks_same, plan.same), color = quiet)
            if (plan.kept > 0) Text(stringResource(R.string.marks_kept, name, plan.kept), color = quiet)
            plan.changes.take(SHOWN).forEach { c ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(c.target.toString(), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(if (c.what == MarksCopy.What.STARS) R.string.marks_line_stars else R.string.marks_line_plays, c.from, c.to), style = MaterialTheme.typography.bodyMedium, color = quiet)
                }
            }
            if (plan.changes.size > SHOWN) Text("+${plan.changes.size - SHOWN}", color = quiet)
            if (plan.changes.isNotEmpty()) MainButton(
                onClick = {
                    val to = targets.firstOrNull { it.id == plan.to } ?: return@MainButton
                    work { kept.done = MarksCopy.write(ctx.env, to, plan) { i, n -> kept.busy = ctx.getString(R.string.marks_writing, i, n) } }
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("marks_write"),
            ) { Text(stringResource(R.string.marks_write, name)) }
        }
    }
    if (plan.unsure.isNotEmpty()) Left(stringResource(R.string.marks_unsure, plan.unsure.size), plan.unsure.map { (a, b) -> stringResource(R.string.marks_maybe, a.toString(), b.toString()) })
    if (plan.missing.isNotEmpty()) Left(stringResource(R.string.marks_missing, name, plan.missing.size), plan.missing.map { it.toString() })
}

/** What is not written, and the songs it is about. */
@Composable
private fun Left(title: String, songs: List<String>) = PageCard {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        songs.take(SHOWN).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (songs.size > SHOWN) Text("+${songs.size - SHOWN}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
