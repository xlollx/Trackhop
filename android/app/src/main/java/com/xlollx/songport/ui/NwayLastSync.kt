package com.xlollx.songport.ui

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.model.KeptOutSong
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.KeptOut
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayChanges
import com.xlollx.songport.shared.NwayHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What the last sync did, said until the next one: on the compact cards ("+1"), in a multi sync's figures
 * ("1 song added on 6 services"), on the rows of its page and in the sheets they open. Read from the run
 * history as it is kept (SyncReport's lists of songs); nothing here changes what a sync does.
 */

/** The colours of the songs that came and of those that went: the second one its own, neither a failure's red nor the sync's ink. */
@Composable internal fun addedTint(): Color = Tones.onSuccessContainer()
@Composable internal fun removedTint(): Color = Tones.warning()

internal fun plusSign(n: Int) = "+$n"
internal fun minusSign(n: Int) = "−$n"

@Composable private fun addedWords(n: Int, figure: String = "$n") = pluralStringResource(R.plurals.songs_added_n, n, figure)
@Composable private fun removedWords(n: Int, figure: String = "$n") = pluralStringResource(R.plurals.songs_removed_n, n, figure)
@Composable private fun notFoundWords(n: Int) = pluralStringResource(R.plurals.songs_not_found_n, n, "$n")

@Composable internal fun keptOutWords(n: Int) = pluralStringResource(R.plurals.songs_kept_out_n, n, "$n")

// ------------------------------------------------------------------ one run of a multi sync, in songs

/** What one run of a multi sync did, in songs and services ([NwayHistory.Spread]). */
internal data class RunSpreads(val added: NwayHistory.Spread, val removed: NwayHistory.Spread, val notFound: NwayHistory.Spread) {
    val changed: Boolean get() = added.songs > 0 || removed.songs > 0
}

/** The runs read with their songs' names, by their reports' ids: a card scrolled back in does not count them again. Main thread only. */
private val counted = object : LinkedHashMap<String, RunSpreads>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RunSpreads>) = size > 60
}

/** [RunSpreads] of [batch]: from its figures at once, then with the services' songs told apart by name (off the main thread). */
@Composable
internal fun rememberSpreads(batch: List<SyncReport>, members: List<Nway.Member>): RunSpreads {
    val ctx = LocalContext.current
    val key = remember(batch, members) { batch.joinToString(",") { "${it.id}:${it.added}:${it.removed}:${it.unmatched.size}" } + "|" + members.joinToString(",") { it.down.id } }
    var now by remember(key) {
        mutableStateOf(counted[key] ?: RunSpreads(
            NwayHistory.quickSpread(batch, members, NwayChanges.Kind.ADDED), NwayHistory.quickSpread(batch, members, NwayChanges.Kind.REMOVED),
            NwayHistory.notFound(batch, members),
        ))
    }
    LaunchedEffect(key) {
        if (key in counted) return@LaunchedEffect
        val d = Store.get(ctx).data
        val read = if (now.added.services < 2 && now.removed.services < 2) now else withContext(Dispatchers.Default) {
            now.copy(added = NwayHistory.spread(d, batch, members, NwayChanges.Kind.ADDED), removed = NwayHistory.spread(d, batch, members, NwayChanges.Kind.REMOVED))
        }
        onMain { counted[key] = read; now = read }
    }
    return now
}

/** "+1 song added on 6 services", its figure strong and in [tint]. */
@Composable
internal fun addedSpread(s: NwayHistory.Spread, tint: Color): AnnotatedString =
    figured(addedWords(s.songs, plusSign(s.songs)) + " " + pluralStringResource(R.plurals.on_services_n, s.services, s.services), plusSign(s.songs), tint)

@Composable
internal fun removedSpread(s: NwayHistory.Spread, tint: Color): AnnotatedString =
    figured(removedWords(s.songs, minusSign(s.songs)) + " " + pluralStringResource(R.plurals.from_services_n, s.services, s.services), minusSign(s.songs), tint)

@Composable
internal fun notFoundSpread(s: NwayHistory.Spread, tint: Color): AnnotatedString =
    figured(notFoundWords(s.songs) + " " + pluralStringResource(R.plurals.on_services_n, s.services, s.services), "${s.songs}", tint)

private fun figured(text: String, figure: String, tint: Color): AnnotatedString = buildAnnotatedString {
    append(text)
    val at = text.indexOf(figure)
    if (at >= 0) addStyle(SpanStyle(color = tint, fontWeight = FontWeight.SemiBold), at, at + figure.length)
}

/** A run in one sentence: its songs and services, or that nothing changed. */
@Composable
private fun runWords(s: RunSpreads): AnnotatedString {
    val parts = listOfNotNull(
        if (s.added.songs > 0) addedSpread(s.added, addedTint()) else null,
        if (s.removed.songs > 0) removedSpread(s.removed, removedTint()) else null,
        if (s.notFound.songs > 0) notFoundSpread(s.notFound, MaterialTheme.colorScheme.onSurface) else null,
    )
    return joined(parts.ifEmpty { listOf(AnnotatedString(stringResource(R.string.nway_last_no_changes))) })
}

private fun joined(parts: List<AnnotatedString>): AnnotatedString = buildAnnotatedString { parts.forEachIndexed { i, p -> if (i > 0) append(" · "); append(p) } }

/** "Today, 8:41 AM", "Wednesday…": when a run started. */
@Composable
internal fun runWhen(at: Long): String =
    DateUtils.getRelativeDateTimeString(LocalContext.current, at, DateUtils.DAY_IN_MILLIS, 2 * DateUtils.DAY_IN_MILLIS, 0).toString()

// ------------------------------------------------------------------ the compact cards

/** What the last run changed, for a card with no figures: songs, each counted once. */
internal data class LastChange(val added: Int, val removed: Int)

/** [LastChange] of a card's last run: the group's last run ([batch]), or a sync's own [report]; null when it changed nothing. */
@Composable
internal fun lastChange(report: SyncReport?, batch: List<SyncReport>?, members: List<Nway.Member>?): LastChange? {
    val c = if (batch != null && members != null) rememberSpreads(batch, members).let { LastChange(it.added.songs, it.removed.songs) }
        else report?.takeIf { !it.partial }?.let { LastChange(it.added, it.removed) }
    return c?.takeIf { it.added > 0 || it.removed > 0 }
}

/** For the UI tests: what the last run changed, on a compact card. */
internal const val LAST_CHANGE_TAG = "last-change"

/** " · +1 −2" after a compact card's state; a screen reader hears "1 song added, 2 songs removed". */
@Composable
internal fun LastChangeText(c: LastChange, ink: Color, style: TextStyle, after: Boolean = true) {
    val said = listOfNotNull(if (c.added > 0) addedWords(c.added) else null, if (c.removed > 0) removedWords(c.removed) else null).joinToString(", ")
    val gone = removedTint()
    Text(
        buildAnnotatedString {
            if (after) append(" · ")
            if (c.added > 0) withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) { append(plusSign(c.added)) }
            if (c.added > 0 && c.removed > 0) append(" ")
            if (c.removed > 0) withStyle(SpanStyle(color = gone, fontWeight = FontWeight.Bold)) { append(minusSign(c.removed)) }
        },
        style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
        modifier = Modifier.testTag(LAST_CHANGE_TAG).semantics { contentDescription = said },
    )
}

// ------------------------------------------------------------------ the group's page

/** For the UI tests: the last run in the head of the group's page, the rows of what needs the person, and the chips of the last runs. */
internal const val GROUP_LAST_TAG = "group-last"
internal const val GROUP_RUN_CHIP_TAG = "group-run-chip"
internal fun groupNeedTag(what: String, provider: String) = "group-need-$what:$provider"

/** The last run in the head of the page: when, and its songs; a tap opens them. */
@Composable
internal fun GroupLastRun(batch: List<SyncReport>, members: List<Nway.Member>, onOpen: () -> Unit) {
    val r = remember(batch) { NwayHistory.sum(batch) }
    val spreads = rememberSpreads(batch, members)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).testTag(GROUP_LAST_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val at = runWhen(r.startedEpoch)
        val words = runWords(spreads)
        val failed = if (r.ok) null else stringResource(if (r.offline) R.string.pill_stopped_offline else R.string.pill_error)
        Text(
            joined(listOfNotNull(AnnotatedString(at, SpanStyle(fontWeight = FontWeight.SemiBold)), failed?.let { AnnotatedString(it, SpanStyle(color = MaterialTheme.colorScheme.error)) }, words.takeIf { failed == null || spreads.changed })),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
        )
        Icon(Icons.Filled.ExpandMore, null, Modifier.padding(start = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One thing that waits for the person: the service, what it is, why ([notes]) and the button that settles it; with large text the button goes under. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupNeed(m: Nway.Member, what: String, error: Boolean, notes: List<String>, button: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    val act: @Composable (Modifier) -> Unit = { mod -> FilledTonalButton(onClick = onClick, modifier = mod.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { Text(button) } }
    Column(modifier.groupedHairline(56.dp).fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceLogo(Providers.byId(m.playlist.provider), 28.dp, ring = accountRing(m.playlist.provider))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(nwayMember(m), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(what, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else Tones.warning())
                }
                notes.forEach { Text(it, Modifier.padding(top = 2.dp).testTag(GROUP_WAITS_TAG), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (!large) { Spacer(Modifier.width(10.dp)); act(Modifier) }
        }
        if (large) act(Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

/** The one mark of a service at rest: up to date, changed by the last run, waiting for something, failed. */
internal fun groupMark(status: CardStatus, part: NwayHistory.Part?): Pair<ImageVector, Tone> = when (status) {
    CardStatus.ERROR -> Icons.Filled.Warning to Tone.Error
    CardStatus.HELD_BACK, CardStatus.TO_CONFIRM, CardStatus.INCOMPLETE, CardStatus.NOT_ADDED, CardStatus.NOT_FOUND, CardStatus.TO_CHECK -> Icons.Filled.Warning to Tone.Warning
    CardStatus.OK, CardStatus.EMPTY_SOURCE -> when {
        part == null || !part.changed -> Icons.Filled.CheckCircle to Tone.Ok
        part.added > 0 -> Icons.Filled.Add to Tone.Accent
        else -> Icons.Filled.Remove to Tone.Accent
    }
    else -> Icons.Filled.Info to Tone.Neutral
}

/** "+1 song added · −2 songs removed" of one service, in their colours; null when its last run changed nothing. */
@Composable
internal fun partWords(p: NwayHistory.Part?): AnnotatedString? = if (p?.changed != true) null else joined(listOfNotNull(
    if (p.added > 0) AnnotatedString(addedWords(p.added, plusSign(p.added)), SpanStyle(color = addedTint(), fontWeight = FontWeight.SemiBold)) else null,
    if (p.removed > 0) AnnotatedString(removedWords(p.removed, minusSign(p.removed)), SpanStyle(color = removedTint(), fontWeight = FontWeight.SemiBold)) else null,
))

/**
 * A service of the group on its page: its name (with its account), the playlist's name where it is another
 * than the group's, then its [mark] (none while it runs) and its state. The text is as long as it must be.
 */
@Composable
internal fun GroupServiceRow(
    m: Nway.Member, groupName: String, mark: Pair<ImageVector, Tone>?, state: AnnotatedString, modifier: Modifier = Modifier,
    onClick: (() -> Unit)?, trailing: @Composable () -> Unit,
) {
    val p = Providers.byId(m.playlist.provider)
    Row(
        modifier.groupedHairline(68.dp).fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ServiceLogo(p, 36.dp, ring = accountRing(p?.id))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(nwayService(m.playlist.provider), style = MaterialTheme.typography.bodyLarge)
            val name = playlistDisplayName(m.playlist.playlistId, m.playlist.playlistName, p?.serviceId)
            if (name.isNotBlank() && !name.trim().equals(groupName.trim(), ignoreCase = true)) Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mark != null) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(toneBackground(mark.second)), contentAlignment = Alignment.Center) {
                        Icon(mark.first, null, Modifier.size(12.dp), tint = toneContent(mark.second))
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(state, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

/** The last runs of the group, the newest first: what each changed and its day; a tap opens it. They scroll sideways where the text is large. */
@Composable
internal fun GroupRunChips(batches: List<List<SyncReport>>, members: List<Nway.Member>, onOpen: (List<SyncReport>) -> Unit) {
    val ctx = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val each = ((maxWidth - gap * (NwayHistory.PARTS - 1)) / NwayHistory.PARTS)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (batch in batches) {
                val r = remember(batch) { NwayHistory.sum(batch) }
                val s = rememberSpreads(batch, members)
                val whole = runWhen(r.startedEpoch) + ", " + (if (r.ok) "" else stringResource(R.string.pill_error) + ", ") + runWords(s).text
                val day = DateUtils.formatDateTime(ctx, r.startedEpoch, if (DateUtils.isToday(r.startedEpoch)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_NO_YEAR)
                Surface(
                    onClick = { onOpen(batch) }, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.widthIn(min = each).heightIn(min = 56.dp).testTag(GROUP_RUN_CHIP_TAG).semantics { contentDescription = whole },
                ) {
                    Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp).clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            !r.ok -> Icon(Icons.Filled.Warning, null, Modifier.size(20.dp), tint = if (r.offline) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                            s.changed -> LastChangeText(LastChange(s.added.songs, s.removed.songs), addedTint(), MaterialTheme.typography.labelLarge, after = false)
                            else -> Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ the sheets

/** A titled list of songs in a sheet; [total] when more were counted than named. */
private class Songs(
    val title: String, val tint: Color, val lines: List<String>, val total: Int, val notes: List<String> = emptyList(),
    /** For the songs an earlier choice keeps out, those songs: each with that choice and the way back. */
    val kept: List<KeptOutSong> = emptyList(),
)

/** What the sheet can do with the songs kept out: those the choice [still] keeps out (null until read), and [letIn] by the song's id. */
private class LetIn(val service: String, val still: Set<String>?, val letIn: (String) -> Unit)

/** How many songs of a list show at first: a longer one opens whole with "Show all". */
private const val LIST_FIRST = 20

@Composable
private fun songsOf(p: NwayHistory.Part): List<Songs> {
    val plain = MaterialTheme.colorScheme.onSurface
    return listOfNotNull(
        if (p.added > 0) Songs(addedWords(p.added, plusSign(p.added)), addedTint(), p.addedTracks.map { it.toString() }, p.added) else null,
        if (p.removed > 0) Songs(removedWords(p.removed, minusSign(p.removed)), removedTint(), p.removedTracks.map { it.toString() }, p.removed) else null,
        if (p.notFound.isNotEmpty()) Songs(notFoundWords(p.notFound.size), plain, p.notFound, p.notFound.size) else null,
        if (p.refused.isNotEmpty()) Songs(stringResource(R.string.pill_refused_count, p.refused.size), plain, p.refused.map { (t, why) -> if (why.isBlank()) "$t" else "$t: $why" }, p.refused.size) else null,
        if (p.waiting.isNotEmpty()) Songs(stringResource(R.string.pill_not_added, p.waiting.size), plain, p.waiting, p.waiting.size) else null,
        // The songs themselves are in the preview: here, that they wait and why.
        if (p.held > 0 || p.heldWhy.isNotEmpty()) Songs(stringResource(R.string.pill_held_back) + if (p.held > 0) ": ${p.held}" else "", plain, emptyList(), 0, p.heldWhy) else null,
        if (p.keptOut > 0) Songs(keptOutWords(p.keptOut), plain, p.keptOutSongs.map { it.track.toString() }, p.keptOut, kept = p.keptOutSongs) else null,
        if (p.notes.isNotEmpty()) Songs(stringResource(R.string.log_notes_title), plain, emptyList(), 0, p.notes) else null,
    )
}

private fun LazyListScope.songs(sections: List<Songs>, error: String?, quiet: Boolean, whole: Set<String>, run: String, back: LetIn? = null, onWhole: (String) -> Unit) {
    if (error != null) item { Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
    if (quiet) item { Text(stringResource(R.string.nway_last_nothing), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
    for (s in sections) {
        item { Text(s.title, style = MaterialTheme.typography.titleSmall, color = s.tint, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() }) }
        val key = run + "|" + s.title
        val shown = if (s.lines.size <= LIST_FIRST || key in whole) s.lines.size else LIST_FIRST
        if (back != null && s.kept.isNotEmpty()) item { Text(stringResource(R.string.kept_out_note, back.service), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp)) }
        items(shown) { i -> if (s.kept.isNotEmpty()) KeptOutRow(s.kept[i], back) else Text(s.lines[i], style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp)) }
        if (shown < s.lines.size) item {
            TextButton(onClick = { onWhole(key) }, modifier = Modifier.heightIn(min = 48.dp).testTag(NWAY_SHOW_ALL_TAG), contentPadding = PaddingValues(horizontal = 0.dp)) { Text(stringResource(R.string.chooser_show_all, s.lines.size)) }
        }
        items(s.notes.size) { i -> Text(s.notes[i], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // A run from before the lists were kept has its number alone; a long one names its first songs.
        if (s.total > s.lines.size && shown == s.lines.size) item {
            Text(
                if (s.lines.isEmpty()) stringResource(R.string.stat_list_unavailable) else stringResource(R.string.stat_list_more, s.total - s.lines.size),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A song an earlier choice keeps out: its name, that choice in the app's words, and the way back while the choice stands ([back]: the last run's list). */
@Composable
private fun KeptOutRow(k: KeptOutSong, back: LetIn?) {
    val out = back?.still?.let { k.track.id in it }
    val large = LocalDensity.current.fontScale > 1.3f
    val act: @Composable () -> Unit = {
        val again = stringResource(R.string.kept_out_let_in)
        TextButton(onClick = { back?.letIn?.invoke(k.track.id) }, modifier = Modifier.heightIn(min = 48.dp).testTag(NWAY_LET_IN_TAG).semantics { contentDescription = again + ": " + k.track }) { Text(again) }
    }
    Column(Modifier.testTag(NWAY_KEPT_OUT_TAG)) {
        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(k.track.toString(), style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (out == false) stringResource(R.string.kept_out_done) else k.service?.let { stringResource(R.string.kept_out_from, nwayService(it)) } ?: stringResource(R.string.saved_matches_tag_ignored),
                    style = MaterialTheme.typography.bodySmall, color = if (out == false) addedTint() else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (out == true && !large) act()
        }
        if (out == true && large) act()
    }
}

/** For the UI tests: a song kept out, its way back, and the rest of a long list. */
internal const val NWAY_KEPT_OUT_TAG = "nway-kept-out"
internal const val NWAY_LET_IN_TAG = "nway-let-in"
internal const val NWAY_SHOW_ALL_TAG = "nway-show-all"

/** For the UI tests: the sheet of a service, and an earlier run in it. */
internal const val NWAY_LAST_SHEET_TAG = "nway-last-sheet"
internal const val NWAY_LAST_BEFORE_TAG = "nway-last-before"

/** "What the last sync did here": the songs added to and removed from [m]'s playlist, those not found or waiting, and the runs before, each opening the same way. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NwayLastSheet(
    m: Nway.Member, parts: List<NwayHistory.Part>,
    /** Opened for the songs kept out: their list comes first. */
    keptOutFirst: Boolean = false, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by Store.get(ctx).state.collectAsState()
    val listed = parts.map { songsOf(it) }.mapIndexed { i, l -> if (i == 0 && keptOutFirst) l.sortedBy { it.kept.isEmpty() } else l }
    val last = parts.firstOrNull()
    // Read again as the choices change, here or elsewhere.
    val still by produceState<Set<String>?>(null, last?.id, data.ignoredTracks, data.jobs, data.matchCache) {
        value = if (last == null || last.keptOutSongs.isEmpty()) null else withContext(Dispatchers.Default) { KeptOut.still(ctx.env, m, last.keptOutSongs.map { it.track.id }) }
    }
    val back = LetIn(nwayService(m.playlist.provider), still) { id -> scope.launch(Dispatchers.Default) { KeptOut.letIn(ctx.env, m, id) } }
    var whole by rememberSaveable(stateSaver = listSaver<Set<String>, String>({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet()) }
    fun error(p: NwayHistory.Part) = p.failed?.let { userText(ctx, it.error) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().testTag(NWAY_LAST_SHEET_TAG), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ServiceLogo(Providers.byId(m.playlist.provider), 40.dp, ring = accountRing(m.playlist.provider))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        WholeWords(stringResource(R.string.nway_last_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                        Text(
                            listOf(nwayService(m.playlist.provider), playlistDisplayName(m.playlist.playlistId, m.playlist.playlistName, Providers.byId(m.playlist.provider)?.serviceId)).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        parts.firstOrNull()?.let { Text(formatDate(it.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            last?.let { songs(listed.first(), error(it), it.quiet, whole, it.id, back) { k -> whole = whole + k } }
            if (last?.changed == true) item(key = "undo") { UndoRunButton(last.down, m.down, Modifier.padding(top = 8.dp)) }
            if (parts.size > 1) item {
                Text(stringResource(R.string.nway_last_before), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() })
            }
            parts.forEachIndexed { i, p ->
                if (i == 0) return@forEachIndexed
                val isOpen = open == p.id
                item(key = p.id) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable { open = if (isOpen) null else p.id }.testTag(NWAY_LAST_BEFORE_TAG),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(formatDate(p.at), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (p.failed != null) AnnotatedString(stringResource(R.string.pill_error)) else partWords(p) ?: AnnotatedString(stringResource(R.string.nway_last_no_changes)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (isOpen) {
                    songs(listed[i], error(p), p.quiet, whole, p.id) { k -> whole = whole + k }
                    if (p.changed) item(key = "undo-" + p.id) { UndoRunButton(p.down, m.down, Modifier.padding(top = 8.dp)) }
                }
            }
        }
    }
}

/** One run of the whole group: its songs, each once with the services it changed on, those not found, and what went wrong where. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupRunSheet(batch: List<SyncReport>, members: List<Nway.Member>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val data by Store.get(ctx).state.collectAsState()
    val byId = remember(members) { members.associateBy { it.down.id } }
    val targets = remember(members) { members.drop(1).map { it.down.id } }
    val changed = remember(batch, members, data.matchCache) {
        NwayChanges.Kind.entries.associateWith { NwayChanges.group(NwayChanges.changes(data, batch, members, it), members.map { m -> m.down.id }) }
    }
    val spreads = rememberSpreads(batch, members)
    val r = remember(batch) { NwayHistory.sum(batch) }
    val missing = remember(batch) { batch.filter { it.jobId in byId }.flatMap { rep -> rep.unmatched.map { it to rep.jobId } }.groupBy({ it.first }, { it.second }) }
    val failed = remember(batch, members) { members.mapNotNull { m -> NwayHistory.parts(listOf(batch), m).firstOrNull()?.failed?.let { m to it } } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            item { Text(runWhen(r.startedEpoch), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) }
            items(failed.size) { i -> val (m, rep) = failed[i]; Text(nwayMember(m) + ": " + (userText(ctx, rep.error) ?: stringResource(R.string.pill_error)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
            if (!spreads.changed && spreads.notFound.songs == 0 && failed.isEmpty()) item { Text(stringResource(R.string.nway_last_no_changes), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
            for ((kind, list) in changed) {
                val added = kind == NwayChanges.Kind.ADDED
                val s = if (added) spreads.added else spreads.removed
                if (s.songs == 0) continue
                item { Text(if (added) addedSpread(s, addedTint()) else removedSpread(s, removedTint()), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp).semantics { heading() }) }
                items(list.size) { i -> GroupChangeRow(list[i], added, byId, targets) }
                if (s.songs > list.size) item {
                    Text(if (list.isEmpty()) stringResource(R.string.stat_list_unavailable) else stringResource(R.string.stat_list_more, s.songs - list.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (missing.isNotEmpty()) {
                item { Text(notFoundSpread(spreads.notFound, MaterialTheme.colorScheme.onSurface), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp).semantics { heading() }) }
                val songs = missing.entries.toList()
                items(songs.size) { i ->
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text(songs[i].key, style = MaterialTheme.typography.bodyMedium)
                        Text(songs[i].value.distinct().mapNotNull { byId[it] }.map { nwayMember(it) }.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
