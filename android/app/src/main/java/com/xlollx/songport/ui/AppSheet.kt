package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------------------------
// The pieces of a sheet that says something before an action, or asks for something: what the
// plain dialogs in the middle of the screen were. A short yes or no stays a small dialog
// ([FitDialog]); a list to choose from is a [PickerSheet].
// ---------------------------------------------------------------------------------------------

/**
 * A sheet from the bottom: [mark] and [title] on top, [content] scrolling under them, [actions]
 * always in sight at the end, above the keyboard. In a window too low for that (a phone on its side) the actions
 * scroll with the rest, so what is being typed keeps the little room there is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSheet(
    title: String, onDismiss: () -> Unit,
    /** Decorative: the title says the same. */
    mark: (@Composable () -> Unit)? = null,
    state: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    actions: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val short = WindowLayout.isShort(LocalConfiguration.current.screenHeightDp)
    val scroll = rememberScrollState()
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        dragHandle = if (short) null else ({ BottomSheetDefaults.DragHandle() }),
    ) {
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll)
                .padding(start = 20.dp, end = 20.dp, top = if (short) 16.dp else 0.dp, bottom = if (short) 12.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mark != null) Row(Modifier.clearAndSetSemantics {}) { mark() }
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            }
            content()
            if (short) actions()
        }
        if (!short) {
            // A line only while there is more to read under the buttons.
            HorizontalDivider(color = if (scroll.canScrollForward) MaterialTheme.colorScheme.outlineVariant else Color.Transparent)
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)) { actions() }
        }
    }
}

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

/**
 * A sheet's buttons: [cancel] outlined and the main action ([main]) filled, side by side and as wide as each
 * other; one over the other, the main one first, where their words do not fit. No [main]: [cancel] alone.
 * [other]: a second way on, outlined beside [cancel] and under the main one.
 */
@Composable
internal fun SheetActions(
    cancel: String, onCancel: () -> Unit, main: String? = null, onMain: () -> Unit = {}, enabled: Boolean = true,
    other: String? = null, onOther: () -> Unit = {},
) {
    val tall = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val quiet: @Composable (String, () -> Unit) -> Unit = { text, onClick -> OutlinedButton(onClick, tall) { Text(text, textAlign = TextAlign.Center) } }
    val first: @Composable () -> Unit = { if (main != null) Button(onMain, tall, enabled = enabled) { Text(main, textAlign = TextAlign.Center) } }
    when {
        main == null -> quiet(cancel, onCancel)
        other == null -> SideBySide { quiet(cancel, onCancel); first() }
        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            first()
            SideBySide { quiet(cancel, onCancel); quiet(other, onOther) }
        }
    }
}

/** Two buttons in one row, half of it each; the second one over the first where the words of either need more than its half. */
@Composable
private fun SideBySide(content: @Composable () -> Unit) = Layout(content) { buttons, c ->
    val gap = 8.dp.roundToPx()
    val half = (c.maxWidth - gap) / 2
    if (buttons.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }) {
        val height = buttons.maxOf { it.minIntrinsicHeight(half) }
        val placed = buttons.map { it.measure(Constraints(half, half, height, Constraints.Infinity)) }
        layout(c.maxWidth, placed.maxOf { it.height }) { placed.forEachIndexed { i, p -> p.placeRelative(i * (half + gap), 0) } }
    } else {
        val placed = buttons.reversed().map { it.measure(Constraints(c.maxWidth, c.maxWidth)) }
        layout(c.maxWidth, placed.sumOf { it.height } + gap * (placed.size - 1)) {
            var y = 0
            placed.forEach { it.placeRelative(0, y); y += it.height + gap }
        }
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
