package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Durations
import com.xlollx.songport.sync.PartsOffer
import com.xlollx.songport.sync.PartsOffers
import kotlinx.coroutines.launch

internal const val OFFER_TAG = "parts-offer"

/** One song here that is several tracks there, or the other way round, as the search recognised it: one choice, "Add both", or "Not this" for good. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfferCard(o: PartsOffers.Shown, dstName: String, onTake: suspend () -> Unit, onRefuse: () -> Unit, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember(o.key) { mutableStateOf(false) }
    PageCard(Modifier.testTag(OFFER_TAG)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OfferLines(o, dstName)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                TextButton(enabled = !busy, onClick = onRefuse, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.parts_offer_no)) }
                Button(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    busy = true
                    scope.launch {
                        try { onTake() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { onError(e.message.orEmpty()) } finally { busy = false }
                    }
                }) { Text(if (o.merge) stringResource(R.string.parts_offer_add_one) else if (o.parts.size == 2) stringResource(R.string.parts_offer_add_both) else stringResource(R.string.parts_offer_add_all, o.parts.size.toString())) }
            }
        }
    }
}

/** What the proposal [o] is: the song, its tracks in order, the album and the lengths. */
@Composable
private fun OfferLines(o: PartsOffers.Shown, dstName: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun line(t: Track) = listOf(t.title, Durations.format(t.durationMs)).filter { it.isNotBlank() }.joinToString(" · ")
    Text(stringResource(if (o.merge) R.string.parts_offer_merge else R.string.parts_offer_split, dstName, o.parts.size.toString()), style = MaterialTheme.typography.titleSmall)
    Text(listOf(o.one.artistLine, line(o.one)).filter { it.isNotBlank() }.joinToString(" – "), style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.padding(start = 12.dp)) { o.parts.forEachIndexed { i, t -> Text("${i + 1}. " + line(t), style = MaterialTheme.typography.bodyMedium) } }
    val place = if (o.album.isBlank()) "" else if (o.numbers.isEmpty()) o.album else stringResource(R.string.parts_offer_numbers, o.album, o.numbers.joinToString(", "))
    val sum = if (o.together <= 0 || o.one.durationMs <= 0) "" else stringResource(R.string.parts_offer_sum, Durations.format(o.together), Durations.format(o.one.durationMs))
    listOf(place, sum).filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isNotEmpty()) Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
}

internal const val OWN_PARTS_TAG = "parts-own"

/** The songs that syncs put together by themselves ([PartsOffers.applied]), each with its undo; on top of Saved matches. */
@Composable
internal fun OwnPartsCard(all: List<Pair<String, PartsOffer>>, service: (String) -> String, onUndo: suspend (String) -> Unit) {
    if (all.isEmpty()) return
    val scope = rememberCoroutineScope()
    var more by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    PageCard(Modifier.testTag(OWN_PARTS_TAG)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.parts_own_title) + "  " + all.size, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.parts_own_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (if (more) all else all.take(PartsOffers.OWN_SHOWN)).forEach { (key, o) ->
                androidx.compose.runtime.key(key) {
                    androidx.compose.material3.HorizontalDivider()
                    OfferLines(PartsOffers.shown(key, o), service(key))
                    TextButton(enabled = busy == null, modifier = Modifier.heightIn(min = 48.dp).align(Alignment.End), onClick = {
                        busy = key
                        scope.launch { try { onUndo(key) } finally { busy = null } }
                    }) { Text(stringResource(R.string.unplayable_undo)) }
                }
            }
            if (!more && all.size > PartsOffers.OWN_SHOWN) TextButton(onClick = { more = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.saved_matches_more) + " (" + (all.size - PartsOffers.OWN_SHOWN) + ")")
            }
        }
    }
}
