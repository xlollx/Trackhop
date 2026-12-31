package com.xlollx.songport.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ServiceSearch
import com.xlollx.songport.sync.UniversalLink

/** What a menu says to share [t], a song, an album or an artist, as a universal link. */
@Composable
private fun shareOneLabel(t: Track): String = when (t.kind) {
    Track.KIND_ALBUM -> stringResource(R.string.link_share_album, t.title)
    Track.KIND_ARTIST -> stringResource(R.string.link_share_artist, t.title)
    else -> stringResource(R.string.discover_link_share_song, t.title)
}

/** A menu's rows to share [t] as a link and, for a song, its album and its artist: each opens on the service of whoever receives it. */
@Composable
internal fun ShareOneItems(t: Track, onDone: () -> Unit) {
    val ctx = LocalContext.current
    if (t.kind != Track.KIND_PODCAST && t.title.isNotBlank()) (listOf(t) + UniversalLink.around(t)).forEach { one ->
        DropdownMenuItem(
            text = { Text(shareOneLabel(one)) },
            leadingIcon = { Icon(Icons.Filled.Share, null) },
            onClick = { onDone(); shareText(ctx, ctx.getString(R.string.discover_link_message, one.toString(), UniversalLink.buildTrack(one).url)) },
        )
    }
}

/** The button of a row in the tool "Universal link": shares [t], or asks whether the song, its album or its artist. */
@Composable
internal fun ShareOneButton(t: Track) {
    val ctx = LocalContext.current
    var open by remember(t) { mutableStateOf(false) }
    Box {
        IconButton(onClick = {
            if (UniversalLink.around(t).isEmpty()) shareText(ctx, ctx.getString(R.string.discover_link_message, t.toString(), UniversalLink.buildTrack(t).url)) else open = true
        }) { Icon(Icons.Filled.Share, shareOneLabel(t), tint = LocalToolIdentity.current.tint()) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { ShareOneItems(t) { open = false } }
    }
}

/** An album or an artist somebody shared as a universal link: where to look it up, the services connected here first. */
@Composable
internal fun GotOneSheet(shared: UniversalLink.Shared, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val one = shared.items.first()
    val sites = remember {
        val mine = Providers.connectors().filter { it.requiresAuth && it.isConnected(ctx.env) }.map { it.serviceId }.toSet()
        ServiceSearch.SITES.sortedBy { if (it.serviceId in mine) 0 else 1 }
    }
    SheetDialog(
        onDismissRequest = onClose, modifier = Modifier.testTag("got_one"),
        title = { Text(one.title) },
        intro = listOf(stringResource(if (shared.kind == Track.KIND_ALBUM) R.string.link_got_album else R.string.link_got_artist), one.artist).filter { it.isNotBlank() }.joinToString(" · "),
        text = {
            Column {
                Text(stringResource(R.string.discover_search_on), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
                sites.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { openUrl(ctx, s.url(ServiceSearch.query(one.title, one.artist))) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ServiceLogo(s.serviceId, Providers.byId(s.serviceId)?.brandColor, s.name, 32.dp, Modifier.clearAndSetSemantics {})
                        Spacer(Modifier.width(12.dp))
                        Text(s.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { QuietButton(onClick = onClose) { Text(stringResource(R.string.ai_done_close)) } },
    )
}
