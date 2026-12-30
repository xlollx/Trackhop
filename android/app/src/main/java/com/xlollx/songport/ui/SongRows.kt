package com.xlollx.songport.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import com.xlollx.songport.R
import com.xlollx.songport.sync.SongPages

/**
 * A song's row in a list holds its title and artists to a line each. Where they are cut, the row shows
 * them whole in its place (#265): at a tap where a tap has nothing else to do, at a long press where it
 * ticks or opens something. A row that a tap opens already ([CollapsibleRow]) is whole while open.
 */
@Stable
internal class WholeText(open: MutableState<Boolean>) {
    var open by open
    /** The row's texts that did not fit, as they were last drawn cut. */
    internal val cut = mutableStateMapOf<Any, Boolean>()
    /** There is something to show, or to fold back. */
    val offered: Boolean get() = open || cut.isNotEmpty()
}

@Composable
internal fun rememberWholeText(vararg keys: Any?): WholeText {
    val open = rememberSaveable(*keys) { mutableStateOf(false) }
    return remember(open) { WholeText(open) }
}

/** A line of a song's row, cut after [lines] until the row is [whole]. A screen reader reads all of it either way. */
@Composable
internal fun CutText(
    text: String, whole: WholeText, modifier: Modifier = Modifier, style: TextStyle, color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null, textDecoration: TextDecoration? = null, lines: Int = 1,
) {
    val me = remember(whole) { Any() }
    DisposableEffect(whole, me) { onDispose { whole.cut.remove(me) } }
    Text(
        text, modifier, style = style, color = color, fontWeight = fontWeight, textDecoration = textDecoration,
        maxLines = if (whole.open) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis,
        onTextLayout = {
            if (!whole.open && it.hasVisualOverflow != (me in whole.cut)) { if (it.hasVisualOverflow) whole.cut[me] = true else whole.cut.remove(me) }
        },
    )
}

/** The row's tap and long press: [onTap] is what the row does already (none: a tap shows the whole text as well). Nothing is added to a row that shows it all. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.wholeText(whole: WholeText, enabled: Boolean = true, role: Role? = null, onTap: (() -> Unit)? = null): Modifier {
    if (onTap == null && !whole.offered) return this
    val label = stringResource(if (whole.open) R.string.hide_details else R.string.show_details)
    val turn = { whole.open = !whole.open }
    return combinedClickable(
        enabled = enabled, role = role, onClickLabel = if (onTap == null) label else null, onClick = onTap ?: turn,
        onLongClickLabel = if (whole.offered) label else null, onLongClick = if (whole.offered) turn else null,
    )
}

/** A song opened with its link alone, no app named: the phone's default for that address (YouTube Music's links can go to Metrolist or the like, if the user chose so). */
internal fun openSong(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** What opening [page] does, in words. */
@Composable
internal fun openSongLabel(page: SongPages.Page): String = stringResource(if (page.exact) R.string.search_open_in else R.string.match_view_search_on, page.service)

/** At the end of a song's line: opens it, to hear it. */
@Composable
internal fun OpenSongButton(url: String, label: String) {
    val ctx = LocalContext.current
    IconButton(onClick = { openSong(ctx, url) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = label) }
}
