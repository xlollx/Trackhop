package com.xlollx.songport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.NwayForm
import com.xlollx.songport.shared.NwayKind

// The multi sync's own words and pieces (2.5.0), the same in its editor, on its page and on its card:
// what happens to each playlist, never "source" and "target", which the classic sync keeps.

/** For the UI tests: the choice at the editor's top, a playlist's three answers, and the sheet's other rows. */
const val NWAY_COPY_ONE_TAG = "nway-copy-one"
const val NWAY_KEEP_EQUAL_TAG = "nway-keep-equal"
const val NWAY_CHANGE_TAG = "nway-change"
const val NWAY_REMOVE_TAG = "nway-remove"
fun nwayModeTag(mode: NwayEdit.Mode) = "nway-mode-" + mode.name.lowercase()

/** The mark of a multi sync that goes one way, or of one whose playlists update each other. */
internal fun nwayArrow(kind: NwayKind): ImageVector = if (kind == NwayKind.FROM_ONE) Icons.AutoMirrored.Filled.ArrowForward else Icons.Filled.SwapHoriz

/** What a playlist of a multi sync does, in two or three words after its service. */
@Composable
internal fun nwayWay(mode: NwayEdit.Mode): String = stringResource(
    when (mode) { NwayEdit.Mode.EXACT -> R.string.nway_way_exact; NwayEdit.Mode.KEEP -> R.string.nway_way_keep; NwayEdit.Mode.TWO_WAY -> R.string.nway_way_equal },
)

/** A multi sync in one plain line: "From Spotify to 2 playlists", "3 playlists always equal", "2 equal playlists, 1 that receives". */
@Composable
internal fun nwayLine(members: List<Nway.Member>): String {
    val equal = members.count { it.main }
    val rest = members.size - equal
    return when (NwayKind.of(members)) {
        NwayKind.FROM_ONE -> pluralStringResource(R.plurals.nway_line_from, rest, rest, (members.firstOrNull { it.main } ?: members.firstOrNull())?.let { nwayMember(it) }.orEmpty())
        NwayKind.EQUAL -> pluralStringResource(R.plurals.nway_line_equal, equal, equal)
        NwayKind.MIXED -> pluralStringResource(R.plurals.nway_line_some_equal, equal, equal) + ", " + pluralStringResource(R.plurals.nway_line_some_receive, rest, rest)
    }
}

/** The same said in full, for a screen reader: which services update each other, or which one gives, and which only receive. */
@Composable
internal fun nwaySaid(members: List<Nway.Member>): String {
    val (up, down) = members.partition { it.main }
    val from = NwayKind.of(members) == NwayKind.FROM_ONE
    val first = up.map { nwayMember(it) }.joinToString(", ")
    val then = down.map { nwayMember(it) }.joinToString(", ")
    return listOfNotNull(
        first.takeIf { it.isNotEmpty() }?.let { stringResource(if (from) R.string.nway_starts_here else R.string.nway_update_each_other) + ": " + it },
        then.takeIf { it.isNotEmpty() }?.let { stringResource(if (from) R.string.nway_receive else R.string.nway_only_receive) + ": " + it },
    ).joinToString(". ")
}

/** The playlists of a multi sync in the order the arrows are read: those that send first, then those that receive. */
internal fun nwayInOrder(members: List<Nway.Member>): List<Nway.Member> = members.sortedBy { !it.main }

/** "Copy from one" or "Keep them equal", each with its arrow, and the sentence that says what happens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NwayChoice(equal: Boolean, onChoose: (Boolean) -> Unit) {
    val labels = listOf(stringResource(R.string.nway_copy_one), stringResource(R.string.nway_keep_equal))
    val measurer = rememberTextMeasurer()
    val normal = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // With large text a long word can be wider than its half ("одинаковыми"): both labels a little smaller, never cut.
            val style = remember(labels, maxWidth, normal, density) {
                val half = with(density) { (maxWidth / 2 - 26.dp).toPx() }
                val word = labels.maxOf { l -> l.split(' ').maxOf { measurer.measure(it, normal, softWrap = false).size.width } }
                if (word <= half) normal else normal.copy(fontSize = normal.fontSize * (half / word))
            }
            val fit = remember(labels, maxWidth, style, density) { measurer.fitChoices(labels, maxWidth, style, density) }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                labels.forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = equal == (i == 1), onClick = { onChoose(i == 1) }, shape = SegmentedButtonDefaults.itemShape(i, 2),
                        // Filled as the main button: the whole page follows from it.
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = MaterialTheme.colorScheme.primary, activeContentColor = MaterialTheme.colorScheme.onPrimary),
                        // The arrow is a picture of the words beside it; where a long word needs the room, it goes.
                        icon = { if (fit.tick) Icon(nwayArrow(if (i == 1) NwayKind.EQUAL else NwayKind.FROM_ONE), null, Modifier.size(SegmentedButtonDefaults.IconSize)) },
                        modifier = Modifier.heightIn(min = maxOf(48.dp, fit.height)).testTag(if (i == 1) NWAY_KEEP_EQUAL_TAG else NWAY_COPY_ONE_TAG),
                    ) { Text(label, style = style, modifier = Modifier.widthIn(max = fit.room).heightIn(min = fit.labels[i]), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Text(
            stringResource(if (equal) R.string.nway_keep_equal_desc else R.string.nway_copy_one_desc), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** A group of the editor's playlists: its title in the card, how many there are, and an edge in the style's colour for those that update each other. */
@Composable
internal fun NwayBlock(title: String, modifier: Modifier = Modifier, count: Int? = null, edge: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    PageCard(modifier) {
        Column(
            (if (!edge) Modifier else Modifier.drawWithContent {
                drawContent()
                val w = 4.dp.toPx()
                drawRect(color, topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f, 0f), size = Size(w, size.height))
            }).padding(top = 14.dp, bottom = 6.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                if (count != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$count", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                }
            }
            content()
        }
    }
}

/** A note under the playlists, on a tinted ground. [head]: the words of it that stand out. */
@Composable
internal fun NwayNote(text: String, modifier: Modifier = Modifier, head: String? = null) {
    Surface(modifier.fillMaxWidth(), shape = ToolCardShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
        Text(
            buildAnnotatedString {
                append(text)
                val at = if (head.isNullOrEmpty()) -1 else text.indexOf(head)
                if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), at, at + head!!.length)
            },
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/** "The first time, songs are merged: …", under the playlists that update each other. */
@Composable
internal fun NwayFirstNote(modifier: Modifier = Modifier) {
    val head = stringResource(R.string.nway_first_time)
    NwayNote(stringResource(R.string.nway_first_note, head), modifier, head = head)
}

/**
 * The one question about a playlist of a multi sync: "If you change something in this playlist?" and
 * its three answers, the ones this playlist cannot take off with the reason. [selected] null: nothing
 * chosen yet.
 */
@Composable
internal fun NwayAnswers(provider: String, playlistId: String?, selected: NwayEdit.Mode?, owned: Boolean? = null, onPick: (NwayEdit.Mode) -> Unit) {
    val env = LocalContext.current.env
    val ok = NwayEdit.modes(provider, playlistId, env, owned)
    val role = NwayEdit.role(NwayEdit.Item(provider, playlistId, "", owned = owned), env)
    val liked = NwayEdit.isLiked(playlistId)
    Column(Modifier.selectableGroup()) {
        for ((mode, title, desc) in listOf(
            Triple(NwayEdit.Mode.TWO_WAY, R.string.nway_answer_all, R.string.nway_answer_all_desc),
            Triple(NwayEdit.Mode.KEEP, R.string.nway_answer_here, R.string.nway_answer_here_desc),
            Triple(NwayEdit.Mode.EXACT, R.string.nway_answer_back, R.string.nway_answer_back_desc),
        )) {
            val can = mode in ok
            val text = when {
                !can -> role?.let { NwayEdit.whyNot(it, mode) }?.text(env, nwayService(provider)).orEmpty()
                liked && mode == NwayEdit.Mode.KEEP -> stringResource(R.string.nway_liked_keep_desc)
                else -> stringResource(desc)
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = selected == mode, enabled = can, role = Role.RadioButton) { onPick(mode) }
                    .testTag(nwayModeTag(mode)).padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).alpha(if (can) 1f else 0.6f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                RadioButton(selected = selected == mode, onClick = null, enabled = can)
            }
        }
    }
}

/** A playlist's sheet, in the editor and on the group's page: the question, then another playlist, or out of the sync. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NwayPlaylistSheet(
    provider: String, playlistId: String?, title: String, mode: NwayEdit.Mode, owned: Boolean? = null, onDismiss: () -> Unit,
    onMode: (NwayEdit.Mode) -> Unit, onChange: (() -> Unit)?, onRemove: (() -> Unit)?,
    /** On the group's page: what the last sync did on this playlist. */
    onLast: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() })
            Text(
                stringResource(R.string.nway_question), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
            )
            NwayAnswers(provider, playlistId, mode, owned, onMode)
            if (onChange != null || onRemove != null || onLast != null) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            if (onLast != null) PrefRow(Icons.Filled.History, stringResource(R.string.nway_last_title), null, onClick = onLast)
            if (onChange != null) PrefRow(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.nway_change_playlist), null, Modifier.testTag(NWAY_CHANGE_TAG), onClick = onChange)
            if (onRemove != null) PrefRow(Icons.Filled.Delete, stringResource(R.string.nway_remove_target), null, Modifier.testTag(NWAY_REMOVE_TAG), danger = true, chevron = false, onClick = onRemove)
        }
    }
}

/** What saving brings that the playlists' own lines do not say, for a multi sync that exists already. */
@Composable
internal fun nwayWarnings(said: Set<NwayForm.Consequence>): List<String> = listOfNotNull(
    stringResource(R.string.nway_warn_merges).takeIf { NwayForm.Consequence.MERGES in said },
    stringResource(R.string.nway_warn_stops).takeIf { NwayForm.Consequence.STOPS in said },
)

/** A playlist of a multi sync by its name, as the sync editor says it: "♥ Liked songs" for that list. */
@Composable
internal fun nwayTitle(i: NwayEdit.Item): String =
    if (i.playlistId == null) stringResource(R.string.nway_new_playlist) else playlistDisplayName(i.playlistId, i.name, Providers.byId(i.provider)?.serviceId)

/** The mark of a service in a multi sync's rows, with the ring its account wears. */
@Composable
internal fun NwayLogo(p: MusicProvider?, enabled: Boolean = true) = ServiceLogo(p, 40.dp, if (enabled) Modifier else Modifier.alpha(0.5f), ring = accountRing(p?.id))
