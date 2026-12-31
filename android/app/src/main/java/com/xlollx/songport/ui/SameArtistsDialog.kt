package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.sync.ArtistPairs

/** The two fields of the dialog, for tests. */
const val SAME_ARTIST_TAG = "same_artist"
const val SAME_ARTIST_OTHER_TAG = "same_artist_other"

/**
 * Settings › Artists with two names: the names the user says are one artist (sync/ArtistPairs), one pair a row. Kept as
 * soon as it is added or removed.
 */
@Composable
fun SameArtistsDialog(store: FileStore, entries: List<ArtistPairs.Entry>, onDismiss: () -> Unit) {
    var one by rememberSaveable { mutableStateOf("") }
    var other by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf<ArtistPairs.Added?>(null) }
    fun add() {
        val r = ArtistPairs.add(store, one, other)
        said = r
        if (r == ArtistPairs.Added.DONE || r == ArtistPairs.Added.KNOWN) { one = ""; other = "" }
    }
    SheetDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.same_artists_title)) },
        intro = stringResource(R.string.same_artists_desc),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(one, { one = it.take(ArtistPairs.MAX_NAME); said = null }, Modifier.fillMaxWidth().testTag(SAME_ARTIST_TAG),
                    label = { Text(stringResource(R.string.diy_col_artist)) }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                OutlinedTextField(other, { other = it.take(ArtistPairs.MAX_NAME); said = null }, Modifier.fillMaxWidth().testTag(SAME_ARTIST_OTHER_TAG),
                    label = { Text(stringResource(R.string.same_artists_other)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (one.isNotBlank() && other.isNotBlank()) add() }))
                said?.let { r ->
                    val bad = r != ArtistPairs.Added.DONE && r != ArtistPairs.Added.KNOWN
                    Text(
                        when (r) {
                            ArtistPairs.Added.DONE, ArtistPairs.Added.KNOWN -> stringResource(R.string.same_artists_added)
                            ArtistPairs.Added.ALIKE -> stringResource(R.string.same_artists_alike)
                            ArtistPairs.Added.EMPTY -> stringResource(R.string.same_artists_empty_names)
                            ArtistPairs.Added.FULL -> stringResource(R.string.same_artists_full, ArtistPairs.MAX)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = ::add, enabled = one.isNotBlank() && other.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.same_artists_add)) }
                if (entries.isEmpty()) Text(stringResource(R.string.same_artists_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Column {
                    entries.forEachIndexed { i, e ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(e.one, style = MaterialTheme.typography.bodyLarge)
                                Text("= " + e.other, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { ArtistPairs.remove(store, e); said = null }) { Icon(Icons.Filled.Close, stringResource(R.string.blocklist_remove, e.toString())) }
                        }
                    }
                }
            }
        },
        confirmButton = { MainButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}
