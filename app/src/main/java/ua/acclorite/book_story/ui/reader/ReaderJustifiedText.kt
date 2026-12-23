/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.ui.reader

import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import ua.acclorite.book_story.ui.common.components.common.StyledText
import kotlin.math.abs

private const val TAG = "ReaderJustify"

/**
 * Justified paragraph text whose selection highlight lines up with the words.
 *
 * From Android 15, a justified platform layout reports character positions as if the
 * line were not justified, so the selection highlight drifts left of the word (by the
 * space justification added before it) and a long press can pick the wrong word.
 * There, the text is laid out flush-start and each line is widened by spacing its
 * spaces, so the drawn text and the measured positions agree. Anything that doesn't
 * fit that scheme (right-to-left text, line breaks that would move) keeps the
 * platform's justification.
 */
@Composable
fun ReaderJustifiedText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    if (style.textAlign != TextAlign.Justify || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        StyledText(text = text, modifier = modifier, style = style, overflow = overflow)
        return
    }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val justified = remember(text, style, width, density, layoutDirection) {
            if (width == Constraints.Infinity) null
            else justifyBySpacing(measurer, text, style, width, density, layoutDirection)
        }
        if (justified != null) {
            StyledText(text = justified.first, modifier = Modifier.fillMaxWidth(), style = justified.second, overflow = overflow)
        } else {
            StyledText(text = text, modifier = Modifier.fillMaxWidth(), style = style, overflow = overflow)
        }
    }
}

/** Returns the text with widened spaces and the style to draw it with, or null to keep the platform's justification. */
private fun justifyBySpacing(
    measurer: TextMeasurer,
    text: AnnotatedString,
    style: TextStyle,
    width: Int,
    density: Density,
    layoutDirection: LayoutDirection
): Pair<AnnotatedString, TextStyle>? {
    if (text.isEmpty()) return null
    val constraints = Constraints(maxWidth = width)
    // Line breaks come from the platform's justified layout, which is also what the page
    // splitter measured; only its horizontal positions are unreliable.
    val justifiedPlatform = style.copy(textDirection = TextDirection.Content)
    val first = measurer.measure(
        text, justifiedPlatform, constraints = constraints, density = density, layoutDirection = layoutDirection
    )
    val cutAtPageEnd = text[text.length - 1] == ' '
    if (first.lineCount < 2 && !cutAtPageEnd) return null
    for (line in 0 until first.lineCount) {
        if (first.getParagraphDirection(first.getLineStart(line)) == ResolvedTextDirection.Rtl) return null
    }

    val flush = style.copy(textAlign = TextAlign.Start, textDirection = TextDirection.Content)
    val single = flush.copy(textIndent = TextIndent.None)
    val (firstIndent, restIndent) = with(density) {
        fun TextUnit.px() = when {
            isSp -> toPx()
            isEm && style.fontSize.isSp -> value * style.fontSize.toPx()
            else -> 0f
        }
        (style.textIndent?.firstLine?.px() ?: 0f) to (style.textIndent?.restLine?.px() ?: 0f)
    }
    val baseSpacing = with(density) {
        val ls = style.letterSpacing
        when {
            ls.isSp -> ls.toPx()
            ls.isEm && style.fontSize.isSp -> ls.value * style.fontSize.toPx()
            else -> 0f
        }
    }
    val builder = AnnotatedString.Builder(text)
    var changed = false
    for (line in 0 until first.lineCount) {
        val start = first.getLineStart(line)
        val hardEnd = first.getLineEnd(line)
        // The last line of a paragraph (and a line ended by a line break) stays flush-start.
        // A page's part of a paragraph ends with the space where it was cut: justify that line.
        if (text[hardEnd - 1] == '\n') continue
        if (hardEnd >= text.length && !cutAtPageEnd) continue
        val visibleEnd = first.getLineEnd(line, visibleEnd = true)
        val spaces = (start until visibleEnd).filter { text[it] == ' ' }
        if (spaces.isEmpty()) continue
        val natural = measurer.measure(
            text.subSequence(start, visibleEnd), single, density = density, layoutDirection = layoutDirection
        ).getLineRight(0)
        val target = width - if (line == 0) firstIndent else restIndent
        // Half a pixel short of the edge so rounding can't push a word to the next line.
        // Negative when the platform shrank this line's spaces (it may, by up to a third,
        // when justifying), so the spaces are narrowed to match.
        val extra = (target - natural - 0.5f) / spaces.size
        if (abs(extra) <= 0.05f) continue
        val spacing = with(density) { (baseSpacing + extra).toSp() }
        spaces.forEach { builder.addStyle(SpanStyle(letterSpacing = spacing), it, it + 1) }
        changed = true
    }
    if (!changed) return null

    val spaced = builder.toAnnotatedString()
    // Pin the platform's breaks: the space each wrapped line ends with becomes a line break
    // (same length, so offsets are unchanged). Not when the first line has its own indent,
    // since every line after a break would then get it too.
    val justifiedText = if (firstIndent == restIndent) {
        val chars = spaced.text.toCharArray()
        for (line in 0 until first.lineCount - 1) {
            val end = first.getLineEnd(line)
            if (chars[end - 1] == ' ') chars[end - 1] = '\n'
        }
        AnnotatedString(String(chars), spaced.spanStyles, spaced.paragraphStyles)
    } else spaced
    // Lines are now full, so greedy breaking reproduces the platform's breaks; check it does.
    val justifiedStyle = flush.copy(lineBreak = LineBreak.Simple)
    val second = measurer.measure(
        justifiedText, justifiedStyle, constraints = constraints, density = density, layoutDirection = layoutDirection
    )
    for (line in 0 until minOf(first.lineCount, second.lineCount)) {
        if (second.getLineEnd(line) != first.getLineEnd(line)) {
            Log.d(
                TAG,
                "fallback: line $line ends at ${second.getLineEnd(line)} not ${first.getLineEnd(line)}, " +
                    "right ${second.getLineRight(line)} of $width, pinned=${firstIndent == restIndent}: " +
                    "\"${text.subSequence(first.getLineStart(line), first.getLineEnd(line))}\""
            )
            return null
        }
    }
    if (second.lineCount != first.lineCount) {
        Log.d(TAG, "fallback: ${first.lineCount} lines became ${second.lineCount}: \"${text.take(40)}\"")
        return null
    }
    return justifiedText to justifiedStyle
}
