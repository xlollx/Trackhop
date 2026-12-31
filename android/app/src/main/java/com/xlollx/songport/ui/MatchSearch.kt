package com.xlollx.songport.ui

import androidx.compose.runtime.saveable.rememberSaveable
import com.xlollx.songport.providers.*
import android.net.Uri
import android.content.Intent
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.ai.AiClient
import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.MatchExplain
import com.xlollx.songport.sync.SongParts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Riga compatta "titolo · artista · album · durata" di un brano. */
@Composable
fun TrackLine(
    t: Track, modifier: Modifier = Modifier, emphasis: Boolean = false, tag: String? = null,
    /** A line under the song: why it is not, or may not be, the one looked for. */
    note: String? = null,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.title, style = if (emphasis) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
            if (tag != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.extraSmall).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            listOfNotNull(t.artistLine.ifBlank { null }, t.album.ifBlank { null }, Durations.format(t.durationMs).ifBlank { null }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (note != null) Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
    }
}

/** The reasons of a result or a match, in the user's language, one after the other; null when there is none. */
@Composable
fun reasonsText(notes: List<MatchExplain.Note>): String? = notes.map { reasonText(it) }.takeIf { it.isNotEmpty() }?.joinToString(" · ")

@Composable
private fun reasonText(note: MatchExplain.Note): String {
    val (_, words) = MatchExplain.text(note)
    val named = words.isNotEmpty()
    val text = when (note.reason) {
        MatchExplain.Reason.SAME_ISRC -> R.string.why_reason_same_isrc
        MatchExplain.Reason.SAME_RECORDING -> R.string.why_reason_same_recording
        MatchExplain.Reason.OTHER_TITLE -> R.string.why_reason_other_title
        MatchExplain.Reason.OTHER_ARTIST -> if (named) R.string.why_reason_artist_named else R.string.why_reason_other_artist
        MatchExplain.Reason.LENGTH -> R.string.why_reason_length
        MatchExplain.Reason.VERSION -> if (named) R.string.why_reason_version_named else R.string.why_reason_version
        MatchExplain.Reason.ALBUM -> R.string.why_reason_album
        MatchExplain.Reason.PLAIN_SONG -> R.string.why_reason_plain_song
        MatchExplain.Reason.OTHER_PIECE -> R.string.why_reason_other_piece
        MatchExplain.Reason.MORE_WORDS -> R.string.why_reason_more_words
        MatchExplain.Reason.ONE_WORD -> R.string.why_reason_one_word
        MatchExplain.Reason.HELD -> if (named) R.string.why_reason_held_for else R.string.why_reason_held
        MatchExplain.Reason.LENGTH_FORGIVEN -> R.string.why_reason_length_forgiven
        MatchExplain.Reason.ARTIST_FORGIVEN -> R.string.why_reason_artist_forgiven
        MatchExplain.Reason.WORD_FORGIVEN -> R.string.why_reason_word_forgiven
    }
    return stringResource(text, *words.toTypedArray())
}

/**
 * Campo di ricerca sulla destinazione con elenco dei candidati e pulsante "Aggiungi"/"Usa questo".
 * Riusato dalla revisione degli abbinamenti (prima e dopo la sync) e dai brani non trovati.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MatchSearch(
    initialQuery: String,
    targetName: String,
    pickLabel: String,
    search: suspend (String) -> TargetSearch,
    onPick: suspend (Track) -> Unit,
    onError: (String) -> Unit,
    autoSearch: Boolean = false,
    webSearchUrl: ((String) -> String?)? = null,
    /** A candidate's address on the target service, to listen to it before picking it (#31); null = no button. */
    openTrack: ((Track) -> String?)? = null,
    extraActions: @Composable (busy: Boolean) -> Unit = {},
    /** The user's AI, when configured: looks at the candidates and says which one it is, or how else to search. */
    askAi: (suspend (List<Track>) -> AiClient.Suggestion)? = null,
    /** A pick for the same song is being made elsewhere (the caller's other list): no second one meanwhile. */
    pickBusy: Boolean = false,
    /** The song may be several tracks there: each result has a box, and the ticked ones, in their order, are used as one song. Null: not offered. */
    onPickSeveral: (suspend (List<Track>) -> Unit)? = null,
    /** How long the song is, to compare with the ticked ones together; 0: not known. */
    songMs: Long = 0,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var candidates by remember { mutableStateOf<TargetSearch?>(null) }
    var busy by remember { mutableStateOf(false) }
    var aiNote by remember { mutableStateOf<String?>(null) }
    var aiPick by remember { mutableStateOf<String?>(null) }
    // Kept from one search to the next: each part of a song is often found by its own title.
    var ticked by remember { mutableStateOf(emptyList<Track>()) }
    // Aperto per sistemare un brano: la prima ricerca parte da sola, un tocco in meno per ogni brano.
    LaunchedEffect(Unit) {
        if (autoSearch && candidates == null && query.isNotBlank()) {
            busy = true
            candidates = try { search(query) } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e.message ?: ""); TargetSearch(emptyList()) }
            busy = false
        }
    }

    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true, enabled = !busy,
        label = { Text(stringResource(R.string.unmatched_search_hint, targetName)) },
        supportingText = { Text(stringResource(R.string.unmatched_search_help)) },
        modifier = Modifier.fillMaxWidth(),
    )
    fun runSearch() {
        busy = true
        scope.launch {
            candidates = try { search(query) } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e.message ?: ""); TargetSearch(emptyList()) }
            busy = false
        }
    }
    // Find it by hand: the service's own search opens (in its app when installed), the user copies the
    // track's link there and comes back to paste it.
    FlowRow(modifier = Modifier.fillMaxWidth()) {
        if (webSearchUrl != null) {
            TextButton(enabled = !busy, onClick = {
                val q = query.trim().takeIf { it.isNotEmpty() && !it.contains("://") } ?: initialQuery
                webSearchUrl(q)?.let { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onFailure { onError(it.message ?: "") }
                }
            }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.search_open_in, targetName), maxLines = 1)
            }
        }
        if (askAi != null) TextButton(enabled = !busy, onClick = {
            busy = true; aiNote = null
            scope.launch {
                try {
                    val seen = candidates?.hits?.map { it.track } ?: emptyList()
                    val s = askAi(seen)
                    aiNote = s.note.ifBlank { null }
                    val current = candidates ?: TargetSearch(emptyList())
                    val picked = s.match?.let { seen.getOrNull(it - 1) }
                    // Its choice goes first, tagged; its alternative searches run and their new hits join the list.
                    val extra = ArrayList<TargetSearch.Hit>()
                    for (q in s.queries) {
                        val r = try { search(q) } catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
                        extra += r.hits
                    }
                    val known = HashSet<String>()
                    val merged = (listOfNotNull(picked?.let { p -> current.hits.first { it.track.id == p.id } }) + current.hits + extra)
                        .filter { known.add(it.track.id) }
                    aiPick = picked?.id
                    candidates = current.copy(hits = merged)
                    if (picked == null && s.queries.isEmpty() && aiNote == null) aiNote = ctx.getString(R.string.search_ai_nothing)
                } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e.message ?: "") }
                busy = false
            }
        }) {
            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.search_ask_ai), maxLines = 1)
        }
        TextButton(enabled = !busy, onClick = {
            val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
            // Share texts carry words around the link: keep the link.
            val link = Regex("""https?://\S+""").find(text)?.value
            if (link == null) onError(ctx.getString(R.string.search_clipboard_empty))
            else { query = link; runSearch() }
        }) {
            Icon(Icons.Filled.ContentPaste, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.search_paste_link), maxLines = 1)
        }
    }
    // Wraps instead of squeezing: with three extra actions in a narrow card, a Row left the
    // Search button a column of single letters.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp).align(Alignment.CenterVertically))
        extraActions(busy)
        Button(enabled = !busy && query.isNotBlank(), onClick = { runSearch() }) { Text(stringResource(R.string.unmatched_search), maxLines = 1, softWrap = false) }
    }
    aiNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
    if (onPickSeveral != null && candidates?.hits?.isNotEmpty() == true || ticked.isNotEmpty()) TickedParts(ticked, songMs, busy || pickBusy) {
        busy = true
        scope.launch {
            try { onPickSeveral?.invoke(ticked); ticked = emptyList() } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e.message ?: "") }
            busy = false
        }
    }
    candidates?.let { result ->
        val pick: @Composable (TargetSearch.Hit, Boolean) -> Unit = { h, primary ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                if (onPickSeveral != null) {
                    val on = ticked.any { it.id == h.track.id }
                    val said = stringResource(R.string.review_parts_tick, h.track.title)
                    Checkbox(
                        checked = on, enabled = !busy && !pickBusy && (on || ticked.size < SongParts.MAX),
                        onCheckedChange = { ticked = if (on) ticked.filter { it.id != h.track.id } else ticked + h.track },
                        modifier = Modifier.semantics { contentDescription = said },
                    )
                }
                TrackLine(h.track, Modifier.weight(1f), tag = when {
                    h.track.id == aiPick -> stringResource(R.string.search_tag_ai)
                    h.kind == TargetSearch.Kind.ALBUM -> stringResource(R.string.search_tag_album)
                    h.kind == TargetSearch.Kind.VIDEO -> stringResource(R.string.search_tag_video)
                    else -> null
                }, note = h.why?.let { reasonsText(it.label) })
                val act = {
                    busy = true
                    scope.launch {
                        try { onPick(h.track) } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e.message ?: "") }
                        busy = false
                    }
                    Unit
                }
                openTrack?.invoke(h.track)?.let { OpenSongButton(it, stringResource(R.string.search_listen)) }
                if (primary) FilledTonalButton(enabled = !busy && !pickBusy, onClick = act) { Text(pickLabel) }
                else TextButton(enabled = !busy && !pickBusy, onClick = act) { Text(pickLabel) }
            }
        }
        if (result.hits.isEmpty()) {
            Text(stringResource(R.string.unmatched_no_results), style = MaterialTheme.typography.bodySmall)
            return@let
        }
        // The few likeliest first, whatever they came from: most fixes are one look and one tap. From the
        // first one that is another version, another artist's or another song's already, they are only the closest.
        val top = result.hits.take(TOP_HITS)
        val likely = top.takeWhile { it.why?.likely != false }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (likely.isEmpty()) R.string.search_closest else R.string.search_top), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            HelpButton(Helps.results, Helps.askAi, label = stringResource(R.string.help_results_title))
        }
        likely.forEachIndexed { i, h -> pick(h, i == 0 && (h.score >= PRIMARY_SCORE || h.track.id == aiPick)) }
        if (likely.isNotEmpty() && likely.size < top.size) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.search_closest), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        top.drop(likely.size).forEach { pick(it, false) }
        val rest = result.hits.drop(TOP_HITS)
        // Everything else folded by origin: the album (or the news that it is missing), the other
        // songs, the videos. Open only what you need.
        val album = result.album
        if (album != null && result.albumFound == false) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.search_album_missing, album, targetName), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FoldedHits(if (album != null) stringResource(R.string.search_album_section, album, targetName, rest.count { it.kind == TargetSearch.Kind.ALBUM }) else "", rest.filter { it.kind == TargetSearch.Kind.ALBUM }, pick)
        FoldedHits(stringResource(R.string.search_other_results) + " · " + rest.count { it.kind == TargetSearch.Kind.SONG }, rest.filter { it.kind == TargetSearch.Kind.SONG }, pick)
        FoldedHits(stringResource(R.string.search_videos_section, rest.count { it.kind == TargetSearch.Kind.VIDEO }), rest.filter { it.kind == TargetSearch.Kind.VIDEO }, pick)
    }
}

/** The tracks ticked so far, in their order, with their lengths added up: from two on, one button uses them as one song. */
@Composable
private fun TickedParts(ticked: List<Track>, songMs: Long, busy: Boolean, onUse: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (ticked.isEmpty()) {
        Text(stringResource(R.string.review_parts_hint), style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(stringResource(R.string.review_parts_head), style = MaterialTheme.typography.titleSmall)
        ticked.forEachIndexed { i, t ->
            Text("${i + 1}. " + listOf(t.title, Durations.format(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        }
        if (ticked.size == 1) Text(stringResource(R.string.review_parts_next), style = MaterialTheme.typography.bodySmall, color = muted)
        if (ticked.all { it.durationMs > 0 }) {
            val together = Durations.format(ticked.sumOf { it.durationMs })
            Text(if (songMs > 0) stringResource(R.string.parts_offer_sum, together, Durations.format(songMs)) else stringResource(R.string.review_parts_total, together), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (ticked.size > 1) {
            Button(enabled = !busy, onClick = onUse, modifier = Modifier.heightIn(min = 48.dp).align(Alignment.End)) { Text(stringResource(R.string.review_parts_use, ticked.size.toString())) }
        }
    }
}

private const val TOP_HITS = 3
/** From this similarity up, the first proposal gets the prominent button. */
private const val PRIMARY_SCORE = 0.5

/** A section of results closed by default: its title with the count, the rows on tap. */
@Composable
private fun FoldedHits(title: String, hits: List<TargetSearch.Hit>, pick: @Composable (TargetSearch.Hit, Boolean) -> Unit) {
    if (hits.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { open = !open }) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) hits.forEach { pick(it, false) }
}
