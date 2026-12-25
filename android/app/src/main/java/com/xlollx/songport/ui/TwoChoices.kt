package com.xlollx.songport.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Material's segment: its margins on both sides, and the tick of the chosen one with the space after it. */
private val SEGMENT_MARGINS = 24.dp
private val SEGMENT_TICK = 26.dp

/** How two choices sit side by side: the tick kept or not, the label's [room], each label's own height, the segments' [height], the labels' [style]; [whole]: one line each, no word cut. */
internal class ChoiceFit(val tick: Boolean, val room: Dp, val labels: List<Dp>, val height: Dp, val whole: Boolean, val style: TextStyle)

/**
 * [labels] in the halves of a control [width] wide. Material draws the tick over the margins when the label
 * fills its half, so the label is held to what the tick leaves; where a word is longer than that, or a label takes
 * more than two lines, the tick goes (the chosen half is filled all the same). Where that is not enough either (text
 * at 200% on a narrow phone), both labels are a little smaller, never cut.
 */
internal fun TextMeasurer.fitChoices(labels: List<String>, width: Dp, style: TextStyle, density: Density): ChoiceFit = with(density) {
    val half = width / 2 - SEGMENT_MARGINS
    fun fits(room: Dp, own: TextStyle) = room > 0.dp && labels.all { l ->
        l.split(' ').all { measure(it, own, softWrap = false).size.width <= room.roundToPx() } &&
            !measure(l, own, maxLines = 2, constraints = Constraints(maxWidth = room.roundToPx())).multiParagraph.didExceedMaxLines
    }
    val tick = fits(half - SEGMENT_TICK, style)
    val room = (if (tick) half - SEGMENT_TICK else half).coerceAtLeast(1.dp)
    val own = if (tick) style else generateSequence(1f) { it - 0.05f }.takeWhile { it > 0.55f }
        .map { if (it == 1f) style else style.copy(fontSize = style.fontSize * it, lineHeight = style.lineHeight * it) }.let { all -> all.firstOrNull { fits(room, it) } ?: all.last() }
    val laid = labels.map { measure(it, own, maxLines = 2, constraints = Constraints(maxWidth = room.roundToPx())) }
    // Both halves as tall as the taller: Material's 8 dp above and below, and 2 dp over, for a height a pixel short leaves the second line out.
    ChoiceFit(tick, room, laid.map { it.size.height.toDp() }, laid.maxOf { it.size.height }.toDp() + 18.dp, tick && laid.all { it.lineCount == 1 }, own)
}

/**
 * One of two, as the two halves of a control: a label too long for its half goes on two lines, never cut
 * nor over the tick, and both halves keep the same height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TwoChoices(
    first: String, second: String, secondChosen: Boolean, onChoose: (second: Boolean) -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, firstModifier: Modifier = Modifier, secondModifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fit = remember(first, second, maxWidth, style, density) { measurer.fitChoices(listOf(first, second), maxWidth, style, density) }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(first to firstModifier, second to secondModifier).forEachIndexed { i, (label, own) ->
                val on = secondChosen == (i == 1)
                SegmentedButton(
                    selected = on, onClick = { onChoose(i == 1) }, enabled = enabled, shape = SegmentedButtonDefaults.itemShape(i, 2),
                    icon = { if (fit.tick) SegmentedButtonDefaults.Icon(on) },
                    modifier = own.heightIn(min = fit.height),
                ) {
                    // Its height said: Material asks how tall the label is in the whole half, tick's place included, where
                    // one that needs two lines beside the tick may need one, and then gives it that one line.
                    Text(label, Modifier.widthIn(max = fit.room).heightIn(min = fit.labels[i]), style = fit.style, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
