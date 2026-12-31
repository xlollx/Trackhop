package com.xlollx.songport.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified

/** The text size from which a name may be made smaller, or take a second line, to stay whole. */
internal const val LARGE_NAMES = 1.3f

/** Chinese, Japanese and Korean go to a new line at any letter: nothing is broken there. */
private fun inWord(c: Char) = c.isLetterOrDigit() && c.code < 0x2E80

/** A line of it ends in the middle of a word. */
internal fun TextLayoutResult.breaksAWord(): Boolean = (0 until lineCount - 1).any { line ->
    val text = layoutInput.text
    val end = getLineEnd(line)
    end in 1 until text.length && inWord(text[end - 1]) && inWord(text[end])
}

/** [full], or as much smaller (half at the least) as the longest word needs to stand whole on a line. */
private data class WholeWordsSize(val full: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        for (step in 20 downTo 11) (full * (step / 20f)).let { if (!performLayout(constraints, text, it).breaksAWord()) return it }
        return full * 0.5f
    }
}

/**
 * A name or a title: Material's Text, but where large text on a narrow phone would break one of its words over two
 * lines, it is a little smaller. At the usual text sizes it is Text as it is.
 */
@Composable
internal fun WholeWords(
    text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip,
) {
    if (LocalDensity.current.fontScale < LARGE_NAMES || !style.fontSize.isSpecified) return Text(text, modifier, color, fontWeight = fontWeight, maxLines = maxLines, overflow = overflow, style = style)
    val own = style.merge(
        color = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }, fontWeight = fontWeight,
        // Kept in proportion as the size goes down.
        lineHeight = if (style.lineHeight.isSp) (style.lineHeight.value / style.fontSize.value).em else style.lineHeight,
    )
    BasicText(text, modifier, own, maxLines = maxLines, overflow = overflow, autoSize = WholeWordsSize(style.fontSize))
}
