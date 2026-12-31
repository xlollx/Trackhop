package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.UniversalLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Send it to someone on another service", from a playlist's menu: the link of Discover › Universal link
 * for this playlist, with what it does said first.
 */
@Composable
internal fun SendPlaylistDialog(provider: MusicProvider, playlist: Playlist, onClose: () -> Unit, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val name = playlistDisplayName(playlist.id, playlist.name, provider.id)
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        error = null
        try {
            tracks = withContext(Dispatchers.IO) { provider.tracks(ctx.env, playlist.id) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.userMessage(ctx) }
    }
    val twins = rememberLinkTwins(provider.id, playlist.id)
    val follow = rememberFollow(provider, playlist, name)
    val update = rememberLinkUpdate(provider.id, playlist.id, name)
    val links = rememberLinks(name, tracks, twins, followInvitation(follow), update)
    val parts = links.orEmpty()
    if (FollowDialogs(follow, onMessage)) return
    SheetDialog(
        onDismissRequest = onClose, modifier = Modifier.testTag("send_playlist"),
        title = { Text(stringResource(R.string.send_title)) },
        intro = stringResource(R.string.send_desc),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val e = error
                when {
                    e != null -> ToolError(e, onRetry = { tries++ })
                    update.notWhole -> { LinkNotWhole(update); LinkUpdateChoice(update) }
                    links == null -> ToolLoading(stringResource(if (tracks == null) R.string.loading else R.string.link_twins_looking))
                    parts.isEmpty() || parts.first().total == 0 -> Text(stringResource(R.string.send_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    parts.size > 1 -> Text(stringResource(R.string.discover_link_parts, parts.size), style = MaterialTheme.typography.bodyMedium)
                    else -> Text(stringResource(R.string.discover_link_ready, parts[0].included), style = MaterialTheme.typography.bodyMedium)
                }
                if (parts.isNotEmpty() && parts.first().total > 0) {
                    LinkTwinsChoice(twins, onMessage)
                    FollowChoice(follow)
                    LinkUpdateChoice(update)
                }
                if (parts.isNotEmpty() && parts.first().total > 0) parts.forEach { b ->
                    if (b.parts > 1) Text(stringResource(R.string.discover_link_part, b.part, b.parts, b.first, b.last), style = MaterialTheme.typography.titleSmall)
                    val label = if (b.parts > 1) stringResource(R.string.discover_link_part_name, name, b.part, b.parts) else name
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { update.handed(); shareText(ctx, ctx.getString(R.string.discover_link_message, label, b.url)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.discover_link_share)) }
                        OutlinedButton(onClick = { update.handed(); clipboard.setText(AnnotatedString(b.url)); onMessage(ctx.getString(R.string.discover_link_copied)) }) { Text(stringResource(R.string.discover_link_copy)) }
                    }
                }
            }
        },
        confirmButton = { QuietButton(onClick = onClose) { Text(stringResource(R.string.ai_done_close)) } },
    )
}
