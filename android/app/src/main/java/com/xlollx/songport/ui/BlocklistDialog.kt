package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import com.xlollx.songport.sync.AiArtists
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
/** The "Skip known AI artists" switch of the blocklist dialog, for tests. */
const val AI_SKIP_SWITCH_TAG = "ai_skip_switch"

/**
 * Settings › Blocklist: artists and songs Trackhop never adds anywhere (sync/Blocklist). Each line
 * typed is one entry ("Artist" or "Artist - Title"); a list pasted at once adds every line. Saved
 * as soon as it is added or removed; the text being typed survives the activity being remade.
 */
@Composable
fun BlocklistDialog(store: Store, entries: List<Blocklist.Entry>, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val settings = store.state.collectAsState().value.settings
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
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
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.blocklist_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // "Skip known AI artists" (sync/AiArtists): off until turned on; a community list, not a guarantee.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.ai_skip_title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = settings.skipAiArtists, modifier = Modifier.testTag(AI_SKIP_SWITCH_TAG), onCheckedChange = { on ->
                            store.updateSettings { it.copy(skipAiArtists = on) }
                            if (on) scope.launch { AiArtists.ensure(store) }
                        })
                    }
                    Text(stringResource(R.string.ai_skip_note, AiArtists.current.size, AiArtists.current.updated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { runCatching { uri.openUri(AiArtists.SOURCES_URL) } }) { Text(stringResource(R.string.ai_sources)) }
                    if (settings.skipAiArtists && settings.aiNotAi.isNotEmpty()) {
                        Text(stringResource(R.string.ai_not_ai_list), style = MaterialTheme.typography.labelLarge)
                        settings.aiNotAi.forEach { k ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                IconButton(onClick = { store.updateSettings { it.copy(aiNotAi = it.aiNotAi - k) } }) { Icon(Icons.Filled.Close, stringResource(R.string.blocklist_remove, k)) }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(Blocklist.MAX_NAME * 4) },
                    label = { Text(stringResource(R.string.blocklist_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { add() }, enabled = text.isNotBlank()) { Icon(Icons.Filled.Add, stringResource(R.string.blocklist_add)) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.fillMaxWidth().testTag(BLOCKLIST_FIELD_TAG),
                )
                if (entries.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Block, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.blocklist_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Column {
                        entries.forEachIndexed { i, e ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(if (e.isArtist) e.artist else "${e.artist} \u2014 ${e.title}", style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (e.isArtist) Text(stringResource(R.string.blocklist_all_songs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { store.updateSettings { it.copy(blocklist = Blocklist.removed(it.blocklist, listOf(e))) } }) {
                                    Icon(Icons.Filled.Close, stringResource(R.string.blocklist_remove, e.toString()))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}
