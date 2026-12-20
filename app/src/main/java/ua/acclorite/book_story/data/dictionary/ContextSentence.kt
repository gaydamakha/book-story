/*
 * Reader Dict, based on Book's Story.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.dictionary

import java.text.BreakIterator
import java.util.Locale

object ContextSentence {

    /**
     * Finds the sentence around the first occurrence of [selection] in [paragraphs]
     * (searched in order, so pass the paragraphs currently on screen first).
     * Falls back to the selection itself when it can't be found.
     */
    fun find(paragraphs: Sequence<String>, selection: String): String {
        val needle = selection.trim()
        if (needle.isEmpty()) return selection
        for (paragraph in paragraphs) {
            val index = paragraph.indexOf(needle).takeIf { it >= 0 }
                ?: paragraph.indexOf(needle, ignoreCase = true).takeIf { it >= 0 }
                ?: continue
            return sentenceAt(paragraph, index, index + needle.length)
        }
        return needle
    }

    /** The sentence(s) of [text] that contain the range [start, end). */
    fun sentenceAt(text: String, start: Int, end: Int): String {
        val iterator = BreakIterator.getSentenceInstance(Locale.ENGLISH)
        iterator.setText(text)
        val from = if (iterator.isBoundary(start)) start else iterator.preceding(start).coerceAtLeast(0)
        var to = iterator.following((end - 1).coerceAtLeast(0))
        if (to == BreakIterator.DONE) to = text.length
        return text.substring(from, to).trim()
    }
}
