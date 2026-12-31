package com.xlollx.songport.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.PlayingNow
import com.xlollx.songport.widget.AddPlayingTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val PLAYING_SONG_TAG = "playing-song"

/** Asks for the page from outside it (the quick settings tile), and what is playing, looked at once for each asking. */
internal object PlayingKept {
    val request = MutableStateFlow(false)
    /** Goes up with each look asked for: the tile tapped again with the page open looks again. */
    val look = MutableStateFlow(0)
    fun open() { look.update { it + 1 }; request.value = true }
}

/** Tools › Add the song that is playing ([PlayingNow]): what the connected accounts say, then the usual way into a playlist of any service. */
@Composable
internal fun PlayingPage(snackbar: SnackbarHostState, onGoToAccounts: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val look by PlayingKept.look.collectAsState()
    var answer by remember { mutableStateOf<PlayingNow.Answer?>(null) }
    var adding by remember { mutableStateOf<PlayingNow.Heard?>(null) }
    LaunchedEffect(look) {
        answer = null
        answer = withContext(Dispatchers.IO) { PlayingNow.read(ctx.env, Providers.connectors()) }
    }
    fun name(id: String) = Providers.byId(id)?.label(ctx) ?: id

    val a = answer
    if (a == null) ToolLoading(stringResource(R.string.loading))
    else {
        a.heard.forEach { h ->
            PageCard(Modifier.testTag(PLAYING_SONG_TAG)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val from = name(h.provider) + if (h.who.isBlank()) "" else " · ${h.who}"
                    Text(
                        stringResource(if (h.now) R.string.play_now else R.string.play_last, from) + if (!h.now && h.at > 0) " · ${relativeTime(h.at)}" else "",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(h.track.title, style = MaterialTheme.typography.headlineSmall)
                    listOf(h.track.artistLine, h.track.album).filter { it.isNotBlank() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Button(onClick = { adding = h }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.share_sheet_add)) }
                }
            }
        }
        if (a.asked == 0) PageNote(stringResource(R.string.play_no_account), trailing = { TextButton(onClick = onGoToAccounts) { Text(stringResource(R.string.tools_go_accounts)) } })
        else if (a.heard.isEmpty()) PageNote(stringResource(R.string.play_none))
        if (a.notRead.isNotEmpty()) Text(a.notRead.joinToString("\n") { "${name(it.provider)}: ${it.why}" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (a.asked > 0) Column(Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { PlayingKept.look.update { it + 1 } }, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text(stringResource(R.string.play_again)) }
        }
    }
    Text(stringResource(R.string.play_how), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var tile by remember { mutableStateOf(AddPlayingTile.added(ctx)) }
    if (!tile) PageCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.play_tile_tip, stringResource(R.string.play_tile)), style = MaterialTheme.typography.bodyMedium)
            if (Build.VERSION.SDK_INT >= 33) TextButton(onClick = { askForTile(ctx) { tile = true } }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.play_tile_add)) }
        }
    }

    adding?.let { h -> AddSomewhere(h.provider to h.track, onClose = { adding = null }) { said -> scope.launch { snackbar.showSnackbar(said) } } }
}

/** Android's own question, "Add this tile?": nothing is added without the person's yes. */
@androidx.annotation.RequiresApi(33)
private fun askForTile(ctx: Context, onAdded: () -> Unit) {
    ctx.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
        ComponentName(ctx, AddPlayingTile::class.java), ctx.getString(R.string.play_tile), Icon.createWithResource(ctx, R.drawable.ic_tile_add_song), ctx.mainExecutor,
    ) { r -> if (r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || r == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) { AddPlayingTile.added(ctx, true); onAdded() } }
}
