package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.sync.ItunesLibrary
import com.xlollx.songport.sync.LibraryFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/** A filter playlist waiting to be added with the ticked ones (#92). */
data class QueuedFilter(val name: String, val filter: LibraryFilter) {
    /** One line, to keep across a turned screen: the fields apart by U+001F. */
    fun encode(): String = listOf(
        name, filter.genres.joinToString("\u001d"), filter.yearFrom, filter.yearTo, filter.minStars, filter.mostPlayed,
        filter.minPlays, filter.addedMonths, filter.text, filter.bpmFrom, filter.bpmTo,
    ).joinToString("\u001f")

    companion object {
        fun decode(s: String): QueuedFilter? = s.split('\u001f').takeIf { it.size == 11 }?.let { p ->
            fun i(k: Int) = p[k].toIntOrNull() ?: 0
            QueuedFilter(p[0], LibraryFilter(p[1].split('\u001d').filter { it.isNotEmpty() }.toSet(), i(2), i(3), i(4), i(5), i(6), i(7), p[8], i(9), i(10)))
        }

        fun encodeAll(l: List<QueuedFilter>) = l.joinToString("\u001e") { it.encode() }
        fun decodeAll(s: String): List<QueuedFilter> = s.split('\u001e').mapNotNull(::decode)
    }
}

/**
 * "Make playlists from your library" (#92), under the playlists of the picker: what the songs must
 * have (genre, year, stars, plays, when added, artist or composer, BPM), how many match now, a name,
 * and a queue ("To add") that is added with the ticked playlists by the one button at the bottom.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryFilterCard(token: Long, lib: ItunesLibrary, queue: List<QueuedFilter>, onAdd: (QueuedFilter) -> Unit, onRemove: (Int) -> Unit) {
    val numbers = remember { NumberFormat.getIntegerInstance() }
    val genres = remember(lib) { lib.genres().take(24) }
    var genreText by rememberSaveable(token) { mutableStateOf("") }
    var yearFrom by rememberSaveable(token) { mutableStateOf("") }
    var yearTo by rememberSaveable(token) { mutableStateOf("") }
    var stars by rememberSaveable(token) { mutableStateOf(0) }
    var mostPlayed by rememberSaveable(token) { mutableStateOf("") }
    var minPlays by rememberSaveable(token) { mutableStateOf("") }
    var months by rememberSaveable(token) { mutableStateOf("") }
    var text by rememberSaveable(token) { mutableStateOf("") }
    var bpmFrom by rememberSaveable(token) { mutableStateOf("") }
    var bpmTo by rememberSaveable(token) { mutableStateOf("") }
    var typedName by rememberSaveable(token) { mutableStateOf<String?>(null) }

    val chosen = genreText.split('\u001d').filter { it.isNotEmpty() }.toSet()
    val filter = LibraryFilter(
        genres = chosen, yearFrom = yearFrom.toIntOrNull() ?: 0, yearTo = yearTo.toIntOrNull() ?: 0, minStars = stars,
        mostPlayed = mostPlayed.toIntOrNull() ?: 0, minPlays = minPlays.toIntOrNull() ?: 0, addedMonths = months.toIntOrNull() ?: 0,
        text = text, bpmFrom = bpmFrom.toIntOrNull() ?: 0, bpmTo = bpmTo.toIntOrNull() ?: 0,
    )
    val match by produceState<Pair<Int, List<String>>?>(null, filter) {
        value = if (filter.isEmpty) null else withContext(Dispatchers.Default) { lib.preview(filter) }
    }
    val name = typedName ?: filter.suggestedName()
    val canAdd = !filter.isEmpty && (match?.first ?: 0) > 0 && name.isNotBlank()

    fun reset() {
        genreText = ""; yearFrom = ""; yearTo = ""; stars = 0; mostPlayed = ""; minPlays = ""; months = ""; text = ""; bpmFrom = ""; bpmTo = ""; typedName = null
    }

    @Composable
    fun number(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter(Char::isDigit).take(5)) }, singleLine = true,
        label = { Text(label, maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier,
    )

    Card(Modifier.fillMaxWidth().padding(top = 18.dp).testTag("library-filters")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.library_filter_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.library_filter_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (genres.isNotEmpty()) {
                Text(stringResource(R.string.library_filter_genre), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((g, n) in genres) FilterChip(
                        selected = g in chosen,
                        onClick = { genreText = (if (g in chosen) chosen - g else chosen + g).joinToString("\u001d") },
                        label = { Text("$g (${numbers.format(n)})") },
                    )
                }
            }

            Text(stringResource(R.string.library_filter_year), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                number(yearFrom, stringResource(R.string.library_filter_from), Modifier.weight(1f)) { yearFrom = it }
                number(yearTo, stringResource(R.string.library_filter_to), Modifier.weight(1f)) { yearTo = it }
            }

            Text(stringResource(R.string.library_filter_rating), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = stars == 0, onClick = { stars = 0 }, label = { Text(stringResource(R.string.library_filter_any)) })
                for (n in 1..5) FilterChip(selected = stars == n, onClick = { stars = n }, label = { Text(stringResource(R.string.library_filter_stars, n)) })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number(mostPlayed, stringResource(R.string.library_filter_most_played), Modifier.weight(1f)) { mostPlayed = it }
                number(minPlays, stringResource(R.string.library_filter_min_plays), Modifier.weight(1f)) { minPlays = it }
            }
            number(months, stringResource(R.string.library_filter_added), Modifier.fillMaxWidth()) { months = it }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.library_filter_artist), maxLines = 1) },
            )
            Text(stringResource(R.string.library_filter_bpm), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                number(bpmFrom, stringResource(R.string.library_filter_from), Modifier.weight(1f)) { bpmFrom = it }
                number(bpmTo, stringResource(R.string.library_filter_to), Modifier.weight(1f)) { bpmTo = it }
            }

            val m = match
            Text(
                when {
                    filter.isEmpty -> stringResource(R.string.library_filter_empty)
                    m == null -> ""
                    m.first == 0 -> stringResource(R.string.library_filter_no_match)
                    else -> stringResource(R.string.library_filter_matches, numbers.format(m.first))
                },
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("library-filter-count"),
            )
            if (m != null && m.second.isNotEmpty()) Text(
                stringResource(R.string.library_filter_examples, m.second.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3,
            )
            OutlinedTextField(
                value = name, onValueChange = { typedName = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.library_filter_name)) },
            )
            OutlinedButton(onClick = { onAdd(QueuedFilter(name.trim(), filter)); reset() }, enabled = canAdd) { Text(stringResource(R.string.library_filter_add)) }

            if (queue.isNotEmpty()) {
                Text(stringResource(R.string.library_filter_queue, queue.size), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                queue.forEachIndexed { i, q ->
                    val n = remember(q) { lib.preview(q.filter, 0).first }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(q.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                            Text(numbers.format(n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRemove(i) }) { Text(stringResource(R.string.library_filter_remove)) }
                    }
                }
            }
        }
    }
}
