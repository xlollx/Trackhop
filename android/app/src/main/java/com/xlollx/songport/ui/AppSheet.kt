package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// The pieces of a sheet that says something before an action, or asks for something: what the
// plain dialogs in the middle of the screen were. A short yes or no stays a small dialog
// ([FitDialog]); a list to choose from is a [PickerSheet].
// ---------------------------------------------------------------------------------------------

/**
 * A sheet from the bottom: [mark] and [title] on top, [content] scrolling under them ([scroll] false: it has a
 * list of its own that scrolls), [actions] always in sight at the end, above the keyboard. In a window too low for
 * that (a phone on its side with the keyboard up) the actions scroll with the rest, so what is being typed
 * keeps the little room there is.
 *
 * It stays when the caller does not take the request to close: not [closable] (something is running), or a question
 * about what was typed ([rememberDiscardGuard]), under which the sheet comes back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSheet(
    title: @Composable () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier,
    /** Decorative: the title says the same. */
    mark: (@Composable () -> Unit)? = null,
    closable: Boolean = true, scroll: Boolean = true,
    actions: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val short = WindowLayout.isShort(LocalConfiguration.current.screenHeightDp)
    val mayClose by rememberUpdatedState(closable)
    val close by rememberUpdatedState(onDismiss)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || mayClose })
    val scope = rememberCoroutineScope()
    val body = rememberScrollState()
    ModalBottomSheet(
        onDismissRequest = {
            close()
            // Still here a few frames later: the caller kept it.
            scope.launch { repeat(4) { withFrameNanos { } }; if (!state.isVisible) state.show() }
        },
        modifier = modifier, sheetState = state,
        dragHandle = if (short) null else ({ BottomSheetDefaults.DragHandle() }),
    ) {
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
        val tight = short && keyboard > 0
        // What is being typed in stays in sight as the keyboard takes its room, in a long form too.
        val written = remember { BringIntoViewRequester() }
        var field by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var all by remember { mutableStateOf<LayoutCoordinates?>(null) }
        LaunchedEffect(keyboard) {
            if (keyboard == 0) return@LaunchedEffect
            withFrameNanos { }
            val f = field?.takeIf { it.isAttached } ?: return@LaunchedEffect
            all?.takeIf { it.isAttached }?.let { written.bringIntoView(it.localBoundingBoxOf(f, clipBounds = false)) }
        }
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(body) else Modifier)
                .bringIntoViewRequester(written).onGloballyPositioned { all = it }.onFocusedBoundsChanged { field = it }
                .padding(start = 20.dp, end = 20.dp, top = if (short) 16.dp else 0.dp, bottom = if (tight) 12.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DialogTitle(mark, title, MaterialTheme.typography.titleLarge)
            content()
            if (tight) actions()
        }
        if (!tight) {
            // A line only while there is more to read under the buttons.
            HorizontalDivider(color = if (body.canScrollForward) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = if (short) 16.dp else 28.dp)) { actions() }
        }
    }
}

/** The colour behind a sheet, and behind a small dialog so that the two are one family. */
@OptIn(ExperimentalMaterial3Api::class)
internal val dialogColor: Color @Composable get() = BottomSheetDefaults.ContainerColor

/** A sheet's or a dialog's title, with the [mark] before it, over it where the text is large (a long word needs the whole width); read as a heading. */
@Composable
internal fun DialogTitle(mark: (@Composable () -> Unit)?, title: @Composable () -> Unit, style: TextStyle) =
    if (mark != null && LocalDensity.current.fontScale > 1.5f) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.clearAndSetSemantics {}) { mark() }
        Box(Modifier.semantics(mergeDescendants = true) { heading() }) { ProvideTextStyle(style, title) }
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mark != null) Box(Modifier.clearAndSetSemantics {}) { mark() }
        Box(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) { ProvideTextStyle(style, title) }
    }

/**
 * What a dialog with something to read, to fill in or to choose is: the same slots as [FitDialog], as an [AppSheet]
 * with [text] in a card, under a plain [intro] line. [card] false: [text] brings its own cards.
 * [changed]: something is typed or chosen and not saved; a swipe, Back or a tap beside it asks first
 * ([rememberDiscardGuard]), a Cancel button closes at once.
 */
@Composable
internal fun SheetDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable () -> Unit,
    scroll: Boolean = true, closable: Boolean = true, changed: Boolean = false,
    intro: String? = null, card: Boolean = true,
    text: @Composable () -> Unit,
) {
    val close = rememberDiscardGuard(changed, onClose = onDismissRequest)
    AppSheet(
        title, if (changed) close else onDismissRequest, modifier, mark = icon, closable = closable, scroll = scroll,
        actions = { ActionButtons(52.dp) { dismissButton?.invoke(); confirmButton() } },
    ) {
        if (intro != null) SheetIntro(intro)
        if (card) SheetCard { text() } else text()
    }
}

/** The plain words before a sheet's cards: what it is about. */
@Composable
internal fun SheetIntro(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A part of a sheet: a filled, rounded card, as the rows of the "New sync" sheet. */
@Composable
internal fun SheetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** The name of a part of a sheet, in the accent colour. */
@Composable
internal fun SheetLabel(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.semantics { heading() },
)

/** Things to know, one under the other in one card: each a round mark and its sentence. */
@Composable
internal fun SheetPoints(points: List<Pair<ImageVector, String>>) = SheetCard {
    for ((icon, text) in points) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusMark(icon, Tone.Accent, size = 36.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** The main action of a dialog or a sheet, filled; [danger]: it deletes or takes away for good. */
@Composable
internal fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) = Button(
    onClick, modifier, enabled = enabled,
    colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
    contentPadding = ACTION_PADDING,
) { CentredWords { content() } }

/** Cancel, and every other way out of a dialog or a sheet: outlined. */
@Composable
internal fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, content: @Composable RowScope.() -> Unit) = OutlinedButton(
    onClick, modifier, enabled = enabled,
    colors = if (danger) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.outlinedButtonColors(),
    contentPadding = ACTION_PADDING,
) { CentredWords { content() } }

private val ACTION_PADDING = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/** Words that take two lines in their button stay in its middle. */
@Composable
private fun CentredWords(content: @Composable () -> Unit) = ProvideTextStyle(LocalTextStyle.current.copy(textAlign = TextAlign.Center), content)

/** [ActionButtons] of a sheet written with its words: [cancel], the [main] action if there is one, and a second way on ([other]). */
@Composable
internal fun SheetActions(
    cancel: String, onCancel: () -> Unit, main: String? = null, onMain: () -> Unit = {}, enabled: Boolean = true,
    other: String? = null, onOther: () -> Unit = {},
) = ActionButtons(52.dp) {
    QuietButton(onCancel) { Text(cancel) }
    if (other != null) QuietButton(onOther) { Text(other) }
    if (main != null) MainButton(onMain, enabled = enabled) { Text(main) }
}

/** For the UI tests: the buttons at the end of a dialog or a sheet. */
const val ACTION_BUTTONS_TAG = "action-buttons"

/**
 * The buttons of a dialog or a sheet, the quiet ones first and the main one last: two are side by side, half of the
 * width each, or the main one over the other where the words of either need more than its half. With three the main one has a
 * row of its own on top. Each at least [height] tall.
 */
@Composable
internal fun ActionButtons(height: Dp = 48.dp, buttons: @Composable () -> Unit) = Layout(buttons, Modifier.testTag(ACTION_BUTTONS_TAG)) { all, c ->
    val gap = 8.dp.roundToPx()
    val min = height.roundToPx()
    val width = if (c.hasBoundedWidth) c.maxWidth else all.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + gap * (all.size - 1).coerceAtLeast(0)
    // From the top: rows of one or more.
    val quiet = if (all.size == 2) all else all.dropLast(1)
    val part = if (quiet.isEmpty()) width else (width - gap * (quiet.size - 1)) / quiet.size
    val fit = quiet.all { it.maxIntrinsicWidth(Constraints.Infinity) <= part }
    val rows = when {
        all.isEmpty() -> emptyList()
        !fit -> all.reversed().map { listOf(it) }
        all.size == 2 -> listOf(all)
        else -> listOf(listOf(all.last())) + listOf(quiet).filter { it.isNotEmpty() }
    }
    val placed = rows.map { row ->
        val each = (width - gap * (row.size - 1)) / row.size
        val tall = maxOf(min, row.maxOf { it.minIntrinsicHeight(each) })
        row.map { it.measure(Constraints(each, each, tall, Constraints.Infinity)) }
    }
    layout(width, placed.sumOf { r -> r.maxOf { it.height } } + gap * (placed.size - 1).coerceAtLeast(0)) {
        var y = 0
        for (r in placed) { var x = 0; r.forEach { it.placeRelative(x, y); x += it.width + gap }; y += r.maxOf { it.height } + gap }
    }
}

/** A field and the button that uses it: while the field is typed in, the button comes into view with it, above the keyboard. */
@Composable
internal fun FieldWithButton(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val whole = remember { BringIntoViewRequester() }
    var typing by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    // Again as the keyboard comes up: before it, the button was in view.
    LaunchedEffect(typing, keyboard) { if (typing) whole.bringIntoView() }
    Column(
        modifier.fillMaxWidth().bringIntoViewRequester(whole).onFocusChanged { typing = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}
