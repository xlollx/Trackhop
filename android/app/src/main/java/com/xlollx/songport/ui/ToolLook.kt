package com.xlollx.songport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// What the tools' own pages share, as the server draws them (ToolLook.kt there): the choice and its button first, a big
// number with what to do about it, songs in rows of one card, and what the tool is about in small words at the end.

/** The page's number, what it counts ([line]), and the button for it; under one another where a large text leaves no room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolCount(n: Int, line: String, action: @Composable () -> Unit = {}) =
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
            Text("$n", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }

/** The shape of a row that is one of several in a card. */
@Composable
internal fun rowShape(first: Boolean, last: Boolean): Shape {
    val none = CornerSize(0.dp)
    val card = MaterialTheme.shapes.large
    return when {
        first && last -> card
        first -> card.copy(bottomStart = none, bottomEnd = none)
        last -> card.copy(topStart = none, topEnd = none)
        else -> RectangleShape
    }
}

/** One song of a list that only says it: its title, its [details], and at its end what is found of it. Cut at two lines each; a tap shows them whole. */
@Composable
internal fun ToolSong(title: String, details: String, first: Boolean, last: Boolean, under: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val whole = rememberWholeText(title, details)
    Column(Modifier.clip(rowShape(first, last)).background(LocalThemeLook.current.tokens.card)) {
        if (!first) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(Modifier.fillMaxWidth().wholeText(whole).semantics(mergeDescendants = true) {}.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CutText(title, whole, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, lines = 2)
                if (details.isNotEmpty()) CutText(details, whole, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, lines = 2)
                if (under != null) { Spacer(Modifier.height(4.dp)); under() }
            }
            if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        }
    }
}

/** [items] as the rows of one card, and how many [more] there are. */
@Composable
internal fun <T> ToolRows(items: List<T>, more: String? = null, row: @Composable (item: T, first: Boolean, last: Boolean) -> Unit) = Column {
    items.forEachIndexed { i, item -> row(item, i == 0, i == items.lastIndex) }
    if (more != null) Text(more, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
}

/** What the page does, as wide as it is; [busy]: at work, its wheel in it. [quiet]: something else on the page comes first now. */
@Composable
internal fun ToolButton(text: String, enabled: Boolean, busy: Boolean = false, quiet: Boolean = false, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    val words: @Composable () -> Unit = {
        if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, textAlign = TextAlign.Center)
    }
    if (quiet) OutlinedButton(onClick, m, enabled = enabled && !busy) { words() } else Button(onClick, m, enabled = enabled && !busy) { words() }
}

/** How far the work is, said by a screen reader as it goes. */
@Composable
internal fun ToolProgress(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
)

/** Nothing to show: said where it would be, under a tick when that is good. */
@Composable
internal fun ToolNothing(icon: ImageVector?, text: String) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) StatusMark(icon, if (icon == Icons.Filled.Check) Tone.Ok else Tone.Neutral, size = 64.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = if (icon != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** What the tool is about: read once, so it is at the page's end. */
@Composable
internal fun ToolAbout(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp))
