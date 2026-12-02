package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.xlollx.songport.data.Store
import com.xlollx.songport.sync.Blocklist

/** The field of the blocklist dialog, for tests. */
const val BLOCKLIST_FIELD_TAG = "blocklist_field"

/**
 * Settings › Blocklist: artists and songs Trackhop never adds anywhere (sync/Blocklist). Each line
 * typed is one entry ("Artist" or "Artist - Title"); a list pasted at once adds every line. Saved
 * as soon as it is added or removed; the text being typed survives the activity being remade.
 */
@Composable
fun BlocklistDialog(store: Store, entries: List<Blocklist.Entry>, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        val now = System.currentTimeMillis()
        val typed = text.lines().mapNotNull { Blocklist.parse(it, now) }
        if (typed.isEmpty()) return
        store.updateSettings { it.copy(blocklist = Blocklist.added(it.blocklist, typed)) }
        text = ""
    }
    FitDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blocklist_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.blocklist_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.take(Blocklist.MAX_NAME * 4) },
                        label = { Text(stringResource(R.string.blocklist_hint)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                        modifier = Modifier.weight(1f).testTag(BLOCKLIST_FIELD_TAG),
                    )
                    TextButton(onClick = { add() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.blocklist_add)) }
                }
                if (entries.isEmpty()) Text(stringResource(R.string.blocklist_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                entries.forEach { e ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (e.isArtist) e.artist else e.title, style = MaterialTheme.typography.bodyLarge)
                            Text(if (e.isArtist) stringResource(R.string.blocklist_all_songs) else e.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { store.updateSettings { it.copy(blocklist = Blocklist.removed(it.blocklist, listOf(e))) } }) {
                            Icon(Icons.Filled.Close, stringResource(R.string.blocklist_remove, e.toString()))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}
